plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.netplatform.core.networkstate"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:common"))
    api(libs.kotlinx.coroutines.android)
}
