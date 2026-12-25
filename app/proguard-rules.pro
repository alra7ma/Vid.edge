# Videhatak ProGuard / R8 Optimization Rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WebView JS Bridge for MediaSnifferWebViewScreen
-keepclassmembers class com.example.ui.screens.SnifferJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Kotlin Serialization relies on the official AAR consumer rules
# (kotlinx-serialization-common.pro & kotlinx-serialization-r8.pro),
# which conditionally keep Companion/INSTANCE/serializer() only for
# @kotlinx.serialization.Serializable types used at runtime.
-dontnote kotlinx.serialization.AnnotationsKt

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# youtubedl-android & FFmpeg wrapper (JNI / reflection entry points)
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-dontwarn com.yausername.**

# Scoped TLS provider dontwarn rules only; AAR libraries ship their own consumer rules.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Strip verbose/debug/info/warning logs from Release bytecode
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
