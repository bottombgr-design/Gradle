// Versions are pinned in gradle/libs.versions.toml.
// Android modules use the Kotlin support built into the Android Gradle plugin.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
