# SHOW RADAR R8 / ProGuard keep rules
# Preserves JSON models, OkHttp/Okio internals, parser DTOs, and Stealth WebView JS hooks.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod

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

# App models, DataStore serialization targets, and parser DTOs
-keep class com.example.model.** { *; }
-keep class com.example.data.MovieSearchHit { *; }
-keep class com.example.parser.** { *; }
-keep class com.example.engine.CachedShowEnrichment { *; }

# Stealth WebView JS evaluation & Chromium callbacks
-keepclassmembers class com.example.network.StealthWebViewFetcher {
    public *;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
