package com.openmusicguessr.app.core.network.wireguard

import com.openmusicguessr.app.core.model.WireGuardConfig
import java.util.Base64

enum class WireGuardParseError {
    EMPTY,
    MISSING_PRIVATE_KEY,
    INVALID_PRIVATE_KEY,
    MISSING_ADDRESS,
    INVALID_ADDRESS,
    MISSING_PEER_PUBLIC_KEY,
    INVALID_PEER_PUBLIC_KEY,
    INVALID_PRESHARED_KEY,
    MISSING_ENDPOINT,
    INVALID_ENDPOINT,
    INVALID_ALLOWED_IPS,
}

sealed interface WireGuardParseResult {
    data class Success(val config: WireGuardConfig) : WireGuardParseResult
    data class Failure(
        val message: String,
        val reason: WireGuardParseError,
    ) : WireGuardParseResult
}

/**
 * Parses standard `wg-quick` / FritzBox / wg-easy / PiVPN `.conf` files into WireGuardConfig.
 * Never log raw configs or keys.
 */
object WireGuardConfigParser {

    private const val WG_KEY_BYTE_LENGTH = 32

    fun parse(
        rawConfig: String,
        defaultProfileName: String = "Home Network",
    ): WireGuardParseResult {
        val cleaned = rawConfig.trim()
        if (cleaned.isEmpty()) return WireGuardParseResult.Failure("WireGuard configuration is empty", WireGuardParseError.EMPTY)

        var currentSection = ""
        var privateKey: String? = null
        val addresses = mutableListOf<String>()
        val dnsServers = mutableListOf<String>()
        var mtu = WireGuardConfig.DEFAULT_MTU

        var peerPublicKey: String? = null
        var presharedKey: String? = null
        var endpoint: String? = null
        val allowedIps = mutableListOf<String>()
        var persistentKeepalive: Int? = null
        var seenPeerSection = false

        for (rawLine in cleaned.lines()) {
            val line = stripComments(rawLine).trim()
            if (line.isEmpty()) continue

            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length - 1).trim().lowercase()
                if (currentSection == "peer") {
                    if (seenPeerSection) currentSection = "ignored_peer" else seenPeerSection = true
                }
                continue
            }

            val equalsIndex = line.indexOf('=')
            if (equalsIndex <= 0) continue
            val key = line.substring(0, equalsIndex).trim().lowercase()
            val value = line.substring(equalsIndex + 1).trim()
            if (value.isEmpty()) continue

