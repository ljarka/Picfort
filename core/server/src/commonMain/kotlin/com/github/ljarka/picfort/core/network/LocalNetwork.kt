package com.github.ljarka.picfort.core.network

/** Why plain http to [host] was refused, as the UI tells it. */
fun cleartextNotAllowedMessage(host: String): String =
    "Unencrypted http:// is only allowed on your local network ($host). Use https://."

private val LOCAL_SUFFIXES = listOf(
    ".local",
    ".lan",
    ".home",
    ".home.arpa",
    ".internal",
    ".localdomain",
    ".ts.net", // Tailscale MagicDNS: traffic is already encrypted by WireGuard
)

/**
 * The scheme for an address typed without one ("photos.example.com", "192.168.0.10:2283"):
 * http:// on the local network (self-hosted servers usually have no certificate there),
 * https:// everywhere else, where plain http would be refused anyway.
 */
fun defaultSchemeFor(address: String): String {
    val host = address.trim().substringBefore('/').let { hostPort ->
        if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
    }
    return if (isLocalNetworkHost(host)) "http://" else "https://"
}

/** True for hosts that can only be reached on a local network or VPN. Never does DNS. */
fun isLocalNetworkHost(host: String): Boolean {
    val h = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
    if (h.isEmpty()) return false
    if (h == "localhost") return true

    parseIpv4(h)?.let { (a, b) ->
        return a == 10 ||
            a == 127 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254) ||
            (a == 100 && b in 64..127) // CGNAT range, used by Tailscale
    }

    if (':' in h) { // IPv6 literal
        return h == "::1" ||
            h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb") ||
            h.startsWith("fc") || h.startsWith("fd")
    }

    if ('.' !in h) return true // single-label name, resolved by the local router
    return LOCAL_SUFFIXES.any { h.endsWith(it) }
}

private fun parseIpv4(host: String): Pair<Int, Int>? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = parts.map { p -> p.toIntOrNull()?.takeIf { it in 0..255 && p.isNotEmpty() } ?: return null }
    return Pair(octets[0], octets[1])
}
