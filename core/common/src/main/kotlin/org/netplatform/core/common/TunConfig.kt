package org.netplatform.core.common


data class IpPrefix(val address: String, val prefixLength: Int) {
    val isIpv6: Boolean get() = ':' in address

    companion object {
        private val digits = Regex("""\d{1,3}""")

        /** Parses "address/length". A missing length means a single host. Returns null if invalid. */
        fun parse(text: String): IpPrefix? {
            val address = text.substringBefore('/')
            val v6 = IpLiteral.isIpv6(address)
            if (!v6 && !IpLiteral.isIpv4(address)) return null
            val max = if (v6) 128 else 32
            if ('/' !in text) return IpPrefix(address, max)
            val length = text.substringAfter('/')
            if (!digits.matches(length)) return null
            return length.toInt().takeIf { it <= max }?.let { IpPrefix(address, it) }
        }
    }
}

data class TunConfig(val mtu: Int, val addresses: List<IpPrefix>, val routes: List<IpPrefix>) {
    /**
     * Phase 02 guard. Nothing forwards traffic yet, so the tunnel may only capture
     * reserved test ranges. Anything wider would cut off the device's connectivity.
     */
    fun capturesOnlyNarrowRanges(): Boolean = routes.all {
        if (it.isIpv6) it.prefixLength >= MIN_IPV6_ROUTE_PREFIX else it.prefixLength >= MIN_IPV4_ROUTE_PREFIX
    }

    companion object {
        const val MIN_IPV4_ROUTE_PREFIX = 15
        const val MIN_IPV6_ROUTE_PREFIX = 32

        /**
         * Widest routes an engine tunnel may capture. A tunnel that captures most traffic needs
         * the kill switch (Phase 08) so that an engine failure cannot silently send protected
         * traffic directly or silently drop everything the user relies on. Until then those
         * configurations are refused with an explanation instead of being half-honoured.
         */
        const val MIN_ENGINE_IPV4_ROUTE_PREFIX = 8
        const val MIN_ENGINE_IPV6_ROUTE_PREFIX = 16
        const val MIN_ENGINE_MTU = 1280
        const val MAX_ENGINE_MTU = 1500
        const val MAX_ENGINE_ROUTES = 256

        /** Builds the tunnel for an engine from its profile's addresses and routes, or says why not. */
        fun forEngine(mtu: Int, addresses: List<IpPrefix>, routes: List<IpPrefix>): EngineTunResult {
            if (mtu !in MIN_ENGINE_MTU..MAX_ENGINE_MTU) {
                return EngineTunResult.Rejected("The MTU must be between $MIN_ENGINE_MTU and $MAX_ENGINE_MTU")
            }
            if (addresses.isEmpty()) return EngineTunResult.Rejected("The profile has no interface address")
            val distinctRoutes = routes.distinct()
            if (distinctRoutes.isEmpty()) return EngineTunResult.Rejected("The profile routes no traffic through the tunnel")
            if (distinctRoutes.size > MAX_ENGINE_ROUTES) {
                return EngineTunResult.Rejected("The profile has more than $MAX_ENGINE_ROUTES routes")
            }
            val tooWide = distinctRoutes.any {
                it.prefixLength < (if (it.isIpv6) MIN_ENGINE_IPV6_ROUTE_PREFIX else MIN_ENGINE_IPV4_ROUTE_PREFIX)
            }
            if (tooWide) {
                return EngineTunResult.Rejected(
                    "Routes this wide would send most traffic through the tunnel. " +
                        "Full-tunnel routing is not available until the kill switch exists",
                )
            }
            return EngineTunResult.Ready(TunConfig(mtu, addresses.distinct(), distinctRoutes))
        }

        /** 198.18.0.0/15 (RFC 2544 benchmarking) and 2001:db8::/32 (RFC 3849 documentation). */
        val TestRangeOnly = TunConfig(
            mtu = 1500,
            addresses = listOf(IpPrefix("198.18.0.1", 32), IpPrefix("fd6e:7000::1", 128)),
            routes = listOf(IpPrefix("198.18.0.0", 15), IpPrefix("2001:db8::", 32)),
        )
    }
}

sealed interface EngineTunResult {
    data class Ready(val config: TunConfig) : EngineTunResult

    /** [reason] is safe to show to the user. */
    data class Rejected(val reason: String) : EngineTunResult
}
