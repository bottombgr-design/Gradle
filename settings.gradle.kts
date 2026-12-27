pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "network-platform"

include(":app")
include(":core:common")
include(":core:tun")
include(":core:network-state")
include(":core:vpn-service")
include(":core:security")
include(":core:engine-api")
include(":core:monitoring")
include(":engines:wireguard")
include(":engines:xray")
include(":engines:local")
include(":engines:native-bridge")
include(":data:encrypted-config")
include(":data:traffic-store")
include(":design-system:theme")
include(":design-system:components")
include(":features:dashboard")
include(":features:vpn-engines")
include(":features:scanner")
include(":features:applications")
include(":features:traffic")
include(":features:rules")
include(":features:settings")
include(":features:wireguard")
include(":features:xray")
include(":features:combined")
include(":features:local")
