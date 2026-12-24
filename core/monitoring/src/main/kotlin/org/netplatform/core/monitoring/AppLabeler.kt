package org.netplatform.core.monitoring

/** Looks up the package names that share a uid. The Android implementation uses PackageManager. */
fun interface PackageResolver {
    fun packagesForUid(uid: Int): List<String>
}

data class AppLabel(val text: String, val confidence: Attribution)

/**
 * Turns a uid into text for the screen without claiming more than is known.
 *  - no uid: unknown;
 *  - a uid with one package, found by the platform: confirmed;
 *  - a uid shared by several packages: best effort, all names shown;
 *  - a uid with no installed package (system services, removed apps): shown as a uid only.
 */
class AppLabeler(private val packages: PackageResolver) {
    fun label(uid: Int?, attribution: Attribution): AppLabel {
        if (uid == null || attribution == Attribution.UNKNOWN) return AppLabel("Unknown app", Attribution.UNKNOWN)
        val names = try { packages.packagesForUid(uid).distinct().sorted() } catch (_: RuntimeException) { emptyList() }
        return when {
            names.isEmpty() -> AppLabel("uid $uid (no package found)", Attribution.BEST_EFFORT)
            names.size == 1 -> AppLabel(names[0], attribution)
            else -> AppLabel(names.joinToString(", ") + " (shared uid)", Attribution.BEST_EFFORT)
        }
    }
}
