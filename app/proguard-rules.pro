# Videhatak ProGuard / R8 Optimization Rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WebView JS Bridge for MediaSnifferWebViewScreen
-keepclassmembers class com.example.ui.screens.SnifferJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Kotlin Serialization (NavHost @Serializable routes & JSON state persistence)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# youtubedl-android & FFmpeg wrapper
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# ML Kit Vision (Face, Object, OCR, Selfie Segmentation)
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Media3 / ExoPlayer / Transformer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# OkHttp / Zip4j / Biometric / ZXing
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class net.lingala.zip4j.** { *; }
-dontwarn net.lingala.zip4j.**
-keep class androidx.biometric.** { *; }
