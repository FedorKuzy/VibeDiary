package ru.mesh.expressive.util

import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Чистый JVM-кодер/декодер RFC 8484 DNS-over-HTTPS (wireformat A-запрос и разбор A-ответа).
 * Работает со всеми DoH-провайдерами (Comss, AdGuard, Cloudflare, Google, Quad9 и любым своим DNS).
 */
object DohWireCodec {
    fun buildAQuery(domain: String, txId: Int = 0x1A2B): ByteArray {
        val out = ByteArrayOutputStream()
        // Header: 12 bytes
        out.write((txId ushr 8) and 0xFF)
        out.write(txId and 0xFF)
        out.write(0x01) // RD = 1 (recursion desired)
        out.write(0x00)
        out.write(0x00); out.write(0x01) // QDCOUNT = 1
        out.write(0x00); out.write(0x00) // ANCOUNT = 0
        out.write(0x00); out.write(0x00) // NSCOUNT = 0
        out.write(0x00); out.write(0x00) // ARCOUNT = 0

        val labels = domain.trim().trimEnd('.').split('.').filter { it.isNotEmpty() }
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            val len = bytes.size.coerceAtMost(63)
            out.write(len)
            out.write(bytes, 0, len)
        }
        out.write(0x00) // root terminator
        out.write(0x00); out.write(0x01) // QTYPE = A (1)
        out.write(0x00); out.write(0x01) // QCLASS = IN (1)
        return out.toByteArray()
    }

    fun parseIPv4Answers(packet: ByteArray): List<String> {
        if (packet.size < 12) return emptyList()
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (anCount <= 0) return emptyList()

        var pos = 12
        // Skip questions
        repeat(qdCount) {
            pos = skipDnsName(packet, pos)
            if (pos < 0 || pos + 4 > packet.size) return emptyList()
            pos += 4 // QTYPE + QCLASS
        }

        val ips = mutableListOf<String>()
        repeat(anCount) {
            pos = skipDnsName(packet, pos)
            if (pos < 0 || pos + 10 > packet.size) return ips
            val rType = ((packet[pos].toInt() and 0xFF) shl 8) or (packet[pos + 1].toInt() and 0xFF)
            val rdLength = ((packet[pos + 8].toInt() and 0xFF) shl 8) or (packet[pos + 9].toInt() and 0xFF)
            pos += 10
            if (pos + rdLength > packet.size) return ips
            if (rType == 1 && rdLength == 4) {
                val ip = "${packet[pos].toInt() and 0xFF}.${packet[pos + 1].toInt() and 0xFF}." +
                    "${packet[pos + 2].toInt() and 0xFF}.${packet[pos + 3].toInt() and 0xFF}"
                ips.add(ip)
            }
            pos += rdLength
        }
        return ips
    }

    private fun skipDnsName(packet: ByteArray, start: Int): Int {
        var pos = start
        var safety = 0
        while (pos < packet.size && safety++ < 128) {
            val len = packet[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if ((len and 0xC0) == 0xC0) {
                return if (pos + 2 <= packet.size) pos + 2 else -1
            }
            pos += 1 + len
        }
        return -1
    }
}

/**
 * Локальный loopback HTTP/HTTPS CONNECT прокси внутри приложения, который резолвит домены
 * через пользовательский DNS-over-HTTPS (DoH) сервер и подключается к WebView через
 * [ProxyController] — без VPN, без root и без изменения системного Частного DNS на телефоне.
 *
 * Трафик МЭШ (`*.mos.ru`, `*.mesh.ru`) всегда идёт в обход прокси напрямую.
 */
object LocalDohProxyServer {
    private const val TAG = "LocalDohProxy"
    private const val CACHE_TTL_MS = 5 * 60 * 1000L

    private data class CachedIp(val ip: String, val expiresAtMs: Long)

    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var currentPort: Int = -1
    @Volatile private var activeDohUrl: String = ""
    @Volatile private var activeDohHost: String = ""
    @Volatile private var executor: ExecutorService? = null

    private val dnsCache = ConcurrentHashMap<String, CachedIp>()

    fun applyToWebView(enabled: Boolean, dohEndpointUrl: String, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onDone(false, "WebView ProxyOverride не поддерживается на этой версии Android WebView")
            return
        }
        if (!enabled) {
            stopServer()
            runCatching {
                ProxyController.getInstance().clearProxyOverride(
                    { it.run() },
                    { onDone(true, "Системный DNS") }
                )
            }.onFailure {
                onDone(false, it.message ?: "Ошибка сброса прокси")
            }
            return
        }

        val port = startOrUpdateServer(dohEndpointUrl)
        if (port <= 0) {
            onDone(false, "Не удалось запустить локальный DoH-прокси")
            return
        }

        val config = ProxyConfig.Builder()
            .addProxyRule("127.0.0.1:$port")
            .addBypassRule("localhost")
            .addBypassRule("127.0.0.1")
            .addBypassRule("*.mos.ru")
            .addBypassRule("*.mesh.ru")
            .build()

