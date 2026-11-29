# Astral release ProGuard / R8 rules

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, RuntimeVisibleTypeAnnotations, AnnotationDefault

# Enum valueOf/values safety under R8 full mode
-keepclassmembers enum com.fahriadison.astral.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# kotlinx.serialization (R8 full mode + @Serializable / $$serializer / Companion / Json)
-dontwarn kotlinx.serialization.**
-dontnote kotlinx.serialization.SerializationKt
-dontnote kotlinx.serialization.internal.PlatformKt
-keep,includedescriptorclasses class com.fahriadison.astral.**$$serializer { *; }
-keepclassmembers class com.fahriadison.astral.** {
    *** Companion;
}
-keepclasseswithmembers class com.fahriadison.astral.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlinx.serialization.json.** { *; }
-keep class kotlinx.serialization.SerializationException { *; }

# Room databases, entities, DAOs, migrations, and query POJOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomDatabase$Callback { *; }
-keep class * extends androidx.room.migration.Migration { *; }
-keep class com.fahriadison.astral.core.database.** { *; }

# Entry points, DI, ViewModel, domain models, and DataStore repositories
-keep class com.fahriadison.astral.AstralApp { *; }
-keep class com.fahriadison.astral.MainActivity { *; }
-keep class com.fahriadison.astral.core.di.AppContainer { *; }
-keep class com.fahriadison.astral.core.model.** { *; }
-keep class com.fahriadison.astral.core.datastore.** { *; }
-keep class com.fahriadison.astral.feature.library.AstralViewModel { *; }
-keep class com.fahriadison.astral.feature.library.AstralViewModelFactory { *; }

# Online music / InnerTube / repository classes
-keep class com.fahriadison.astral.core.source.InnerTubeClient { *; }
-keep class com.fahriadison.astral.core.source.InnerTubeClient$** { *; }
-keep class com.fahriadison.astral.core.source.InnerTubeParser { *; }
-keep class com.fahriadison.astral.core.source.YtMusicRepository { *; }
-keep class com.fahriadison.astral.core.source.YtHomeFeedState { *; }
-keep class com.fahriadison.astral.core.source.OnlineSourceRepository { *; }
-keep class com.fahriadison.astral.core.source.OnlineSourceRepository$** { *; }

# AndroidX Media3, Bluetooth reflection & playback service
-dontwarn androidx.media3.**
-dontwarn android.bluetooth.BluetoothA2dp
-dontwarn android.bluetooth.BluetoothCodecStatus
-dontwarn android.bluetooth.BluetoothCodecConfig
-keep class com.fahriadison.astral.core.audio.AstralPlaybackService { *; }
-keep class com.fahriadison.astral.core.audio.BluetoothAudioMonitor { *; }
-keep class com.fahriadison.astral.core.audio.ActiveAudioRouteSnapshot { *; }
-keep class com.fahriadison.astral.core.updater.** { *; }

# Native AAudio JNI bridge
-keepclasseswithmembernames class com.fahriadison.astral.core.audio.NativeAAudioBridge {
    native <methods>;
}

# JTransforms / JLargeArrays (avoid R8 warnings for desktop Unsafe refs under Android)
-dontwarn sun.misc.Unsafe
-dontwarn java.lang.management.**
-dontwarn pl.edu.icm.jlargearrays.**
-dontwarn org.jtransforms.**
-keep class org.jtransforms.fft.FloatFFT_1D { *; }
-keep class pl.edu.icm.jlargearrays.ConcurrencyUtils { *; }

# Jetpack Glance ActionCallback subclasses instantiated via reflection
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
-keep class com.fahriadison.astral.widget.AstralMediaWidgetReceiver { *; }
