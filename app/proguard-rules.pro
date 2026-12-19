# ==============================================================================
# Aster (com.adong.adchat) Release R8 / ProGuard Rules
# Precision-audited keep rules (no broad com.adong.adchat.** wildcards).
# ==============================================================================

# 1. Preserve stack trace diagnostics with anonymized source file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 2. WebView @JavascriptInterface bridges
# Keep RuntimeVisibleAnnotations (*Annotation*) & JavascriptInterface so Chromium
# reflection (Method.isAnnotationPresent(JavascriptInterface.class)) succeeds in R8 full mode.
-keepattributes *Annotation*,JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.adong.adchat.ui.components.OfflinePanelActionBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.adong.adchat.ui.components.OfflineHeightBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# 3. Aster Enums
# Used with Enum.valueOf(String) for JSON persistence (RpModels, RpPersona, RpLorebooks,
# RpContracts, ChatIllustration, StoryCast) and Bundle/Serializable state restoration
# via rememberSaveable (AppPage, StorySetupPhase, SettingsDestination).
-keepclassmembers enum com.adong.adchat.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}

# 4. AndroidViewModel constructors (instantiated reflectively by AndroidViewModelFactory)
-keepclassmembers class com.adong.adchat.** extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# 5. PDFBox Android + BouncyCastle PDF standard encryption algorithms
# Keeps only providers/ciphers/digests needed by PDFBox so R8 can strip unused
# PQC, CMS, TSP, OpenPGP, and other heavy BouncyCastle modules.
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.AES** { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.ARC4** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.MD5** { *; }
-keep class org.bouncycastle.jcajce.provider.digest.SHA** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.RSA** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.X509** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.rsa.** { *; }
-keep class org.bouncycastle.jcajce.provider.keystore.BC** { *; }
-keep class org.bouncycastle.jcajce.provider.drbg.DRBG** { *; }

-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.bind.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.apache.commons.logging.**

# 6. ZXing (Bilibili TV auth QR rendering)
-keepclassmembers enum com.google.zxing.EncodeHintType {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}

# 7. Jsoup / Okio / optional JVM & annotation references
-dontwarn org.jspecify.annotations.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.*

# Shizuku creates the short-lived capture endpoint by class name.
-keep class com.adong.adchat.supermode.SelectionCapture { *; }
