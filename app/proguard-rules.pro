# Astral release ProGuard / R8 rules

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# kotlinx.serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn kotlinx.serialization.**

# AndroidX Media3
-dontwarn androidx.media3.**

# Native AAudio JNI bridge
-keepclasseswithmembernames class com.fahriadison.astral.core.audio.NativeAAudioBridge {
    native <methods>;
}
