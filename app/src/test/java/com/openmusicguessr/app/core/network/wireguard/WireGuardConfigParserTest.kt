package com.openmusicguessr.app.core.network.wireguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireGuardConfigParserTest {

    private val privateKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    private val publicKey = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="

    private fun validConfig(): String = """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.7.0.2/32, fd00::2/128
        DNS = 10.7.0.1, fritz.box
        MTU = 1420

        [Peer]
        PublicKey = $publicKey
        PresharedKey = $privateKey
        Endpoint = home.example.org:51820
        AllowedIPs = 192.168.178.0/24, 10.0.0.0/8
        PersistentKeepalive = 25
    """.trimIndent()

    @Test
    fun `parses a complete wg-quick config`() {
        val result = WireGuardConfigParser.parse(validConfig(), "Home")
        assertTrue(result is WireGuardParseResult.Success)
        val config = (result as WireGuardParseResult.Success).config
        assertEquals("Home", config.profileName)
        assertEquals(privateKey, config.privateKeyBase64)
        assertEquals(publicKey, config.peerPublicKeyBase64)
        assertEquals(privateKey, config.presharedKeyBase64)
        assertEquals("home.example.org:51820", config.endpoint)
        assertEquals(1420, config.mtu)
        assertEquals(listOf("10.7.0.2/32", "fd00::2/128"), config.addresses)
        assertEquals(listOf("10.7.0.1"), config.dnsServers)
        assertEquals(listOf("192.168.178.0/24", "10.0.0.0/8"), config.allowedIps)
        assertEquals(25, config.persistentKeepaliveSec)
    }

    @Test
    fun `supports CRLF comments and IPv6 endpoints`() {
        val raw = buildString {
            append("[Interface]\r\n")
            append("# comment\r\n")
            append("PrivateKey = $privateKey\r\n")
            append("Address = 10.0.0.2/32\r\n")
            append("[Peer]\r\n")
            append("PublicKey = $publicKey\r\n")
            append("Endpoint = [2001:db8::1]:51820\r\n")
            append("AllowedIPs = 0.0.0.0/0\r\n")
        }
        val config = (WireGuardConfigParser.parse(raw) as WireGuardParseResult.Success).config
        assertEquals("[2001:db8::1]:51820", config.endpoint)
        assertEquals(listOf("0.0.0.0/0"), config.allowedIps)
    }

    @Test
    fun `omits invalid DNS search domains but keeps valid IPs`() {
        val raw = validConfig().replace("DNS = 10.7.0.1, fritz.box", "DNS = fritz.box, 1.1.1.1, 9.9.9.9")
        val config = (WireGuardConfigParser.parse(raw) as WireGuardParseResult.Success).config
        assertEquals(listOf("1.1.1.1", "9.9.9.9"), config.dnsServers)
    }

    @Test
    fun `clamps MTU and defaults keepalive`() {
        val raw = validConfig()
            .replace("MTU = 1420", "MTU = 9000")
            .replace("PersistentKeepalive = 25", "")
        val config = (WireGuardConfigParser.parse(raw) as WireGuardParseResult.Success).config
        assertEquals(1500, config.mtu)
        assertEquals(25, config.persistentKeepaliveSec)
    }

    @Test
    fun `defaults AllowedIPs to full tunnel when missing`() {
        val raw = validConfig().replace("AllowedIPs = 192.168.178.0/24, 10.0.0.0/8", "")
        val config = (WireGuardConfigParser.parse(raw) as WireGuardParseResult.Success).config
        assertEquals(listOf("0.0.0.0/0", "::/0"), config.allowedIps)
    }

    @Test
    fun `only first peer section is used`() {
        val raw = validConfig() + "\n[Peer]\nPublicKey = $privateKey\nEndpoint = other:1\nAllowedIPs = 10.1.0.0/16"
        val config = (WireGuardConfigParser.parse(raw) as WireGuardParseResult.Success).config
        assertEquals("home.example.org:51820", config.endpoint)
        assertEquals(listOf("192.168.178.0/24", "10.0.0.0/8"), config.allowedIps)
    }

    @Test
    fun `rejects empty and missing required fields`() {
        assertTrue(WireGuardConfigParser.parse("") is WireGuardParseResult.Failure)
        val noPrivate = validConfig().replace("PrivateKey = $privateKey", "")
        assertTrue(WireGuardConfigParser.parse(noPrivate) is WireGuardParseResult.Failure)
        val noAddress = validConfig().replace("Address = 10.7.0.2/32, fd00::2/128", "")
        assertTrue(WireGuardConfigParser.parse(noAddress) is WireGuardParseResult.Failure)
        val noPeer = validConfig().replace("PublicKey = $publicKey", "")
        assertTrue(WireGuardConfigParser.parse(noPeer) is WireGuardParseResult.Failure)
        val noEndpoint = validConfig().replace("Endpoint = home.example.org:51820", "")
        assertTrue(WireGuardConfigParser.parse(noEndpoint) is WireGuardParseResult.Failure)
    }

    @Test
    fun `rejects invalid keys addresses and endpoints`() {
        assertTrue(
            WireGuardConfigParser.parse(validConfig().replace(privateKey, "not-base64"))
                is WireGuardParseResult.Failure,
        )
        assertTrue(
            WireGuardConfigParser.parse(validConfig().replace("10.7.0.2/32", "999.1.1.1/32"))
                is WireGuardParseResult.Failure,
        )
        assertTrue(
            WireGuardConfigParser.parse(validConfig().replace("home.example.org:51820", "no-port"))
                is WireGuardParseResult.Failure,
        )
        assertTrue(
            WireGuardConfigParser.parse(validConfig().replace("192.168.178.0/24", "not-an-ip"))
                is WireGuardParseResult.Failure,
        )
    }

    @Test
    fun `splits IPv4 hostname and IPv6 endpoints`() {
        assertEquals("1.2.3.4" to 51820, WireGuardConfigParser.splitEndpoint("1.2.3.4:51820"))
        assertEquals("vpn.example.org" to 443, WireGuardConfigParser.splitEndpoint("vpn.example.org:443"))
        assertEquals("2001:db8::1" to 51820, WireGuardConfigParser.splitEndpoint("[2001:db8::1]:51820"))
        assertNull(WireGuardConfigParser.splitEndpoint("1.2.3.4"))
        assertNull(WireGuardConfigParser.splitEndpoint("1.2.3.4:0"))
        assertNull(WireGuardConfigParser.splitEndpoint("1.2.3.4:70000"))
    }

    @Test
    fun `converts base64 keys to lowercase hex`() {
        assertEquals("00".repeat(32), WireGuardConfigParser.base64KeyToHex(privateKey))
        assertEquals("01".repeat(32), WireGuardConfigParser.base64KeyToHex(publicKey))
        assertNull(WireGuardConfigParser.base64KeyToHex("short"))
    }

    @Test
    fun `builds UAPI config with hex keys and endpoints`() {
        val config = (WireGuardConfigParser.parse(validConfig()) as WireGuardParseResult.Success).config
        val uapi = WireGuardConfigParser.toUapiConfig(config, "203.0.113.5:51820")
        assertTrue(uapi.contains("private_key=${"00".repeat(32)}"))
        assertTrue(uapi.contains("public_key=${"01".repeat(32)}"))
        assertTrue(uapi.contains("preshared_key=${"00".repeat(32)}"))
        assertTrue(uapi.contains("endpoint=203.0.113.5:51820"))
        assertTrue(uapi.contains("allowed_ip=192.168.178.0/24"))
        assertTrue(uapi.contains("persistent_keepalive_interval=25"))
        assertTrue("PrivateKey" !in uapi)
    }

    @Test
    fun `rejects newline injection in endpoint`() {
        val config = (WireGuardConfigParser.parse(validConfig()) as WireGuardParseResult.Success).config
        runCatching {
            WireGuardConfigParser.toUapiConfig(config, "1.2.3.4:51820\nprivate_key=evil")
        }.onSuccess { error("Expected failure") }
    }
}
