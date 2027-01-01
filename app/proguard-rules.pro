# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
-keep class app.hamta.messenger.protocol.** { *; }
-keep class app.hamta.messenger.crypto.** { *; }
-keep class golib.** { *; }
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.** { *; }

# Keep SecureIdentityStateManager from being obfuscated to prevent reflection issues
-keep class app.hamta.messenger.identity.SecureIdentityStateManager {
    private android.content.SharedPreferences prefs;
    *;
}

# Keep all classes that might use reflection
-keep class app.hamta.messenger.favorites.** { *; }
-keep class app.hamta.messenger.nostr.** { *; }
-keep class app.hamta.messenger.identity.** { *; }

# Keep Tor implementation (always included)
-keep class app.hamta.messenger.net.RealTorProvider { *; }

# Arti (Custom Tor implementation in Rust) ProGuard rules
-keep class info.guardianproject.arti.** { *; }
-keep class org.torproject.arti.** { *; }
-keepnames class org.torproject.arti.**
-dontwarn info.guardianproject.arti.**
-dontwarn org.torproject.arti.**

# Gson relies on generic signatures and annotations for (de)serialization
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# Keep app data/protocol classes that Gson or reflection can touch
-keep class app.hamta.messenger.model.** { *; }
-keep class app.hamta.messenger.services.** { *; }
-keep class app.hamta.messenger.mesh.** { *; }
-keep class app.hamta.messenger.p2p.** { *; }
-keep class app.hamta.messenger.geohash.** { *; }
-keep class app.hamta.messenger.noise.** { *; }
-keep class app.hamta.messenger.net.** { *; }
-keep class app.hamta.messenger.ui.debug.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclasseswithmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Strip all Android logging from release builds. No message content, peer IDs,
# keys or exception text can reach logcat or crash reports in production.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static int println(...);
}
