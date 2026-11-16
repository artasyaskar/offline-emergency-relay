// Platform-independent AFTERNET protocol core (pure Kotlin/JVM, no Android dependencies).
// The wire format is specified in docs/AFTERNET_PROTOCOL.md; this module is the Kotlin reference implementation.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test.junit)
}
