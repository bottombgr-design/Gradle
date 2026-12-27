plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.netplatform.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "org.netplatform.android"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // Shrinking and signing are configured in Phase 10.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:engine-api"))
    implementation(project(":core:network-state"))
    implementation(project(":core:tun"))
    implementation(project(":core:vpn-service"))
    implementation(project(":design-system:theme"))
    implementation(project(":design-system:components"))
    implementation(project(":data:encrypted-config"))
    implementation(project(":data:traffic-store"))
    implementation(project(":engines:local"))
    implementation(project(":features:local"))
    implementation(project(":core:monitoring"))
    implementation(project(":engines:wireguard"))
    implementation(project(":engines:xray"))
    implementation(project(":engines:native-bridge"))
    implementation(project(":features:dashboard"))
    implementation(project(":features:vpn-engines"))
    implementation(project(":features:scanner"))
    implementation(project(":features:applications"))
    implementation(project(":features:traffic"))
    implementation(project(":features:rules"))
    implementation(project(":features:settings"))
    implementation(project(":features:wireguard"))
    implementation(project(":features:xray"))
    implementation(project(":features:combined"))

    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    testImplementation(libs.junit4)

    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.core)
    debugImplementation(libs.compose.ui.test.manifest)
}
