# Open Music Guessr ProGuard/R8 rules

# JNI bridge: keep the native method names and enclosing object intact.
-keep class com.openmusicguessr.app.core.network.wireguard.WireGuardNativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.openmusicguessr.app.**$$serializer { *; }
-keepclassmembers class com.openmusicguessr.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.openmusicguessr.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room generated implementations are referenced reflectively in places.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# OkHttp platform warnings on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep generic signatures used by Hilt / Dagger.
-keepattributes Signature, Exceptions
