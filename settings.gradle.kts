rootProject.name = "bruce-deck"

// :protocol is a pure-Kotlin/JVM module (no Android SDK) so its tests run with
// only a JDK. The Android :app module is added once the SDK is installed.
include(":protocol")
// include(":app")
