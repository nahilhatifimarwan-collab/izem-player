# IZEM Hi-Fi Music Player — R8 / ProGuard keep rules

# Room database entities, DAOs and generated implementations
-keep class com.example.miplayerv13.database.** { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Serialized/backup models and online metadata DTOs
-keep class com.example.miplayerv13.data.IzemUserProfile { *; }
-keep class com.example.miplayerv13.data.ParsedBackupSummary { *; }
-keep class com.example.miplayerv13.data.OmittedTrackEntry { *; }
-keep class com.example.miplayerv13.data.LinerNotesResult { *; }
-keep class com.example.miplayerv13.data.OnlineMetadataCandidate { *; }

# Services, BroadcastReceivers and AppWidgetProviders
-keep class com.example.miplayerv13.service.** { *; }
-keep class com.example.miplayerv13.widgets.** { *; }

# Accessibility host reflection guard (used by JVM test and Android accessibility framework)
-keep class com.example.miplayerv13.AccessibilitySafeComposeHost {
    public android.view.View findViewByAccessibilityIdTraversal(int);
}

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# Coil image loader
-keep class coil.** { *; }
-dontwarn coil.**

# Suppress harmless optional annotation/logging warnings
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**

# BitChord vendored FFmpeg audio decoder (ALAC / AC-3 / E-AC-3 Atmos / AC-4 / DTS / TrueHD)
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    private java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}

# ONNX Runtime JNI (Beat This! neural AutoMix)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
