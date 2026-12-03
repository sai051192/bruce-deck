pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") } // usb-serial-for-android
    }
}

rootProject.name = "bruce-deck"

// :protocol is a pure-Kotlin/JVM module (no Android SDK) so its tests run with
// only a JDK. :app is the Android (Compose) client; its pure logic layer is
// JVM-unit-tested, its real USB/BLE transports run on device/hardware.
include(":protocol")
include(":app")
