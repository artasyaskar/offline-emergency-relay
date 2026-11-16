# Release shrinking is disabled in build.gradle.kts (isMinifyEnabled = false).
# These rules keep the protocol classes if minification is enabled later.
-keep class com.afternet.protocol.** { *; }