            when (currentSection) {
                "interface" -> when (key) {
                    "privatekey" -> privateKey = value
                    "address" -> addresses += splitCsv(value)
                    "dns" -> dnsServers += splitCsv(value)
                    "mtu" -> value.toIntOrNull()?.let { mtu = it.coerceIn(1280, 1500) }
                }

                "peer" -> when (key) {
                    "publickey" -> peerPublicKey = value
                    "presharedkey" -> presharedKey = value
                    "endpoint" -> endpoint = value
                    "allowedips" -> allowedIps += splitCsv(value)
                    "persistentkeepalive" -> value.toIntOrNull()?.let {
                        persistentKeepalive = it.coerceIn(0, 65535)
                    }
                }
            }
        }

        val private = privateKey
            ?: return WireGuardParseResult.Failure("Missing PrivateKey in [Interface]", WireGuardParseError.MISSING_PRIVATE_KEY)
        if (base64KeyToHex(private) == null) {
            return WireGuardParseResult.Failure("Invalid WireGuard PrivateKey (expected 32-byte Base64)", WireGuardParseError.INVALID_PRIVATE_KEY)
        }
        if (addresses.isEmpty()) {
            return WireGuardParseResult.Failure("Missing Address in [Interface]", WireGuardParseError.MISSING_ADDRESS)
        }
        addresses.firstOrNull { !isValidIpOrCidr(it) }?.let {
            return WireGuardParseResult.Failure("Invalid Address in [Interface]: $it", WireGuardParseError.INVALID_ADDRESS)
        }

        val validDns = dnsServers.filter(::isValidIpOrCidr)

        val publicKey = peerPublicKey
            ?: return WireGuardParseResult.Failure("Missing PublicKey in [Peer]", WireGuardParseError.MISSING_PEER_PUBLIC_KEY)
        if (base64KeyToHex(publicKey) == null) {
            return WireGuardParseResult.Failure("Invalid WireGuard Peer PublicKey (expected 32-byte Base64)", WireGuardParseError.INVALID_PEER_PUBLIC_KEY)
        }
        if (presharedKey != null && base64KeyToHex(presharedKey) == null) {
            return WireGuardParseResult.Failure("Invalid WireGuard PresharedKey (expected 32-byte Base64)", WireGuardParseError.INVALID_PRESHARED_KEY)
        }

        val peerEndpoint = endpoint
            ?: return WireGuardParseResult.Failure("Missing Endpoint in [Peer]", WireGuardParseError.MISSING_ENDPOINT)
        if (splitEndpoint(peerEndpoint) == null) {
            return WireGuardParseResult.Failure("Invalid Endpoint format (expected host:port)", WireGuardParseError.INVALID_ENDPOINT)
        }
        allowedIps.firstOrNull { !isValidIpOrCidr(it) }?.let {
            return WireGuardParseResult.Failure("Invalid AllowedIPs entry in [Peer]: $it", WireGuardParseError.INVALID_ALLOWED_IPS)
        }

        return WireGuardParseResult.Success(
            WireGuardConfig(
                profileName = defaultProfileName.trim().ifBlank { "Home Network" },
                privateKeyBase64 = private,
                addresses = addresses.distinct(),
                dnsServers = validDns.distinct(),
                mtu = mtu,
                peerPublicKeyBase64 = publicKey,
                presharedKeyBase64 = presharedKey,
                endpoint = peerEndpoint,
                allowedIps = allowedIps
                    .map(::normalizeAllowedIpCidr)
                    .ifEmpty { listOf("0.0.0.0/0", "::/0") }
                    .distinct(),
                persistentKeepaliveSec = (persistentKeepalive ?: WireGuardConfig.DEFAULT_KEEPALIVE_SEC)
                    .takeIf { it > 0 },
            ),
        )
    }

    fun toUapiConfig(config: WireGuardConfig, resolvedEndpoint: String): String {
        val privateHex = requireNotNull(base64KeyToHex(config.privateKeyBase64))
        val publicHex = requireNotNull(base64KeyToHex(config.peerPublicKeyBase64))
        val pskHex = config.presharedKeyBase64?.let { requireNotNull(base64KeyToHex(it)) }
        val cleanEndpoint = resolvedEndpoint.trim()
        require(!cleanEndpoint.contains('\n') && !cleanEndpoint.contains('\r'))
        return buildString {
            append("private_key=").append(privateHex).append('\n')
            append("replace_peers=true\n")
            append("public_key=").append(publicHex).append('\n')
            pskHex?.let { append("preshared_key=").append(it).append('\n') }
            append("endpoint=").append(cleanEndpoint).append('\n')
            config.allowedIps.forEach { cidr ->
                val normalized = normalizeAllowedIpCidr(cidr)
                require(isValidIpOrCidr(normalized)) { "Invalid allowed_ip entry" }
                append("allowed_ip=").append(normalized).append('\n')
            }
            config.persistentKeepaliveSec?.takeIf { it > 0 }?.let {
                append("persistent_keepalive_interval=").append(it).append('\n')
            }
        }
    }

    fun base64KeyToHex(keyBase64: String): String? {
        val decoded = runCatching { Base64.getDecoder().decode(keyBase64.trim()) }.getOrNull()
            ?: return null
        if (decoded.size != WG_KEY_BYTE_LENGTH) return null
        val hex = StringBuilder(WG_KEY_BYTE_LENGTH * 2)
        for (byte in decoded) {
            val value = byte.toInt() and 0xFF
            hex.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return hex.toString()
    }

    fun splitEndpoint(endpoint: String): Pair<String, Int>? {
        val trimmed = endpoint.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("[")) {
            val close = trimmed.indexOf(']')
            if (close <= 1 || close + 2 >= trimmed.length || trimmed[close + 1] != ':') return null
            val host = trimmed.substring(1, close).trim()
            val port = trimmed.substring(close + 2).trim().toIntOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535) null else host to port
        } else {
            val colon = trimmed.lastIndexOf(':')
            if (colon <= 0 || colon == trimmed.lastIndex) return null
            val host = trimmed.substring(0, colon).trim()
            val port = trimmed.substring(colon + 1).trim().toIntOrNull() ?: return null
            if (host.isEmpty() || host.contains(':') || port !in 1..65535) null else host to port
        }
    }

    fun formatNumericEndpoint(ipAddress: String, port: Int): String =
        if (ipAddress.contains(':') && !ipAddress.startsWith("[")) "[$ipAddress]:$port" else "$ipAddress:$port"

    fun isValidIpOrCidr(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it == '\n' || it == '\r' }) return false
        val slash = trimmed.indexOf('/')
        val ip = if (slash >= 0) trimmed.substring(0, slash) else trimmed
        val prefix = if (slash >= 0) trimmed.substring(slash + 1) else null
        if (ip.isEmpty()) return false
        val isIpv4 = isValidIpv4(ip)
        val isIpv6 = !isIpv4 && isValidIpv6(ip)
        if (!isIpv4 && !isIpv6) return false
        if (prefix != null) {
            val value = prefix.toIntOrNull() ?: return false
            if (value !in 0..(if (isIpv4) 32 else 128)) return false
        }
        return true
    }

    private fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    private fun isValidIpv6(ip: String): Boolean {
        if (!ip.contains(':') || ip.contains(":::")) return false
        if (ip.indexOf("::") != ip.lastIndexOf("::")) return false
        val cleaned = ip.removePrefix("::").removeSuffix("::")
        if (cleaned.isEmpty()) return true
        val groups = cleaned.split(':').filter { it.isNotEmpty() }
        if (groups.size > 8) return false
        return groups.all { group ->
            group.length in 1..4 && group.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }
    }

    private fun normalizeAllowedIpCidr(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.contains('/')) return trimmed
        return if (trimmed.contains(':')) "$trimmed/128" else "$trimmed/32"
    }

    private fun stripComments(line: String): String {
        val hash = line.indexOf('#')
        val semicolon = line.indexOf(';')
        val cut = listOf(hash, semicolon).filter { it >= 0 }.minOrNull()
        return if (cut != null) line.substring(0, cut) else line
    }

    private fun splitCsv(value: String): List<String> =
        value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private val HEX = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
}
