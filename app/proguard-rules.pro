# SHOW RADAR R8 / ProGuard keep rules
# Preserves JSON models, enums, services, receivers, OkHttp/Okio internals, parser DTOs, and Stealth WebView JS hooks.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod

# Entry points & Android components declared in AndroidManifest.xml
-keep class com.example.MainActivity { *; }
-keep class com.example.service.RadarMonitorService { *; }
-keep class com.example.receiver.BootCompletedReceiver { *; }
-keep class com.example.receiver.MuteShowReceiver { *; }

# Keep enums used in DataStore serialization, UI state & reflection
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Core Android JSON & networking
-keep class org.json.** { *; }
-dontwarn org.json.**

-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Coroutines & reflection/DataStore safety
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# App models, DataStore serialization targets, and parser DTOs
-keep class com.example.model.** { *; }
-keep class com.example.data.MovieSearchHit { *; }
-keep class com.example.parser.** { *; }
-keep class com.example.engine.CachedShowEnrichment { *; }
-keep class com.example.ui.theme.CinephileTheme { *; }
-keep class com.example.ui.theme.ThemeMode { *; }

# Stealth WebView JS evaluation & Chromium callbacks
-keepclassmembers class com.example.network.StealthWebViewFetcher {
    public *;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
