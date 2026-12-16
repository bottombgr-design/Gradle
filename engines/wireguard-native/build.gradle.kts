plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.netplatform.engines.wireguardnative"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets {
        // libnpwg.so is built by native/wireguard/build-android.sh (Go + Android NDK). When it
        // has not been built the directory is absent and the bridge reports "not loaded".
        getByName("main").jniLibs.directories.add(
            rootProject.layout.projectDirectory.dir("native/wireguard/build/jniLibs").asFile.path,
        )
    }
}

dependencies {
    api(project(":engines:wireguard"))
}
