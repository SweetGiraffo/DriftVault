# Keep GeckoView classes & JNI callbacks intact
-keep class org.mozilla.** { *; }
-dontwarn org.mozilla.**

# Keep our WebExtension & browser delegate classes intact
-keep class local.drift.vault.browser.** { *; }

# Keep Media3 / ExoPlayer & custom DataSource intact
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep BiometricPrompt intact
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**

# Keep Kotlin metadata & coroutines
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn kotlin.**
-dontwarn kotlinx.**
