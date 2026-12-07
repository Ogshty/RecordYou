# RecordYou R8 / ProGuard rules

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlinx Serialization models & generated serializers
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.expressive.voicerecorder.model.** { *; }
-keepclassmembers class com.expressive.voicerecorder.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.expressive.voicerecorder.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Android Quick Settings TileService
-keep class com.expressive.voicerecorder.audio.RecordQuickTileService { *; }

# Llamatik (whisper.cpp + llama.cpp JNI bindings)
-keep class com.llamatik.core.platform.** { *; }
-keep interface com.llamatik.core.platform.GenStream { *; }
-dontwarn com.llamatik.**

# OkHttp / Okio optional runtime annotations
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
