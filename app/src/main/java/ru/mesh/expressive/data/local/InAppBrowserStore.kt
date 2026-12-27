package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BrowserBookmark(
    val title: String,
    val url: String
)

data class InAppBrowserConfig(
    val dohEnabled: Boolean = false,
    val dohServerInput: String = "dns.comss.one",
    val lastUrl: String = "https://gemini.google.com"
) {
    val normalizedDohEndpoint: String
        get() = InAppBrowserStore.normalizeDohEndpoint(dohServerInput)
}

object InAppBrowserBus {
    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()

    fun open(url: String? = null) {
        _pendingUrl.value = url?.takeIf { it.isNotBlank() } ?: "__LAST__"
    }

    fun consume() {
        _pendingUrl.value = null
    }
}

object InAppBrowserStore {
    private const val PREFS = "vibe_inapp_browser_prefs"
    private const val KEY_DOH_ENABLED = "doh_enabled"
    private const val KEY_DOH_SERVER = "doh_server_input"
    private const val KEY_LAST_URL = "last_url"

    val DEFAULT_BOOKMARKS: List<BrowserBookmark> = listOf(
        BrowserBookmark("Gemini", "https://gemini.google.com"),
        BrowserBookmark("ChatGPT", "https://chatgpt.com"),
        BrowserBookmark("Perplexity", "https://www.perplexity.ai"),
        BrowserBookmark("МЭШ", "https://school.mos.ru"),
        BrowserBookmark("Решу ЕГЭ", "https://ege.sdamgia.ru")
    )

    val DOH_PRESETS: List<Pair<String, String>> = listOf(
        "Comss" to "dns.comss.one",
        "AdGuard" to "dns.adguard-dns.com",
        "Cloudflare" to "cloudflare-dns.com",
        "Google" to "dns.google",
        "Quad9" to "dns.quad9.net"
    )

    private val _state = MutableStateFlow(InAppBrowserConfig())
    val state: StateFlow<InAppBrowserConfig> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _state.value = InAppBrowserConfig(
                dohEnabled = prefs.getBoolean(KEY_DOH_ENABLED, false),
                dohServerInput = prefs.getString(KEY_DOH_SERVER, "dns.comss.one") ?: "dns.comss.one",
                lastUrl = prefs.getString(KEY_LAST_URL, "https://gemini.google.com") ?: "https://gemini.google.com"
            )
            loaded = true
        }
    }

    private fun persist(context: Context, next: InAppBrowserConfig) {
        _state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DOH_ENABLED, next.dohEnabled)
            .putString(KEY_DOH_SERVER, next.dohServerInput)
            .putString(KEY_LAST_URL, next.lastUrl)
            .apply()
    }

    fun updateDoh(context: Context, enabled: Boolean, serverInput: String) {
        load(context)
        val cleaned = serverInput.trim().ifBlank { "dns.comss.one" }
        persist(context, _state.value.copy(dohEnabled = enabled, dohServerInput = cleaned))
    }

    fun saveLastUrl(context: Context, url: String) {
        if (url.isBlank() || url.startsWith("about:")) return
        load(context)
        persist(context, _state.value.copy(lastUrl = url))
    }

    /**
     * Преобразует ввод пользователя (как в «Частном DNS» Android, например `dns.comss.one`,
     * или полную ссылку `https://dns.google/dns-query`) в валидный RFC 8484 DoH URL.
     */
    fun normalizeDohEndpoint(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return "https://dns.comss.one/dns-query"
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            val afterScheme = trimmed.substringAfter("://")
            return if (afterScheme.contains('/')) trimmed else "$trimmed/dns-query"
        }
        val cleanHost = trimmed.removePrefix("tls://").removePrefix("doh://").trimEnd('/')
        return if (cleanHost.contains('/')) "https://$cleanHost" else "https://$cleanHost/dns-query"
    }

    /**
     * Преобразует ввод адресной строки браузера в корректный URL или поисковый запрос.
     */
    fun normalizeWebUrl(raw: String): String {
        val t = raw.trim()
        if (t.isBlank()) return "https://gemini.google.com"
        if (t.startsWith("https://", ignoreCase = true) || t.startsWith("http://", ignoreCase = true)) {
            return t
        }
        val looksLikeDomain = !t.contains(' ') && t.contains('.')
        return if (looksLikeDomain) {
            "https://$t"
        } else {
            "https://www.google.com/search?q=${java.net.URLEncoder.encode(t, "UTF-8")}"
        }
    }
}
