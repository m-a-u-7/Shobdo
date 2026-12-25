# ProGuard / R8 rules for Kiebord

# Keep JNI / Rust NativeEngine methods
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.codepotro.borno.feature.ime.NativeEngine {
    *;
}

# Keep Activities, Services, and components launched by intent or reflection
-keep class com.codepotro.borno.kiebord.MainActivity { *; }
-keep class com.codepotro.borno.feature.ime.KiebordService { *; }
-keep class com.codepotro.borno.feature.ime.voice.VoicePermissionActivity { *; }
-keep class androidx.emoji2.emojipicker.BundledEmojiListLoader { *; }

# Keep @Keep annotations (Firestore & Cloud models)
-keep @androidx.annotation.Keep class * { *; }
-keep class com.codepotro.borno.kiebord.cloud.** { *; }

# Keep Jetpack Credential Manager & Google Sign-In reflection/ServiceLoader classes
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keepnames class * implements androidx.credentials.CredentialProvider

# Keep Firebase Auth, App Check, Firestore & AI Logic runtime serialization
-keep class com.google.firebase.auth.** { *; }
-keep class com.google.firebase.appcheck.** { *; }
-keep class com.google.firebase.firestore.** { *; }
-keep class com.google.firebase.ai.** { *; }

# Keep Kotlinx Serialization data models & Ktor networking classes
-keepattributes *Annotation*,InnerClasses,Signature,Exceptions
-dontnote kotlinx.serialization.SerializationKt

-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.codepotro.borno.common.model.** { *; }
-keep class com.codepotro.borno.theme.** { *; }
-keep class com.codepotro.borno.data.layout.** { *; }
