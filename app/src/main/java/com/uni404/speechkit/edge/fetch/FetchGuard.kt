package com.uni404.speechkit.edge.fetch

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Which addresses a fetch may open: HTTPS only, never this phone or the local network. Checked
 * on the first URL and again on every redirect, in the hidden browser and for direct downloads.
 */
object FetchGuard {
    /** Why [url] can't be fetched, or null if its form is fine (the host's addresses are checked by [resolvePublic]). */
    fun problem(url: String): String? {
        val u = runCatching { URI(url) }.getOrNull() ?: return "Not a valid web address"
        val scheme = u.scheme?.lowercase() ?: return "Not a web address"
        if (scheme != "https") return "Only https:// links are fetched (this is $scheme://)"
        val host = u.host?.lowercase()?.trimEnd('.') ?: return "No host in this address"
        if (u.rawUserInfo != null) return "Addresses with a user name in them aren't fetched"
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home.arpa")
        ) return "This phone and the local network aren't fetched"
        val literal = literal(host)
        if (literal != null && isPrivate(literal)) return "This phone and the local network aren't fetched"
        if (literal == null && !host.contains('.')) return "This phone and the local network aren't fetched"
        return null
    }

    /** An IP address written in the host, or null for a name. */
    internal fun literal(host: String): InetAddress? {
        val h = host.removePrefix("[").removeSuffix("]")
        val isV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(h)
        val isV6 = h.contains(':') && Regex("""[0-9a-fA-F:.%]+""").matches(h)
        // Old-style numeric hosts (2130706433, 0x7f.1) count as addresses too: refuse them outright.
        if (!isV4 && !isV6 && Regex("""(0x[0-9a-fA-F]+|\d+)(\.(0x[0-9a-fA-F]+|\d+))*""").matches(h)) return InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        if (!isV4 && !isV6) return null
        return runCatching { InetAddress.getByName(h) }.getOrNull()
    }

    fun isPrivate(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
        val b = a.address
        if (a is Inet4Address) {
            val x = b[0].toInt() and 0xff
            val y = b[1].toInt() and 0xff
            if (x == 0 || x >= 240) return true // "this network", reserved, broadcast
            if (x == 100 && y in 64..127) return true // carrier-grade NAT
            if (x == 192 && y == 0 && (b[2].toInt() and 0xff) == 0) return true // IETF protocol assignments
            if (x == 198 && (y == 18 || y == 19)) return true // benchmarking
            return false
        }
        if (a is Inet6Address) {
            val x = b[0].toInt() and 0xff
            if (x and 0xfe == 0xfc) return true // unique local fc00::/7
            // IPv4-mapped (::ffff:a.b.c.d) and IPv4-compatible: judge the IPv4 address inside.
            val mapped = (0..9).all { b[it].toInt() == 0 } && (b[10].toInt() and 0xff) == 0xff && (b[11].toInt() and 0xff) == 0xff
            if (mapped || (0..11).all { b[it].toInt() == 0 }) return isPrivate(InetAddress.getByAddress(b.copyOfRange(12, 16)))
            if (x == 0x20 && (b[1].toInt() and 0xff) == 0x02) return true // 6to4 can wrap any IPv4 address
            if (x == 0x00 && (b[1].toInt() and 0xff) == 0x64 && (b[2].toInt() and 0xff) == 0xff && (b[3].toInt() and 0xff) == 0x9b) return true // NAT64
        }
        return false
    }

    /**
     * Looks the host up and refuses it if any of its addresses is this phone or the local
     * network. Blocking (DNS): call off the main thread. Null when it's fine.
     */
    fun resolvePublic(url: String, lookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }): String? {
        problem(url)?.let { return it }
        val host = URI(url).host.trimEnd('.')
        val all = runCatching { lookup(host.removePrefix("[").removeSuffix("]")) }.getOrElse { return "Couldn't find $host (no internet?)" }
        if (all.isEmpty()) return "Couldn't find $host"
        if (all.any { isPrivate(it) }) return "$host points to this phone or the local network, so it isn't fetched"
        return null
    }
}
