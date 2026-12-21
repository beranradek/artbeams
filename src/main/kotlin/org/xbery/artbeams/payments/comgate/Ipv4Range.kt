package org.xbery.artbeams.payments.comgate

/**
 * IPv4 address range in CIDR notation (IPv4 or IPv4/MASK), parsed without DNS lookups.
 *
 * @author Radek Beran
 */
data class Ipv4Range(
    private val network: Long,
    private val prefixLength: Int
) {
    private val mask: Long = if (prefixLength == 0) 0L else (0xFFFFFFFFL shl (32 - prefixLength)) and 0xFFFFFFFFL

    fun contains(address: Long): Boolean = (address and mask) == (network and mask)

    companion object {
        private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
        private const val IPV4_MAPPED_IPV6_PREFIX = "::ffff:"

        /** Parses "a.b.c.d" or "a.b.c.d/n"; returns null for invalid input. */
        fun parse(value: String): Ipv4Range? {
            val parts = value.trim().split('/')
            if (parts.size > 2) return null
            val address = parseAddress(parts[0]) ?: return null
            val prefix = if (parts.size == 2) parts[1].toIntOrNull() ?: return null else 32
            if (prefix !in 0..32) return null
            return Ipv4Range(address, prefix)
        }

        /** Parses an IPv4 address (also IPv4-mapped IPv6 "::ffff:a.b.c.d") to a number; null if not IPv4. */
        fun parseAddress(value: String): Long? {
            val text = value.trim().lowercase().removePrefix(IPV4_MAPPED_IPV6_PREFIX)
            val match = IPV4_REGEX.matchEntire(text) ?: return null
            var result = 0L
            for (group in match.groupValues.drop(1)) {
                val octet = group.toInt()
                if (octet > 255) return null
                result = (result shl 8) or octet.toLong()
            }
            return result
        }
    }
}
