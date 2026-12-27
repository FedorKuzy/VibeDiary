package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.InAppBrowserStore
import ru.mesh.expressive.util.DohWireCodec

class InAppBrowserDohTest {

    @Test
    fun `normalizeDohEndpoint converts bare hostname like Android Private DNS`() {
        assertEquals("https://dns.comss.one/dns-query", InAppBrowserStore.normalizeDohEndpoint("dns.comss.one"))
        assertEquals("https://dns.google/dns-query", InAppBrowserStore.normalizeDohEndpoint("https://dns.google"))
        assertEquals("https://cloudflare-dns.com/dns-query", InAppBrowserStore.normalizeDohEndpoint("https://cloudflare-dns.com/dns-query"))
        assertEquals("https://dns.adguard-dns.com/dns-query", InAppBrowserStore.normalizeDohEndpoint("tls://dns.adguard-dns.com/"))
    }

    @Test
    fun `normalizeWebUrl handles bare domains full urls and search queries`() {
        assertEquals("https://gemini.google.com", InAppBrowserStore.normalizeWebUrl("gemini.google.com"))
        assertEquals("https://school.mos.ru/diary", InAppBrowserStore.normalizeWebUrl("https://school.mos.ru/diary"))
        assertTrue(InAppBrowserStore.normalizeWebUrl("формула дискриминанта").startsWith("https://www.google.com/search?q="))
    }

    @Test
    fun `doh wire codec encodes query and parses IPv4 A record answer`() {
        val query = DohWireCodec.buildAQuery("example.com", txId = 0x1234)
        assertTrue(query.size > 12)
        assertEquals(0x12.toByte(), query[0])
        assertEquals(0x34.toByte(), query[1])

        // Build synthetic DNS response with 1 question + 1 A-record (93.184.216.34)
        val resp = byteArrayOf(
            0x12, 0x34, // txId
            0x81.toByte(), 0x80.toByte(), // flags: standard response
            0x00, 0x01, // QDCOUNT = 1
            0x00, 0x01, // ANCOUNT = 1
            0x00, 0x00, 0x00, 0x00,
            // Question: example.com
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x01, 0x00, 0x01,
            // Answer: pointer 0xC00C, type A (1), class IN (1), TTL 60, RDLENGTH 4, IP 93.184.216.34
            0xC0.toByte(), 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x3C,
            0x00, 0x04,
            93.toByte(), 184.toByte(), 216.toByte(), 34.toByte()
        )
        val ips = DohWireCodec.parseIPv4Answers(resp)
        assertEquals(listOf("93.184.216.34"), ips)
    }
}
