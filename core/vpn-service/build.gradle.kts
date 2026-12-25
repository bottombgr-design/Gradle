plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.netplatform.core.vpnservice"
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
    api(project(":core:tun"))
    api(project(":core:engine-api"))
    api(project(":core:monitoring"))
    api(project(":core:network-state"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit4)
}
