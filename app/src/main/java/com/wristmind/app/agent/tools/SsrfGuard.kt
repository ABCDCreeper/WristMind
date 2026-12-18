package com.wristmind.app.agent.tools

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

data class ValidatedUrl(
    val url: HttpUrl,
    val addresses: List<InetAddress>
)

/**
 * Validates HTTP(S) URLs and resolved IP addresses to prevent Server-Side Request Forgery (SSRF)
 * against loopback, RFC1918 private networks, link-local metadata endpoints, and IPv6 local scopes.
 */
object SsrfGuard {

    fun validateUrl(
        url: String,
        resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
    ): Result<HttpUrl> = validateUrlWithAddresses(url, resolver).map { it.url }

    fun validateUrlWithAddresses(
        url: String,
        resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
    ): Result<ValidatedUrl> = runCatching {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "URL cannot be blank" }
        require(trimmed.none { it.isISOControl() }) { "URL contains control characters" }

        val httpUrl = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid or unsupported URL scheme (only http/https allowed)")

        require(httpUrl.scheme == "http" || httpUrl.scheme == "https") {
            "Unsupported URL scheme '${httpUrl.scheme}'"
        }
        require(httpUrl.username.isEmpty() && httpUrl.password.isEmpty()) {
            "URLs with embedded credentials are not allowed"
        }

        val normalizedHost = httpUrl.host.trimEnd('.').lowercase()
        require(normalizedHost.isNotEmpty()) { "URL host cannot be empty" }
        require(!isBlockedHostname(normalizedHost)) {
            "Blocked local or internal hostname '$normalizedHost'"
        }

        val addresses = resolver(httpUrl.host)
        require(addresses.isNotEmpty()) { "Could not resolve host '${httpUrl.host}'" }

        for (address in addresses) {
            require(!isBlockedAddress(address)) {
                "Blocked non-public IP address '${address.hostAddress}' for host '${httpUrl.host}'"
            }
        }

        ValidatedUrl(url = httpUrl, addresses = addresses)
    }

    internal fun isBlockedHostname(normalizedHost: String): Boolean {
        if (normalizedHost == "localhost" || normalizedHost == "localhost.localdomain") return true
        if (normalizedHost.endsWith(".localhost")) return true
        if (normalizedHost.endsWith(".local")) return true
        if (normalizedHost.endsWith(".internal")) return true
        return false
    }

    internal fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }

        val bytes = address.address
        return when (address) {
            is Inet4Address -> isBlockedIpv4Bytes(bytes)
            is Inet6Address -> isBlockedIpv6Bytes(bytes)
            else -> bytes.size != 4 || isBlockedIpv4Bytes(bytes)
        }
    }

    private fun isBlockedIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF

        return when {
            b0 == 0 -> true                             // 0.0.0.0/8 ("this network")
            b0 == 10 -> true                            // 10.0.0.0/8 (RFC 1918)
            b0 == 100 && b1 in 64..127 -> true          // 100.64.0.0/10 (CGNAT RFC 6598)
            b0 == 127 -> true                           // 127.0.0.0/8 (Loopback)
            b0 == 169 && b1 == 254 -> true              // 169.254.0.0/16 (Link-local)
            b0 == 172 && b1 in 16..31 -> true           // 172.16.0.0/12 (RFC 1918)
            b0 == 192 && b1 == 0 && b2 == 0 -> true     // 192.0.0.0/24 (IETF protocol assignments)
            b0 == 192 && b1 == 168 -> true              // 192.168.0.0/16 (RFC 1918)
            b0 == 198 && (b1 == 18 || b1 == 19) -> true // 198.18.0.0/15 (Benchmarking)
            b0 >= 224 -> true                           // 224.0.0.0/4 Multicast & 240.0.0.0/4 Reserved/Broadcast
            else -> false
        }
    }

    private fun isBlockedIpv6Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF

        // Unique Local Addresses fc00::/7 (fc00::/8 and fd00::/8)
        if ((b0 and 0xFE) == 0xFC) return true
        // Link-local fe80::/10
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
        // Deprecated site-local fec0::/10
        if (b0 == 0xFE && (b1 and 0xC0) == 0xC0) return true
        // Multicast ff00::/8
        if (b0 == 0xFF) return true

        // IPv4-mapped IPv6 ::ffff:0:0/96
        if (isZeroRange(bytes, 0, 10) &&
            (bytes[10].toInt() and 0xFF) == 0xFF &&
            (bytes[11].toInt() and 0xFF) == 0xFF
        ) {
            return isBlockedIpv4Bytes(bytes.copyOfRange(12, 16))
        }

        // IPv4-compatible IPv6 ::/96 (includes :: and ::1)
        if (isZeroRange(bytes, 0, 12)) {
            if (isZeroRange(bytes, 12, 16)) return true
            if (bytes[12] == 0.toByte() &&
                bytes[13] == 0.toByte() &&
                bytes[14] == 0.toByte() &&
                bytes[15] == 1.toByte()
            ) {
                return true
            }
            return isBlockedIpv4Bytes(bytes.copyOfRange(12, 16))
        }

        // IPv4-translated IPv6 ::ffff:0:0/96 (SIIT)
        if (isZeroRange(bytes, 0, 8) &&
            (bytes[8].toInt() and 0xFF) == 0xFF &&
            (bytes[9].toInt() and 0xFF) == 0xFF &&
            bytes[10] == 0.toByte() &&
            bytes[11] == 0.toByte()
        ) {
            return isBlockedIpv4Bytes(bytes.copyOfRange(12, 16))
        }

        // NAT64 64:ff9b::/96 and 64:ff9b:1::/48
        if (b0 == 0x00 &&
            b1 == 0x64 &&
            (bytes[2].toInt() and 0xFF) == 0xFF &&
            (bytes[3].toInt() and 0xFF) == 0x9B
        ) {
            return isBlockedIpv4Bytes(bytes.copyOfRange(12, 16))
        }

        // 6to4 2002::/16 (embedded IPv4 in bytes[2..5])
        if (b0 == 0x20 && b1 == 0x02) {
            return isBlockedIpv4Bytes(bytes.copyOfRange(2, 6))
        }

        // Teredo 2001:0000::/32 (embedded obfuscated IPv4 in bytes[12..15] XOR 0xFF)
        if (b0 == 0x20 && b1 == 0x01 && bytes[2] == 0.toByte() && bytes[3] == 0.toByte()) {
            val teredoIpv4 = ByteArray(4) { idx -> (bytes[12 + idx].toInt() xor 0xFF).toByte() }
            return isBlockedIpv4Bytes(teredoIpv4)
        }

        return false
    }

    private fun isZeroRange(bytes: ByteArray, fromIndex: Int, toIndex: Int): Boolean {
        for (i in fromIndex until toIndex) {
            if (bytes[i] != 0.toByte()) return false
        }
        return true
    }
}
