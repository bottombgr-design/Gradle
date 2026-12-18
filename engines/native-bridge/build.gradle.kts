plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.netplatform.engines.nativebridge"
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
        // libnpengines.so is built by native/engines/build-android.sh (Go + Android NDK). When it
        // has not been built the directory is absent and the bridge reports "not loaded".
        getByName("main").jniLibs.directories.add(
            rootProject.layout.projectDirectory.dir("native/engines/build/jniLibs").asFile.path,
        )
    }
}

dependencies {
    api(project(":engines:wireguard"))
    api(project(":engines:xray"))
}
