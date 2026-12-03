// Plugin versions are declared once here (apply false) so the Kotlin/AGP plugins
// load in a single classloader; modules apply them without versions. This removes
// the "Kotlin Gradle plugin was loaded multiple times" warning.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
