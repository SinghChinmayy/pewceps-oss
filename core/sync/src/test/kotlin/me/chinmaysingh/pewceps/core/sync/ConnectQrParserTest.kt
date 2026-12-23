package me.chinmaysingh.pewceps.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectQrParserTest {
    @Test
    fun `parses pairing QR payload`() {
        val raw = "pewceps://connect?v=1&method=tailscale&auth=pair&address=mac.tail1234.ts.net%3A8787&code=abc-123"
        assertEquals(
            ConnectQrPayload.PairCode(ConnectionMethod.TAILSCALE, "mac.tail1234.ts.net:8787", "abc-123"),
            ConnectQrParser.parse(raw),
        )
    }

    @Test
    fun `parses tailscale identity QR payload without token or code`() {
        val raw = "pewceps://connect?v=1&method=tailscale&auth=tailscale&address=mac.tail1234.ts.net%3A8787"
        assertEquals(
            ConnectQrPayload.TailscaleIdentity(ConnectionMethod.TAILSCALE, "mac.tail1234.ts.net:8787"),
            ConnectQrParser.parse(raw),
        )
    }

    @Test
    fun `rejects unrelated or incomplete QR payloads`() {
        assertNull(ConnectQrParser.parse("https://example.com"))
        assertNull(ConnectQrParser.parse("pewceps://connect?auth=pair&address=mac.ts.net:8787"))
        assertNull(ConnectQrParser.parse("pewceps://connect?auth=pair&code=123"))
        assertNull(ConnectQrParser.parse("pewceps://connect?auth=unknown&address=mac.ts.net:8787"))
    }
}
