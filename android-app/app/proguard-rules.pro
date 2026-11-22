# AFTERNET R8 / ProGuard keep rules (Milestone 7 release hardening)

# Keep protocol wire models and kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keep,includedescriptorclasses class com.afternet.protocol.**$$serializer { *; }
-keepclassmembers class com.afternet.protocol.** {
    *** Companion;
}
-keepclasseswithmembers class com.afternet.protocol.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.afternet.protocol.** { *; }

# Keep local LAN gateway serialization payloads
-keep,includedescriptorclasses class com.afternet.gateway.**$$serializer { *; }
-keepclassmembers class com.afternet.gateway.** {
    *** Companion;
}
-keepclasseswithmembers class com.afternet.gateway.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities, projections, storage serializables, and generated database classes
-keep,includedescriptorclasses class com.afternet.storage.**$$serializer { *; }
-keepclassmembers class com.afternet.storage.** {
    *** Companion;
}
-keep class com.afternet.storage.*Entity { *; }
-keep class com.afternet.storage.*Row { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
