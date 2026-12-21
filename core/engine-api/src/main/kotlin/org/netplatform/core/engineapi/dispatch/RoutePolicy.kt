package org.netplatform.core.engineapi.dispatch

import java.net.InetAddress
import org.netplatform.core.common.IpPrefix

/** Send traffic for [prefix] through the engine called [engineId]. */
data class DestinationRule(val prefix: IpPrefix, val engineId: String)

/** Send traffic opened by the app with [uid] through the engine called [engineId]. */
data class AppRule(val uid: Int, val engineId: String)

sealed interface RouteDecision {
    /** [byApp] is true when an app rule chose the engine. */
    data class ToEngine(val engineId: String, val byApp: Boolean) : RouteDecision

    /** Nothing matched. The packet is refused; it is never sent around the engines. */
    data object NoRoute : RouteDecision
}

sealed interface RoutePolicyResult {
    data class Ready(val policy: RoutePolicy, val warnings: List<String>) : RoutePolicyResult

    /** Messages are safe to show; they carry no addresses from imported data. */
    data class Invalid(val problems: List<String>) : RoutePolicyResult
}

/**
 * Which engine takes a flow. Precedence, highest first:
 *  1. an app rule for the app that opened the flow;
 *  2. the destination rule with the longest prefix.
 * No rule means no route. There is no fallback to direct routing.
 *
 * Conflicts are refused when the policy is built: two engines for one prefix, two engines for one
 * app, a rule for an engine that does not exist, or a rule that is not a valid prefix.
 * Overlapping prefixes of different lengths are allowed (the longer one wins) and reported as warnings.
 */
class RoutePolicy private constructor(
    private val destinations: List<Compiled>,
    private val apps: Map<Int, String>,
) {
    private class Compiled(val address: ByteArray, val length: Int, val engineId: String)

    val hasAppRules: Boolean get() = apps.isNotEmpty()

    fun decide(uid: Int?, destination: InetAddress): RouteDecision {
        if (uid != null) apps[uid]?.let { return RouteDecision.ToEngine(it, byApp = true) }
        val bytes = destination.address
        var best: Compiled? = null
        for (rule in destinations) {
            if (rule.address.size == bytes.size && matches(rule, bytes) && (best == null || rule.length > best.length)) best = rule
        }
        return best?.let { RouteDecision.ToEngine(it.engineId, byApp = false) } ?: RouteDecision.NoRoute
    }

    companion object {
        const val MAX_RULES = 512

        fun create(
            destinationRules: List<DestinationRule>,
            appRules: List<AppRule>,
            engineIds: Set<String>,
        ): RoutePolicyResult {
            val problems = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            if (destinationRules.size + appRules.size > MAX_RULES) {
                return RoutePolicyResult.Invalid(listOf("At most $MAX_RULES routing rules are supported"))
            }
            val compiled = mutableListOf<Compiled>()
            val seen = mutableMapOf<Pair<List<Byte>, Int>, String>()
            for (rule in destinationRules) {
                if (rule.engineId !in engineIds) problems += "A destination rule names an engine that is not running"
                val bytes = literalBytes(rule.prefix.address)
                val max = if (rule.prefix.isIpv6) 128 else 32
                if (bytes == null || rule.prefix.prefixLength !in 0..max || rule.prefix.prefixLength > bytes.size * 8) {
                    problems += "A destination rule has an invalid address or prefix length"
                    continue
                }
                val network = mask(bytes, rule.prefix.prefixLength)
                val id = network.toList() to rule.prefix.prefixLength
                val previous = seen[id]
                when {
                    previous == null -> { seen[id] = rule.engineId; compiled += Compiled(network, rule.prefix.prefixLength, rule.engineId) }
                    previous != rule.engineId -> problems += "Two engines are assigned to the same destination range"
                    else -> Unit // an exact duplicate adds nothing
                }
            }
            val apps = mutableMapOf<Int, String>()
            for (rule in appRules) {
                if (rule.engineId !in engineIds) problems += "An app rule names an engine that is not running"
                val previous = apps[rule.uid]
                if (previous != null && previous != rule.engineId) problems += "Two engines are assigned to the same app"
                apps[rule.uid] = rule.engineId
            }
            if (problems.isNotEmpty()) return RoutePolicyResult.Invalid(problems.distinct())

            for (a in compiled) for (b in compiled) {
                if (a !== b && a.engineId != b.engineId && a.address.size == b.address.size && a.length < b.length && matches(a, b.address)) {
                    warnings += "A destination range for one engine contains a narrower range for another; the narrower one wins for its addresses"
                }
            }
            return RoutePolicyResult.Ready(RoutePolicy(compiled.toList(), apps.toMap()), warnings.distinct())
        }

        private fun matches(a: Compiled, bytes: ByteArray): Boolean {
            val full = a.length / 8
            for (i in 0 until full) if (a.address[i] != bytes[i]) return false
            val rest = a.length % 8
            if (rest == 0) return true
            val m = (0xFF shl (8 - rest)) and 0xFF
            return (a.address[full].toInt() and m) == (bytes[full].toInt() and m)
        }

        private fun mask(bytes: ByteArray, length: Int): ByteArray {
            val out = bytes.copyOf()
            for (i in out.indices) {
                val bits = (length - i * 8).coerceIn(0, 8)
                out[i] = (out[i].toInt() and ((0xFF shl (8 - bits)) and 0xFF)).toByte()
            }
            return out
        }

        /** Only numeric addresses are accepted, so this never does a name lookup. */
        private fun literalBytes(text: String): ByteArray? {
            val ok = text.isNotEmpty() && text.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' }
            if (!ok) return null
            return try { InetAddress.getByName(text).address } catch (_: Exception) { null }
        }
    }
}
