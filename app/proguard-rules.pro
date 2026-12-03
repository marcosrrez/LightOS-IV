# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.lightos.iv.**$$serializer { *; }
-keepclassmembers class com.lightos.iv.** { *** Companion; }
-keepclasseswithmembers class com.lightos.iv.** { kotlinx.serialization.KSerializer serializer(...); }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**

# Anthropic's SDK brings its own rules. This one is an annotation that OpenTelemetry's build
# uses and nothing needs at run time. Only it, so that anything really missing still fails.
-dontwarn com.google.auto.value.AutoValue

# jsoup (reading pages as words): its optional regex engine is not included.
-dontwarn com.google.re2j.**
