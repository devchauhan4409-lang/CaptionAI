# Keep JNI native bridge entry points
-keepclasseswithmembernames class com.captionai.app.engine.whisper.WhisperBridge {
    native <methods>;
}
-keep class com.captionai.app.engine.whisper.WhisperBridge$* { *; }
-keep class com.captionai.app.engine.whisper.NativeSegment { *; }
-keep class com.captionai.app.engine.whisper.NativeToken { *; }
-keep class com.captionai.app.engine.whisper.NativeTranscriptionResult { *; }
-keep class com.captionai.app.engine.whisper.ProgressListener { *; }

# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.captionai.app.domain.model.**$$serializer { *; }
