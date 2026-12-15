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

# youtubedl-android & FFmpeg wrapper (JNI / reflection entry points)
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-dontwarn com.yausername.**

# ML Kit / Media3 / Zip4j / Biometric ship their own consumer ProGuard rules inside AARs.
# Avoiding blanket `{ *; }` keeps lets R8 tree-shake unused classes and shrink Release DEX size.
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.media3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn net.lingala.zip4j.**

# Strip verbose/debug/info logs from Release bytecode
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
