rootProject.name = "recipe-import-engine"

pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":import-core")
include(":app-core")
include(":import-eval")
include(":nano-app")
include(":app")
include(":androidApp")
