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

# NewPipeExtractor / Rhino JS engine / nanojson / jsoup / protobuf-lite
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class org.schabi.newpipe.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.jsoup.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn java.lang.management.**
-dontwarn com.sun.nio.file.SensitivityWatchEventModifier