        runCatching {
            ProxyController.getInstance().setProxyOverride(
                config,
                { it.run() },
                { onDone(true, "DoH активен: $activeDohHost") }
            )
        }.onFailure {
            Log.w(TAG, "setProxyOverride failed: ${it.message}")
            onDone(false, it.message ?: "Не удалось применить DoH-прокси")
        }
    }

    @Synchronized
    private fun startOrUpdateServer(dohEndpointUrl: String): Int {
        if (activeDohUrl != dohEndpointUrl) {
            dnsCache.clear()
        }
        activeDohUrl = dohEndpointUrl
        activeDohHost = runCatching { URL(dohEndpointUrl).host }.getOrDefault(dohEndpointUrl)

        if (running.get() && currentPort > 0 && serverSocket?.isClosed == false) {
            return currentPort
        }

        return runCatching {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
            val boundPort = ss.localPort
            serverSocket = ss
            currentPort = boundPort
            val pool = Executors.newCachedThreadPool()
            executor = pool
            running.set(true)

            pool.execute {
                while (running.get() && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    pool.execute { handleClient(client) }
                }
            }
            boundPort
        }.getOrElse {
            Log.w(TAG, "Failed to bind loopback proxy: ${it.message}")
            -1
        }
    }

    @Synchronized
    fun stopServer() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        currentPort = -1
        runCatching { executor?.shutdownNow() }
        executor = null
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val headerText = readHttpHeaders(input) ?: return
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull()?.trim() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val target = parts[1]

            if (method == "CONNECT") {
                val hostPort = target.split(":")
                val host = hostPort[0]
                val port = hostPort.getOrNull(1)?.toIntOrNull() ?: 443
                val resolvedIp = resolveViaDoh(host)
                val upstream = runCatching {
                    Socket().apply {
                        connect(InetSocketAddress(resolvedIp ?: host, port), 12_000)
                        soTimeout = 60_000
                    }
                }.getOrNull()

                if (upstream == null) {
                    output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    output.flush()
                    return
                }

                upstream.use { up ->
                    output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                    output.flush()

                    val pool = executor ?: return
                    val f1 = pool.submit { pipe(input, up.getOutputStream()) }
                    pipe(up.getInputStream(), output)
                    runCatching { f1.get() }
                }
            } else {
                // Plain HTTP request forwarding
                val url = runCatching { URL(target) }.getOrNull() ?: return
                val host = url.host
                val port = if (url.port > 0) url.port else 80
                val resolvedIp = resolveViaDoh(host)
                val upstream = runCatching {
                    Socket().apply {
                        connect(InetSocketAddress(resolvedIp ?: host, port), 12_000)
                        soTimeout = 30_000
                    }
                }.getOrNull() ?: return

                upstream.use { up ->
                    val path = buildString {
                        append(url.path.ifEmpty { "/" })
                        if (!url.query.isNullOrEmpty()) append("?${url.query}")
                    }
                    val rewritten = buildString {
                        append("$method $path HTTP/1.1\r\n")
                        lines.drop(1).forEach { line ->
                            if (line.isNotBlank() && !line.startsWith("Proxy-", ignoreCase = true)) {
                                append("$line\r\n")
                            }
                        }
                        append("\r\n")
                    }
                    up.getOutputStream().write(rewritten.toByteArray(Charsets.ISO_8859_1))
                    up.getOutputStream().flush()
                    pipe(up.getInputStream(), output)
                }
            }
        }
    }

    private fun resolveViaDoh(host: String): String? {
        val clean = host.trim().lowercase()
        if (clean.isEmpty() || clean == "localhost" || clean == "127.0.0.1") return clean
        if (clean.all { it.isDigit() || it == '.' }) return clean

        val now = System.currentTimeMillis()
        dnsCache[clean]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.ip
        }

        val endpoint = activeDohUrl
        if (endpoint.isBlank()) return null

        val resolved = runCatching {
            val queryBytes = DohWireCodec.buildAQuery(clean)
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 6_000
                doOutput = true
                setRequestProperty("Content-Type", "application/dns-message")
                setRequestProperty("Accept", "application/dns-message")
            }
            conn.outputStream.use { it.write(queryBytes) }
            val code = conn.responseCode
            val respBytes = if (code in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
            conn.disconnect()
            respBytes?.let { DohWireCodec.parseIPv4Answers(it).firstOrNull() }
        }.getOrNull()

        if (!resolved.isNullOrBlank()) {
            dnsCache[clean] = CachedIp(resolved, now + CACHE_TTL_MS)
            return resolved
        }

        // Fallback to system IPv4 DNS if DoH fails for a host
        return runCatching {
            InetAddress.getAllByName(clean).firstOrNull { it is Inet4Address }?.hostAddress
        }.getOrNull()
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var matched = 0
        var count = 0
        while (count < 16384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            count++
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        return baos.toString("ISO-8859-1")
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16384)
        runCatching {
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                output.flush()
            }
        }
    }
}
