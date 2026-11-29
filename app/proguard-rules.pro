-keep class com.pierfrancescosoffritti.androidyoutubeplayer.** { *; }
-dontwarn com.pierfrancescosoffritti.androidyoutubeplayer.**

# kotlinx.serialization / Ktor / Supabase / OkHttp
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-dontwarn kotlinx.serialization.**
-keep,includedescriptorclasses class com.pratyush.tube.**$$serializer { *; }
-keepclassmembers class com.pratyush.tube.** {
    *** Companion;
}
-keepclasseswithmembers class com.pratyush.tube.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class io.github.jan.supabase.** { *; }
-dontwarn io.github.jan.supabase.**
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
