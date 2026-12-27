package org.netplatform.android.navigation

/** Screens reachable in the shell. [parent] is the primary destination that contains one (one level only). */
enum class Destination(val route: String, val parent: Destination? = null) {
    DASHBOARD("dashboard"),
    ENGINES("engines"),
    SCANNER("scanner"),
    APPLICATIONS("applications"),
    MORE("more"),
    TRAFFIC("traffic", MORE),
    RULES("rules", MORE),
    SETTINGS("settings", MORE),
    WIREGUARD("wireguard", ENGINES),
    XRAY("xray", ENGINES),
    COMBINED("combined", ENGINES),
    LOCAL("local", ENGINES),
    ;

    /** The item to highlight in the bar or rail. */
    val primary: Destination get() = parent ?: this

    /** Where Back leads, or null to leave the app. */
    fun back(): Destination? = parent ?: DASHBOARD.takeIf { this != DASHBOARD }

    companion object {
        val primaries: List<Destination> get() = entries.filter { it.parent == null }

        fun fromRoute(route: String?): Destination = entries.firstOrNull { it.route == route } ?: DASHBOARD
    }
}

/** Width from which a side rail replaces the bottom bar. */
const val RAIL_MIN_WIDTH_DP = 600

fun usesRail(widthDp: Float): Boolean = widthDp >= RAIL_MIN_WIDTH_DP
