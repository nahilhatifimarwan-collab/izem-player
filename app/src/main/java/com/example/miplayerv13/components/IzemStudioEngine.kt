package com.example.miplayerv13.components

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.miplayerv13.toLyricLine
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.example.miplayerv13.audio.ReplayGainMode
import com.example.miplayerv13.audio.SleepTimerMode
import com.example.miplayerv13.audio.SleepTimerUiState
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.data.IzemLyricsEngine
import com.example.miplayerv13.data.OnlineMetadataEnricher
import com.example.miplayerv13.data.OnlineTrackMetadataCandidate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import coil.compose.AsyncImage
import com.example.miplayerv13.ui.liquidglass.*
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.utils.IzemLanguageMode
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.R
import com.example.miplayerv13.viewmodel.TrackSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// =========================================================================
// 1. TOKENS DE DISEÑO Y MOTOR ÓPTICO TRUE LIQUID GLASS (GPU drawWithCache)
// =========================================================================

object IzemTokens {
    val SurfaceBase = Color(0xFF080A0F)
    val SurfaceElevated = Color(0xFF121620)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)
    val RadiusSm = 12.dp
    val RadiusMd = 18.dp
    val RadiusLg = 24.dp
    val RadiusXl = 32.dp
}

fun Modifier.trueLiquidGlass(
    cornerRadius: Dp = IzemTokens.RadiusLg,
    topAlpha: Float = 0.20f,
    bottomAlpha: Float = 0.06f,
    borderAlpha: Float = 0.36f,
    tintColor: Color = Color.White,
    glassDensity: Float = 1.0f,
    isLightTheme: Boolean = false
): Modifier = this.realLiquidGlass(
    cornerRadius = cornerRadius,
    topAlpha = topAlpha,
    bottomAlpha = bottomAlpha,
    borderAlpha = borderAlpha,
    tintColor = tintColor,
    glassDensity = glassDensity,
    isLightTheme = isLightTheme
)

@Composable
fun IzemLogoBadge(
    size: Dp = 32.dp,
    accentColor: Color
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(accentColor.copy(alpha = 0.20f))
            .border(1.dp, accentColor.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = "file:///android_asset/izem_logo.jpg.jpg",
            contentDescription = "Izem Logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}

// =========================================================================
// 2. MODELOS DE MOOD, MIXES Y AJUSTES PERSISTENTES
// =========================================================================

enum class IzemMood(
    val id: String,
    val label: String,
    val subtitle: String,
    val accentColor: Color
) {
    ALL("all", "Todo Izem", "Catálogo completo A–Z", Color(0xFF38BDF8)),
    ENERGETIC("energetic", "Energía", "Ritmo alto y pop", Color(0xFFFB7185)),
    NIGHT_CHILL("chill", "Nocturno", "Acústico y ambiental", Color(0xFFA78BFA)),
    FOCUS("focus", "Enfoque", "Sesión de estudio", Color(0xFF34D399)),
    HIRES("hires", "Lossless", "Formatos sin compresión", Color(0xFFFBBF24))
}

data class DailyMixCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val gradientColors: List<Color>,
    val tracks: List<TrackEntity>
)

enum class IzemAppearanceMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT_IVORY("Marfil y Roble"),
    DARK_OBSIDIAN("Estudio Oscuro")
}

enum class IzemAlbumLayoutMode(val label: String) {
    SHELF("Estantería"),
    MAGAZINE("Revista"),
    LIST("Lista")
}

enum class IzemThemeMode(val title: String, val baseColor: Color) {
    NUVIO_DYNAMIC("Nuvio Camaleón (Carátula)", Color(0xFFD9872E)),
    ATLAS_BLUE("Azul Atlas", Color(0xFF38BDF8)),
    CRIMSON_ROSE("Carmesí", Color(0xFFE11D48)),
    EMERALD_STUDIO("Esmeralda", Color(0xFF10B981)),
    AMBER_GOLD("Roble y Ámbar", Color(0xFFD9872E)),
    VIOLET_AURA("Pizarra Estudio", Color(0xFF475569)),
    CUSTOM_HEX("Color libre", Color(0xFF38BDF8))
}

/**
 * Pure Kotlin HEX color parser (no android.graphics.Color dependency so it passes JVM tests).
 * Accepts "#RRGGBB", "RRGGBB", or "#AARRGGBB" and returns opaque 0xFFRRGGBBL or null if invalid.
 */
fun parseHexColorArgb(raw: String): Long? {
    val clean = raw.trim().removePrefix("#").uppercase()
    val rgbHex = when (clean.length) {
        6 -> clean
        8 -> clean.substring(2)
        3 -> buildString(6) {
            for (c in clean) {
                append(c)
                append(c)
            }
        }
        else -> return null
    }
    if (!rgbHex.all { it in '0'..'9' || it in 'A'..'F' }) return null
    val rgb = rgbHex.toLongOrNull(16) ?: return null
    return 0xFF000000L or rgb
}

fun normalizeHexColor(raw: String, fallback: String = "#38BDF8"): String {
    val parsed = parseHexColorArgb(raw) ?: parseHexColorArgb(fallback) ?: 0xFF38BDF8L
    return formatHexColor(parsed)
}

fun formatHexColor(argb: Long): String {
    val rgb = argb and 0x00FFFFFFL
    return "#" + rgb.toString(16).uppercase().padStart(6, '0')
}

/**
 * Pure Kotlin HSV (h: 0..360, s: 0..1, v: 0..1) -> opaque ARGB Long.
 */
fun hsvToRgbArgb(hueDeg: Float, sat: Float, value: Float): Long {
    val h = ((hueDeg % 360f) + 360f) % 360f
    val s = sat.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
}

/**
 * Pure Kotlin opaque ARGB Long -> Triple(hueDeg 0..360, sat 0..1, value 0..1).
 */
fun argbToHsv(argb: Long): Triple<Float, Float, Float> {
    val r = ((argb shr 16) and 0xFFL) / 255f
    val g = ((argb shr 8) and 0xFFL) / 255f
    val b = (argb and 0xFFL) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val h = when {
        delta < 1e-5f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val s = if (max < 1e-5f) 0f else (delta / max).coerceIn(0f, 1f)
    val v = max.coerceIn(0f, 1f)
    return Triple(h, s, v)
}

/**
 * Derives (accent, secondaryTint, deepAtmosphere) from a free ARGB color for IzemTheme.
 */
fun deriveCustomPaletteColors(argb: Long): Triple<Color, Color, Color> {
    val (h, s, v) = argbToHsv(argb)
    val accent = Color(argb)
    val secondary = Color(hsvToRgbArgb(h, (s * 0.72f).coerceIn(0f, 1f), (v * 0.80f).coerceIn(0.18f, 1f)))
    val deep = Color(hsvToRgbArgb(h, (s * 0.55f).coerceIn(0f, 1f), (v * 0.22f).coerceIn(0.05f, 0.24f)))
    return Triple(accent, secondary, deep)
}

@Stable
class IzemSettingsState(context: Context) {
    private val prefs = context.getSharedPreferences("izem_studio_prefs", Context.MODE_PRIVATE)

    var appearanceMode by mutableStateOf(
        IzemAppearanceMode.entries.find {
            it.name == prefs.getString("appearance_mode", IzemAppearanceMode.SYSTEM.name)
        } ?: IzemAppearanceMode.SYSTEM
    )
        private set
    var albumLayoutMode by mutableStateOf(
        IzemAlbumLayoutMode.entries.find {
            it.name == prefs.getString("album_layout_mode", IzemAlbumLayoutMode.SHELF.name)
        } ?: IzemAlbumLayoutMode.SHELF
    )
        private set
    var isAdvancedMode by mutableStateOf(prefs.getBoolean("adv_mode", true))
        private set
    var highRefreshRate120Hz by mutableStateOf(prefs.getBoolean("fps_120", true))
        private set
    var themeMode by mutableStateOf(
        IzemThemeMode.entries.find { it.name == prefs.getString("theme_mode", IzemThemeMode.NUVIO_DYNAMIC.name) }
            ?: IzemThemeMode.NUVIO_DYNAMIC
    )
        private set
    var languageMode by mutableStateOf(
        IzemLanguageMode.entries.find { it.name == prefs.getString("izem_language_mode", IzemLanguageMode.EN.name) }
            ?: IzemLanguageMode.EN
    )
        private set
    var customAccentHex by mutableStateOf(
        normalizeHexColor(prefs.getString("izem_custom_accent_hex", "#38BDF8") ?: "#38BDF8")
    )
        private set
    var glassOpacityMultiplier by mutableFloatStateOf(prefs.getFloat("glass_opacity", 1.0f))
        private set
    var blurIntensityMultiplier by mutableFloatStateOf(prefs.getFloat("blur_intensity", 1.0f))
        private set
    var appleSpringPhysics by mutableStateOf(prefs.getBoolean("apple_physics", true))
        private set
    var crossfadeSeconds by mutableIntStateOf(prefs.getInt("crossfade_sec", 0))
        private set
    var gaplessEnabled by mutableStateOf(prefs.getBoolean("gapless_enabled", true))
        private set
    var replayGainNormalized by mutableStateOf(prefs.getBoolean("replay_gain", true))
        private set
    var replayGainMode by mutableStateOf(
        ReplayGainMode.entries.find {
            it.name == prefs.getString(
                "replay_gain_mode",
                if (prefs.getBoolean("replay_gain", true)) ReplayGainMode.AUTO.name else ReplayGainMode.OFF.name
            )
        } ?: if (prefs.getBoolean("replay_gain", true)) ReplayGainMode.AUTO else ReplayGainMode.OFF
    )
        private set
    var vinylAnalogWarmth by mutableStateOf(prefs.getBoolean("vinyl_warmth", false))
        private set
    var skipShortAudioFiles by mutableStateOf(prefs.getBoolean("skip_short", true))
        private set
    var musixmatchSyncEnabled by mutableStateOf(prefs.getBoolean("musixmatch_sync", true))
        private set
    var performanceProfile by mutableStateOf(
        IzemPerformanceProfile.entries.find {
            it.name == prefs.getString("perf_profile", IzemPerformanceProfile.AUTO.name)
        } ?: IzemPerformanceProfile.AUTO
    )
        private set
    var reduceMotion by mutableStateOf(prefs.getBoolean("reduce_motion", false))
        private set
    var fftVisualizerEnabled by mutableStateOf(prefs.getBoolean("fft_visualizer", false))
        private set
    var wrappedEnabled by mutableStateOf(prefs.getBoolean("wrapped_enabled", true))
        private set
    var nuvioTintIntensity by mutableFloatStateOf(prefs.getFloat("nuvio_tint_intensity", 1.25f).coerceIn(0f, 1.6f))
        private set
    var warmLampMode by mutableStateOf(prefs.getBoolean("warm_lamp_mode", false))
        private set
    var lockScreenOverlayEnabled by mutableStateOf(prefs.getBoolean("lock_screen_overlay_enabled", false))
        private set
    var warmLampIntensity by mutableFloatStateOf(prefs.getFloat("warm_lamp_intensity", 0.85f).coerceIn(0.25f, 1.0f))
        private set
    var rainAmbienceEnabled by mutableStateOf(prefs.getBoolean("cozy_rain_enabled", false))
        private set
    var rainAmbienceVolume by mutableFloatStateOf(prefs.getFloat("cozy_rain_volume", 0.35f).coerceIn(0f, 1f))
        private set
    var vinylCrackleEnabled by mutableStateOf(prefs.getBoolean("cozy_crackle_enabled", false))
        private set
    var vinylCrackleVolume by mutableFloatStateOf(prefs.getFloat("cozy_crackle_volume", 0.25f).coerceIn(0f, 1f))
        private set
    var animatedCoverStyle by mutableStateOf(
        AnimatedCoverStyle.entries.find {
            it.name == prefs.getString("animated_cover_style", AnimatedCoverStyle.HOLOGRAPHIC_FOIL.name)
        } ?: AnimatedCoverStyle.HOLOGRAPHIC_FOIL
    )
        private set
    var groqApiKey by mutableStateOf(prefs.getString("groq_api_key", "") ?: "")
        private set

    fun updateAppearanceMode(mode: IzemAppearanceMode) {
        appearanceMode = mode
        prefs.edit().putString("appearance_mode", mode.name).apply()
    }

    fun updateAlbumLayoutMode(mode: IzemAlbumLayoutMode) {
        albumLayoutMode = mode
        prefs.edit().putString("album_layout_mode", mode.name).apply()
    }

    fun updateAdvancedMode(v: Boolean) {
        isAdvancedMode = v
        prefs.edit().putBoolean("adv_mode", v).apply()
    }

    fun update120Hz(v: Boolean) {
        highRefreshRate120Hz = v
        prefs.edit().putBoolean("fps_120", v).apply()
    }

    fun updateThemeMode(mode: IzemThemeMode) {
        themeMode = mode
        prefs.edit().putString("theme_mode", mode.name).apply()
    }

    fun updateLanguageMode(mode: IzemLanguageMode) {
        languageMode = mode
        prefs.edit().putString("izem_language_mode", mode.name).apply()
    }

    fun updateCustomAccentHex(hex: String) {
        val normalized = normalizeHexColor(hex, customAccentHex)
        customAccentHex = normalized
        prefs.edit().putString("izem_custom_accent_hex", normalized).apply()
    }

    fun updateGlassOpacity(v: Float) {
        glassOpacityMultiplier = v
        prefs.edit().putFloat("glass_opacity", v).apply()
    }

    fun updateBlurIntensity(v: Float) {
        blurIntensityMultiplier = v
        prefs.edit().putFloat("blur_intensity", v).apply()
    }

    fun updateApplePhysics(v: Boolean) {
        appleSpringPhysics = v
        prefs.edit().putBoolean("apple_physics", v).apply()
    }

    fun updateCrossfade(sec: Int) {
        crossfadeSeconds = sec
        prefs.edit().putInt("crossfade_sec", sec).apply()
    }

    fun updateGapless(v: Boolean) {
        gaplessEnabled = v
        prefs.edit().putBoolean("gapless_enabled", v).apply()
    }

    fun updateReplayGain(v: Boolean) {
        replayGainNormalized = v
        val nextMode = if (v) {
            if (replayGainMode != ReplayGainMode.OFF) replayGainMode else ReplayGainMode.AUTO
        } else {
            ReplayGainMode.OFF
        }
        replayGainMode = nextMode
        prefs.edit()
            .putBoolean("replay_gain", v)
            .putString("replay_gain_mode", nextMode.name)
            .apply()
    }

    fun updateReplayGainMode(mode: ReplayGainMode) {
        replayGainMode = mode
        replayGainNormalized = mode != ReplayGainMode.OFF
        prefs.edit()
            .putBoolean("replay_gain", replayGainNormalized)
            .putString("replay_gain_mode", mode.name)
            .apply()
    }

    fun updateVinylWarmth(v: Boolean) {
        vinylAnalogWarmth = v
        prefs.edit().putBoolean("vinyl_warmth", v).apply()
    }

    fun updateSkipShort(v: Boolean) {
        skipShortAudioFiles = v
        prefs.edit().putBoolean("skip_short", v).apply()
    }

    fun updateMusixmatch(v: Boolean) {
        musixmatchSyncEnabled = v
        prefs.edit().putBoolean("musixmatch_sync", v).apply()
    }

    fun updatePerformanceProfile(profile: IzemPerformanceProfile) {
        performanceProfile = profile
        prefs.edit().putString("perf_profile", profile.name).apply()
    }

    fun updateReduceMotion(v: Boolean) {
        reduceMotion = v
        prefs.edit().putBoolean("reduce_motion", v).apply()
    }

    fun updateFftVisualizerEnabled(v: Boolean) {
        fftVisualizerEnabled = v
        prefs.edit().putBoolean("fft_visualizer", v).apply()
    }

    fun updateWrappedEnabled(v: Boolean) {
        wrappedEnabled = v
        prefs.edit().putBoolean("wrapped_enabled", v).apply()
    }

    fun updateNuvioTintIntensity(v: Float) {
        val clamped = v.coerceIn(0f, 1.6f)
        nuvioTintIntensity = clamped
        prefs.edit().putFloat("nuvio_tint_intensity", clamped).apply()
    }

    fun updateWarmLampMode(v: Boolean) {
        warmLampMode = v
        prefs.edit().putBoolean("warm_lamp_mode", v).apply()
    }

    fun updateLockScreenOverlayEnabled(v: Boolean) {
        lockScreenOverlayEnabled = v
        prefs.edit().putBoolean("lock_screen_overlay_enabled", v).apply()
    }

    fun updateWarmLampIntensity(v: Float) {
        val clamped = v.coerceIn(0.25f, 1.0f)
        warmLampIntensity = clamped
        prefs.edit().putFloat("warm_lamp_intensity", clamped).apply()
    }

    fun updateRainAmbience(enabled: Boolean, volume: Float = rainAmbienceVolume) {
        val clamped = volume.coerceIn(0f, 1f)
        rainAmbienceEnabled = enabled
        rainAmbienceVolume = clamped
        prefs.edit()
            .putBoolean("cozy_rain_enabled", enabled)
            .putFloat("cozy_rain_volume", clamped)
            .apply()
    }

    fun updateVinylCrackle(enabled: Boolean, volume: Float = vinylCrackleVolume) {
        val clamped = volume.coerceIn(0f, 1f)
        vinylCrackleEnabled = enabled
        vinylCrackleVolume = clamped
        prefs.edit()
            .putBoolean("cozy_crackle_enabled", enabled)
            .putFloat("cozy_crackle_volume", clamped)
            .apply()
    }

    fun updateGroqApiKey(key: String) {
        val clean = key.trim()
        groqApiKey = clean
        prefs.edit().putString("groq_api_key", clean).apply()
    }

    fun updateAnimatedCoverStyle(style: AnimatedCoverStyle) {
        animatedCoverStyle = style
        prefs.edit().putString("animated_cover_style", style.name).apply()
    }

    fun reloadFromPrefs() {
        appearanceMode = IzemAppearanceMode.entries.find {
            it.name == prefs.getString("appearance_mode", IzemAppearanceMode.SYSTEM.name)
        } ?: IzemAppearanceMode.SYSTEM
        albumLayoutMode = IzemAlbumLayoutMode.entries.find {
            it.name == prefs.getString("album_layout_mode", IzemAlbumLayoutMode.SHELF.name)
        } ?: IzemAlbumLayoutMode.SHELF
        isAdvancedMode = prefs.getBoolean("adv_mode", true)
        highRefreshRate120Hz = prefs.getBoolean("fps_120", true)
        themeMode = IzemThemeMode.entries.find {
            it.name == prefs.getString("theme_mode", IzemThemeMode.NUVIO_DYNAMIC.name)
        } ?: IzemThemeMode.NUVIO_DYNAMIC
        languageMode = IzemLanguageMode.entries.find {
            it.name == prefs.getString("izem_language_mode", IzemLanguageMode.EN.name)
        } ?: IzemLanguageMode.EN
        customAccentHex = normalizeHexColor(
            prefs.getString("izem_custom_accent_hex", "#38BDF8") ?: "#38BDF8"
        )
        glassOpacityMultiplier = prefs.getFloat("glass_opacity", 1.0f)
        blurIntensityMultiplier = prefs.getFloat("blur_intensity", 1.0f)
        appleSpringPhysics = prefs.getBoolean("apple_physics", true)
        crossfadeSeconds = prefs.getInt("crossfade_sec", 0)
        gaplessEnabled = prefs.getBoolean("gapless_enabled", true)
        replayGainNormalized = prefs.getBoolean("replay_gain", true)
        replayGainMode = ReplayGainMode.entries.find {
            it.name == prefs.getString(
                "replay_gain_mode",
                if (replayGainNormalized) ReplayGainMode.AUTO.name else ReplayGainMode.OFF.name
            )
        } ?: if (replayGainNormalized) ReplayGainMode.AUTO else ReplayGainMode.OFF
        vinylAnalogWarmth = prefs.getBoolean("vinyl_warmth", false)
        skipShortAudioFiles = prefs.getBoolean("skip_short", true)
        musixmatchSyncEnabled = prefs.getBoolean("musixmatch_sync", true)
        performanceProfile = IzemPerformanceProfile.entries.find {
            it.name == prefs.getString("perf_profile", IzemPerformanceProfile.AUTO.name)
        } ?: IzemPerformanceProfile.AUTO
        reduceMotion = prefs.getBoolean("reduce_motion", false)
        fftVisualizerEnabled = prefs.getBoolean("fft_visualizer", false)
        wrappedEnabled = prefs.getBoolean("wrapped_enabled", true)
        nuvioTintIntensity = prefs.getFloat("nuvio_tint_intensity", 1.25f).coerceIn(0f, 1.6f)
        warmLampMode = prefs.getBoolean("warm_lamp_mode", false)
        lockScreenOverlayEnabled = prefs.getBoolean("lock_screen_overlay_enabled", false)
        warmLampIntensity = prefs.getFloat("warm_lamp_intensity", 0.85f).coerceIn(0.25f, 1.0f)
        rainAmbienceEnabled = prefs.getBoolean("cozy_rain_enabled", false)
        rainAmbienceVolume = prefs.getFloat("cozy_rain_volume", 0.35f).coerceIn(0f, 1f)
        vinylCrackleEnabled = prefs.getBoolean("cozy_crackle_enabled", false)
        vinylCrackleVolume = prefs.getFloat("cozy_crackle_volume", 0.25f).coerceIn(0f, 1f)
        animatedCoverStyle = AnimatedCoverStyle.entries.find {
            it.name == prefs.getString("animated_cover_style", AnimatedCoverStyle.HOLOGRAPHIC_FOIL.name)
        } ?: AnimatedCoverStyle.HOLOGRAPHIC_FOIL
        groqApiKey = prefs.getString("groq_api_key", "") ?: ""
    }
}

@Composable
fun ApplyHardwareRefreshRateSideEffect(enable120Hz: Boolean) {
    // Respeta la frecuencia de refresco nativa y la política energética del sistema (§14).
}

data class NuvioAtmosphericPalette(
    val vibrantAccent: Color,
    val secondaryTint: Color,
    val deepAtmosphere: Color
)

@Immutable
data class SketchRailPalette(
    val containerTint: Color,
    val containerBottomTint: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val chipSurface: Color,
    val borderTint: Color
)

fun wcagRelativeLuminance(color: Color): Float {
    fun linearize(channel: Float): Float =
        if (channel <= 0.03928f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * linearize(color.red) +
        0.7152f * linearize(color.green) +
        0.0722f * linearize(color.blue)
}

fun wcagContrastRatio(foreground: Color, background: Color): Float {
    val l1 = wcagRelativeLuminance(foreground)
    val l2 = wcagRelativeLuminance(background)
    val bright = max(l1, l2)
    val dark = min(l1, l2)
    return (bright + 0.05f) / (dark + 0.05f)
}

@Composable
fun rememberSystemReduceMotion(): Boolean {
    val context = LocalContext.current
    val glassConfig = LocalIzemGlassConfig.current
    val systemDisabled = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) <= 0.05f
        } catch (_: Throwable) {
            false
        }
    }
    return glassConfig.reduceMotion || systemDisabled
}

/**
 * Calcula una paleta para la franja lateral del boceto derivada del color dominante de la portada,
 * garantizando contraste >= 4.5:1 (WCAG AA) tanto en modo claro cálido como en oscuro.
 */
fun computeWcagRailPalette(accent: Color, isDark: Boolean): SketchRailPalette {
    val primaryInk = if (isDark) Color(0xFFF6F5F1) else Color(0xFF191612)
    val secondaryTarget = if (isDark) Color(0xFFD0C9BE) else Color(0xFF433A2E)
    val anchorBg = if (isDark) Color(0xFF101218) else Color(0xFFF3EADA)

    var blendFactor = if (isDark) 0.42f else 0.34f
    var container = lerp(anchorBg, accent, blendFactor)
    var guard = 0
    while ((wcagContrastRatio(primaryInk, container) < 4.8f || wcagContrastRatio(secondaryTarget, container) < 4.5f) && guard < 12) {
        blendFactor *= 0.78f
        container = lerp(anchorBg, accent, blendFactor)
        guard++
    }
    if (wcagContrastRatio(primaryInk, container) < 4.5f) {
        container = anchorBg
    }

    val bottomTint = if (isDark) {
        lerp(container, Color(0xFF0A0B10), 0.55f)
    } else {
        lerp(container, Color(0xFFE7D8C2), 0.55f)
    }
    val chipSurface = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val borderTint = if (isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.12f)
    }

    return SketchRailPalette(
        containerTint = container,
        containerBottomTint = bottomTint,
        primaryInk = primaryInk,
        secondaryInk = secondaryTarget,
        chipSurface = chipSurface,
        borderTint = borderTint
    )
}

fun extractNuvioPaletteFromArt(context: Context, artPath: String?): NuvioAtmosphericPalette {
    val defaultAccent = Color(0xFFD9872E)
    val defaultSecondary = Color(0xFF9C794D)
    val defaultDeep = Color(0xFF0E1015)

    if (artPath.isNullOrBlank()) {
        return NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)
    }
    return try {
        val uri = Uri.parse(artPath)
        val inputStream = when (uri.scheme) {
            "file" -> File(uri.path ?: return NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)).inputStream()
            "content" -> context.contentResolver.openInputStream(uri)
            else -> File(java.net.URI(artPath)).inputStream()
        } ?: return NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)

        val options = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bitmap = inputStream.use { BitmapFactory.decodeStream(it, null, options) } 
            ?: return NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)

        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L

        var warmRSum = 0L
        var warmGSum = 0L
        var warmBSum = 0L
        var warmCount = 0L

        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)

        for (x in 0 until w step stepX) {
            for (y in 0 until h step stepY) {
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val saturation = if (maxC == 0) 0 else ((maxC - minC) * 100) / maxC

                if (maxC in 40..245 && saturation >= 18) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++

                    if (r > b) {
                        warmRSum += r
                        warmGSum += g
                        warmBSum += b
                        warmCount++
                    }
                }
            }
        }

        if (count == 0L) return NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)
        val avgR = (rSum / count).toInt().coerceIn(60, 240)
        val avgG = (gSum / count).toInt().coerceIn(60, 240)
        val avgB = (bSum / count).toInt().coerceIn(60, 240)
        val accent = Color(avgR, avgG, avgB)

        val secR = if (warmCount > 0) (warmRSum / warmCount).toInt().coerceIn(70, 245) else (avgR * 1.15f).toInt().coerceIn(0, 255)
        val secG = if (warmCount > 0) (warmGSum / warmCount).toInt().coerceIn(70, 245) else (avgG * 1.10f).toInt().coerceIn(0, 255)
        val secB = if (warmCount > 0) (warmBSum / warmCount).toInt().coerceIn(70, 245) else (avgB * 0.85f).toInt().coerceIn(0, 255)
        val secondary = Color(secR, secG, secB)

        // Matiz profundo para teñir toda la app (Dark atmospheric base con el tono de la portada)
        val deepR = (avgR * 0.14f).toInt().coerceIn(8, 26)
        val deepG = (avgG * 0.14f).toInt().coerceIn(8, 26)
        val deepB = (avgB * 0.14f).toInt().coerceIn(8, 26)
        val deep = Color(deepR, deepG, deepB)

        NuvioAtmosphericPalette(accent, secondary, deep)
    } catch (_: Exception) {
        NuvioAtmosphericPalette(defaultAccent, defaultSecondary, defaultDeep)
    }
}

fun extractNuvioColorFromArt(context: Context, artPath: String?): Color? {
    return extractNuvioPaletteFromArt(context, artPath).vibrantAccent
}

@Composable
fun Modifier.appleSpringInteractive(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val currentOnClick by rememberUpdatedState(onClick)
    val interactionSource = remember { MutableInteractionSource() }
    if (!enabled) {
        return this.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = { currentOnClick() }
        )
    }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "PressScale"
    )

    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = { currentOnClick() }
        )
}

// =========================================================================
// 3. COMPONENTES DEL HOME IZEM, BARRA DE ORDENACIÓN A-Z Y FILAS LIQUID GLASS
// =========================================================================

@Composable
fun SortHeaderBar(
    title: String,
    trackCount: Int,
    currentSortOrder: TrackSortOrder,
    activeAccent: Color,
    sfProFont: FontFamily,
    onSortChange: (TrackSortOrder) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = IzemTokens.TextPrimary,
                fontFamily = sfProFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Text(
                text = "$trackCount pistas • ${currentSortOrder.label}",
                color = IzemTokens.TextSecondary,
                fontSize = 12.sp
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(TrackSortOrder.entries.toList()) { order ->
                val selected = currentSortOrder == order
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) activeAccent.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.04f)
                        )
                        .border(
                            width = 0.8.dp,
                            color = if (selected) activeAccent.copy(alpha = 0.65f)
                            else Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSortChange(order) }
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SortByAlpha,
                            contentDescription = null,
                            tint = if (selected) activeAccent else IzemTokens.TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = order.label,
                            color = if (selected) activeAccent else IzemTokens.TextPrimary,
                            fontFamily = sfProFont,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HomeAuraBanner(
    sfProFont: FontFamily,
    trackCount: Int,
    activeAccent: Color,
    glassDensity: Float = 1.0f,
    smartShuffleEnabled: Boolean,
    applePhysicsEnabled: Boolean,
    onToggleSmartShuffle: () -> Unit,
    onPlaySmartSession: () -> Unit
) {
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when (currentHour) {
        in 6..12 -> "Buenos días"
        in 13..20 -> "Buenas tardes"
        else -> "Buenas noches"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .trueLiquidGlass(
                cornerRadius = IzemTokens.RadiusLg,
                topAlpha = 0.24f,
                bottomAlpha = 0.07f,
                borderAlpha = 0.42f,
                tintColor = activeAccent,
                glassDensity = glassDensity
            )
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IzemLogoBadge(size = 42.dp, accentColor = activeAccent)
                Column {
                    Text(
                        text = greeting,
                        color = IzemTokens.TextPrimary,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$trackCount pistas • Audio de alta fidelidad",
                        color = IzemTokens.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (smartShuffleEnabled) activeAccent.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.07f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (smartShuffleEnabled) activeAccent.copy(alpha = 0.6f)
                            else Color.White.copy(alpha = 0.12f),
                            shape = CircleShape
                        )
                        .clickable { onToggleSmartShuffle() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Aleatorio",
                        tint = if (smartShuffleEnabled) activeAccent else IzemTokens.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(activeAccent)
                        .appleSpringInteractive(enabled = applePhysicsEnabled) { onPlaySmartSession() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color(0xFF090B10),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Play",
                        color = Color(0xFF090B10),
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
fun DailyMixGlassCard(
    mix: DailyMixCard,
    sfProFont: FontFamily,
    applePhysicsEnabled: Boolean,
    onClick: () -> Unit
) {
    val previewCover = mix.tracks.firstOrNull { it.albumArtPath != null }?.albumArtPath

    Box(
        modifier = Modifier
            .width(196.dp)
            .height(128.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    colors = mix.gradientColors,
                    start = Offset(0f, 0f),
                    end = Offset(400f, 300f)
                )
            )
            .border(
                width = 0.8.dp,
                color = Color.White.copy(alpha = 0.22f),
                shape = RoundedCornerShape(20.dp)
            )
            .appleSpringInteractive(enabled = applePhysicsEnabled) { onClick() }
            .padding(14.dp)
    ) {
        if (previewCover != null) {
            AsyncImage(
                model = previewCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(12.dp))
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }

            Column {
                Text(
                    text = mix.title,
                    color = Color.White,
                    fontFamily = sfProFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = mix.subtitle,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TrackGlassRow(
    track: TrackEntity,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    itemAlpha: Float,
    activeAccent: Color,
    glassMultiplier: Float,
    applePhysicsEnabled: Boolean,
    sfProFont: FontFamily,
    onPlay: () -> Unit,
    onAddToQueue: () -> Unit,
    onMoreOptions: (() -> Unit)? = null,
    trackNumberDisplay: String? = null,
    hideArtwork: Boolean = false
) {
    val rowHighlight = rememberInteractiveHighlight()
    val rowModifier = if (isCurrentTrack) {
        Modifier
            .fillMaxWidth()
            .realLiquidGlass(
                cornerRadius = 16.dp,
                topAlpha = 0.28f,
                bottomAlpha = 0.08f,
                borderAlpha = 0.50f,
                tintColor = activeAccent,
                glassDensity = glassMultiplier,
                interactiveHighlight = rowHighlight,
                enableElasticPhysics = applePhysicsEnabled,
                maxDragDp = 3f
            )
    } else {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.03f))
    }

    val yearBadge = if (track.year.isNotBlank() && track.year != "----" && track.year != "Sin año") {
        " • ${track.year}"
    } else {
        ""
    }

    Row(
        modifier = rowModifier
            .alpha(itemAlpha)
            .appleSpringInteractive(enabled = applePhysicsEnabled) { onPlay() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackNumberDisplay != null || hideArtwork) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isCurrentTrack) activeAccent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f)),
                contentAlignment = Alignment.Center
            ) {
                if (isCurrentTrack && isPlaying) {
                    IzemMiniWaveVisualizer(
                        isPlaying = true,
                        accentColor = activeAccent,
                        modifier = Modifier.padding(2.dp)
                    )
                } else {
                    Text(
                        text = trackNumberDisplay ?: (if (track.trackNumber > 0) "${track.trackNumber}" else "•"),
                        color = if (isCurrentTrack) activeAccent else IzemTokens.TextSecondary,
                        fontFamily = sfProFont,
                        fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp
                    )
                }
            }
        } else if (track.albumArtPath != null) {
            AsyncImage(
                model = track.albumArtPath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = IzemTokens.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isCurrentTrack) activeAccent else IzemTokens.TextPrimary,
                fontFamily = sfProFont,
                fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Medium,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${track.artist} • ${track.album}$yearBadge",
                color = IzemTokens.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isCurrentTrack) {
            AnimatedEqualizerBars(
                isPlaying = isPlaying,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        IconButton(
            onClick = onAddToQueue,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = "Añadir a la cola",
                tint = IzemTokens.TextSecondary,
                modifier = Modifier.size(19.dp)
            )
        }

        if (onMoreOptions != null) {
            IconButton(
                onClick = onMoreOptions,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Opciones",
                    tint = IzemTokens.TextSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
fun TrackContextMenuDialog(
    track: TrackEntity,
    playlistNames: List<String>,
    isInQueue: Boolean,
    isFavorite: Boolean,
    currentPlaylistName: String? = null,
    activeAccent: Color,
    sfProFont: FontFamily,
    onDismiss: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onToggleQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onRemoveFromCurrentPlaylist: (() -> Unit)? = null,
    onCreateNewPlaylist: () -> Unit,
    onEditMetadata: (() -> Unit)? = null
) {
    val colors = IzemTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = ContinuousSquircle(24.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (track.albumArtPath != null) {
                    AsyncImage(
                        model = track.albumArtPath,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(ContinuousSquircle(10.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(ContinuousSquircle(10.dp))
                            .background(colors.surfaceSubtle),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist} • ${track.album}",
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (onPlayNext != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.oakLight.copy(alpha = 0.22f))
                            .clickable {
                                onPlayNext()
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = null,
                            tint = colors.accentText,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Reproducir a continuación",
                            color = colors.textPrimary,
                            fontSize = 13.5.sp,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onToggleQueue()
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isInQueue) Icons.Rounded.RemoveCircleOutline else Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = if (isInQueue) Color(0xFFE11D48) else colors.accentText,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (isInQueue) "Quitar de la cola" else "Añadir a la cola",
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onToggleFavorite()
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isFavorite) Color(0xFFE11D48) else colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (isFavorite) "En Favoritos Izem" else "Marcar como Favorito",
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (onEditMetadata != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onEditMetadata()
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colors.accentText,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Editar metadatos y carátula",
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (currentPlaylistName != null && onRemoveFromCurrentPlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onRemoveFromCurrentPlaylist()
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = Color(0xFFE11D48),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Eliminar de «$currentPlaylistName»",
                            color = Color(0xFFE11D48),
                            fontSize = 13.sp,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "Añadir a playlist",
                    color = colors.accentText,
                    fontSize = 12.sp,
                    fontFamily = sfProFont,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(playlistNames) { plName ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceSubtle.copy(alpha = 0.55f))
                                .clickable {
                                    onAddToPlaylist(plName)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = plName,
                                    color = colors.textPrimary,
                                    fontSize = 12.sp,
                                    fontFamily = sfProFont
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = colors.accentText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent.copy(alpha = 0.14f))
                                .clickable {
                                    onDismiss()
                                    onCreateNewPlaylist()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = colors.accentText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Crear nueva playlist...",
                                color = colors.accentText,
                                fontSize = 12.sp,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = colors.textSecondary, fontFamily = sfProFont)
            }
        }
    )
}

@Composable
fun TrackMetadataEditorDialog(
    track: TrackEntity,
    sfProFont: FontFamily,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        artist: String,
        album: String,
        year: String,
        trackNum: Int,
        discNum: Int,
        genre: String,
        customArtUriString: String?
    ) -> Unit
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember(track.uri) { mutableStateOf(track.title) }
    var artist by remember(track.uri) { mutableStateOf(track.artist) }
    var album by remember(track.uri) { mutableStateOf(track.album) }
    var year by remember(track.uri) { mutableStateOf(track.year) }
    var trackNumText by remember(track.uri) { mutableStateOf(if (track.trackNumber > 0) track.trackNumber.toString() else "") }
    var discNumText by remember(track.uri) { mutableStateOf(track.discNumber.coerceAtLeast(1).toString()) }
    var genre by remember(track.uri) { mutableStateOf(track.genre) }
    var pickedCoverUri by remember(track.uri) { mutableStateOf<String?>(null) }
    var isSearchingOnline by remember(track.uri) { mutableStateOf(false) }
    var onlineCandidates by remember(track.uri) { mutableStateOf<List<OnlineTrackMetadataCandidate>>(emptyList()) }
    var onlineStatusMsg by remember(track.uri) { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) pickedCoverUri = uri.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = ContinuousSquircle(24.dp),
        title = {
            Text(
                text = izemStr(R.string.meta_editor_title),
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(ContinuousSquircle(12.dp))
                                .background(colors.surfaceSubtle)
                                .clickable { imagePicker.launch("image/*") },
                            contentAlignment = Alignment.Center
                        ) {
                            val displayArt = pickedCoverUri ?: track.albumArtPath
                            if (displayArt != null) {
                                AsyncImage(
                                    model = displayArt,
                                    contentDescription = "Carátula",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.Image, null, tint = colors.textSecondary, modifier = Modifier.size(26.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (pickedCoverUri != null) izemStr(R.string.meta_new_cover_ready) else izemStr(R.string.meta_tap_cover),
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { imagePicker.launch("image/*") }
                            )
                            Text(
                                text = izemStr(R.string.meta_manual_preserved),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(12.dp))
                                .background(colors.accentText.copy(alpha = 0.14f))
                                .border(0.75.dp, colors.accentText.copy(alpha = 0.40f), ContinuousSquircle(12.dp))
                                .clickable(enabled = !isSearchingOnline) {
                                    scope.launch {
                                        isSearchingOnline = true
                                        onlineStatusMsg = null
                                        val found = OnlineMetadataEnricher.searchMetadataOnline(
                                            title = title.ifBlank { track.title },
                                            artist = artist.ifBlank { track.artist },
                                            album = album.ifBlank { track.album },
                                            limit = 4
                                        )
                                        onlineCandidates = found
                                        onlineStatusMsg = if (found.isEmpty()) {
                                            "No se encontraron coincidencias online (comprueba tu conexión)."
                                        } else {
                                            "Toca una coincidencia para aplicar metadatos y carátula:"
                                        }
                                        isSearchingOnline = false
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                tint = colors.accentText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = izemStr(if (isSearchingOnline) R.string.meta_searching_online else R.string.meta_search_online),
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (!onlineStatusMsg.isNullOrBlank()) {
                            Text(
                                text = onlineStatusMsg!!,
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                        }
                        onlineCandidates.take(3).forEach { cand ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(10.dp))
                                    .background(colors.surfaceSubtle)
                                    .clickable {
                                        title = cand.title.ifBlank { title }
                                        artist = cand.artist.ifBlank { artist }
                                        album = cand.album.ifBlank { album }
                                        if (cand.year.isNotBlank()) year = cand.year
                                        if (cand.trackNumber > 0) trackNumText = cand.trackNumber.toString()
                                        if (cand.discNumber > 0) discNumText = cand.discNumber.toString()
                                        if (cand.genre.isNotBlank()) genre = cand.genre
                                        onlineCandidates = emptyList()
                                        val artUrl = cand.artworkUrl600
                                        if (!artUrl.isNullOrBlank()) {
                                            scope.launch {
                                                onlineStatusMsg = "Descargando carátula 600×600..."
                                                val local = OnlineMetadataEnricher.downloadArtworkToCache(
                                                    context = context,
                                                    artworkUrl = artUrl,
                                                    trackKey = track.uri
                                                )
                                                if (local != null) {
                                                    pickedCoverUri = local
                                                    onlineStatusMsg = "Metadatos y carátula listos. Pulsa Guardar."
                                                } else {
                                                    onlineStatusMsg = "Metadatos aplicados. Pulsa Guardar."
                                                }
                                            }
                                        } else {
                                            onlineStatusMsg = "Metadatos aplicados. Pulsa Guardar."
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!cand.artworkUrl600.isNullOrBlank()) {
                                    AsyncImage(
                                        model = cand.artworkUrl600,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(34.dp).clip(ContinuousSquircle(6.dp))
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cand.title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(cand.artist.takeIf { it.isNotBlank() }, cand.album.takeIf { it.isNotBlank() }, cand.year.takeIf { it.isNotBlank() }).joinToString(" · "),
                                        color = colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Título", fontFamily = sfProFont) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artista", fontFamily = sfProFont) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = album,
                        onValueChange = { album = it },
                        label = { Text("Álbum", fontFamily = sfProFont) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = year,
                            onValueChange = { if (it.length <= 4) year = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Año", fontFamily = sfProFont) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = trackNumText,
                            onValueChange = { if (it.length <= 3) trackNumText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Pista", fontFamily = sfProFont) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.8f)
                        )
                        OutlinedTextField(
                            value = discNumText,
                            onValueChange = { if (it.length <= 2) discNumText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Disco", fontFamily = sfProFont) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = genre,
                        onValueChange = { genre = it },
                        label = { Text("Género (opcional)", fontFamily = sfProFont) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        title,
                        artist,
                        album,
                        year,
                        trackNumText.toIntOrNull() ?: 0,
                        discNumText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                        genre,
                        pickedCoverUri
                    )
                }
            ) {
                Text("Guardar", color = colors.accentText, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = colors.textSecondary, fontFamily = sfProFont)
            }
        }
    )
}

// =========================================================================
// 4. CLASIFICACIÓN DE BIBLIOTECA Y FECHAS REALES
// =========================================================================

fun resolveTrackYear(title: String, artist: String, album: String, entityYear: String = ""): String {
    val verified = CatalogDeduplicator.sanitizeVerifiedYear(entityYear)
    return verified.ifEmpty { "Sin año" }
}

fun filterTracksByMood(tracks: List<TrackEntity>, mood: IzemMood): List<TrackEntity> {
    if (tracks.isEmpty() || mood == IzemMood.ALL) return tracks

    val filtered = tracks.filter { track ->
        val blob = "${track.title} ${track.artist} ${track.album}".lowercase()
        val yearInt = resolveTrackYear(track.title, track.artist, track.album, track.year).toIntOrNull()

        when (mood) {
            IzemMood.ALL -> true
            IzemMood.ENERGETIC -> {
                val energeticKeywords = listOf(
                    "bad", "beat", "thriller", "smooth", "jam", "black", "rock", "dance",
                    "stop", "working", "wannabe", "speed", "dirty", "scream", "blood",
                    "criminal", "billie", "way you make", "pop", "baby"
                )
                energeticKeywords.any { it in blob } || (yearInt != null && yearInt in 1979..1999)
            }
            IzemMood.NIGHT_CHILL -> {
                val chillKeywords = listOf(
                    "human", "nature", "lady", "girl", "heal", "earth", "stranger", "moscow",
                    "you are not", "alone", "she", "out of my life", "liberian", "butterflies",
                    "heaven", "speechless", "slow", "night", "moon", "amor", "momentos"
                )
                chillKeywords.any { it in blob }
            }
            IzemMood.FOCUS -> {
                track.format.contains("flac", ignoreCase = true) ||
                        track.format.contains("wav", ignoreCase = true)
            }
            IzemMood.HIRES -> {
                track.format.contains("flac", ignoreCase = true) ||
                        track.format.contains("lossless", ignoreCase = true) ||
                        track.format.contains("wav", ignoreCase = true)
            }
        }
    }

    return if (filtered.isNotEmpty()) filtered else tracks
}

fun generateDailyMixes(tracks: List<TrackEntity>): List<DailyMixCard> {
    if (tracks.isEmpty()) return emptyList()
    val mixes = mutableListOf<DailyMixCard>()

    val topArtist = tracks
        .groupBy { if (it.artist.isBlank()) "Artista" else it.artist }
        .maxByOrNull { it.value.size }
        ?.key ?: "Favoritos"
    val artistTracks = tracks.filter { it.artist.equals(topArtist, ignoreCase = true) }
    if (artistTracks.isNotEmpty()) {
        mixes.add(
            DailyMixCard(
                id = "artist_mix",
                title = topArtist,
                subtitle = "${artistTracks.size} pistas",
                badge = "IZEM MIX",
                gradientColors = listOf(Color(0xFF1E293B), Color(0xFF334155)),
                tracks = artistTracks.shuffled()
            )
        )
    }

    val retroTracks = tracks.filter {
        val y = resolveTrackYear(it.title, it.artist, it.album, it.year).toIntOrNull()
        y != null && y in 1970..1999
    }
    if (retroTracks.isNotEmpty()) {
        mixes.add(
            DailyMixCard(
                id = "retro_mix",
                title = "Clásicos 70s – 90s",
                subtitle = "${retroTracks.size} pistas",
                badge = "GOLDEN ERA",
                gradientColors = listOf(Color(0xFF31102F), Color(0xFF4C1D95)),
                tracks = retroTracks.shuffled()
            )
        )
    }

    val hiresTracks = tracks.filter {
        it.format.contains("flac", ignoreCase = true) || it.format.contains("wav", ignoreCase = true)
    }.ifEmpty { tracks }

    mixes.add(
        DailyMixCard(
            id = "hires_mix",
            title = "Master Lossless",
            subtitle = "${hiresTracks.size} pistas sin compresión",
            badge = "HI-RES",
            gradientColors = listOf(Color(0xFF064E3B), Color(0xFF0F172A)),
            tracks = hiresTracks.shuffled()
        )
    )

    return mixes
}

fun pickSmartNextTrack(
    currentTrack: TrackEntity?,
    library: List<TrackEntity>,
    recentUris: List<String>,
    activeMood: IzemMood
): TrackEntity? {
    if (library.isEmpty()) return null
    val moodPool = filterTracksByMood(library, activeMood).ifEmpty { library }
    if (currentTrack == null) return moodPool.random()

    val currentYear = resolveTrackYear(
        currentTrack.title,
        currentTrack.artist,
        currentTrack.album,
        currentTrack.year
    ).toIntOrNull()

    val candidates = moodPool.filter { it.uri != currentTrack.uri && !recentUris.take(5).contains(it.uri) }
        .ifEmpty { moodPool.filter { it.uri != currentTrack.uri } }
        .ifEmpty { moodPool }

    val scored = candidates.map { candidate ->
        var score = 10
        if (candidate.artist.equals(currentTrack.artist, ignoreCase = true)) score += 35
        if (candidate.album.equals(currentTrack.album, ignoreCase = true)) score += 20

        val candYear = resolveTrackYear(
            candidate.title,
            candidate.artist,
            candidate.album,
            candidate.year
        ).toIntOrNull()

        if (currentYear != null && candYear != null) {
            if ((currentYear / 10) == (candYear / 10)) score += 30
            else if (abs(candYear - currentYear) <= 5) score += 20
        }

        if (candidate.format == currentTrack.format) score += 15
        candidate to score
    }.sortedByDescending { it.second }

    return scored.take(4).map { it.first }.randomOrNull() ?: candidates.random()
}

// =========================================================================
// 5. MOTOR DE LETRAS SINCRONIZADAS CON MATCH DE DURACIÓN Y OFFSET EN VIVO
// =========================================================================

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val rawText: String,
    val words: List<LyricWord>,
    val backgroundText: String? = null
)

/**
 * Pure JVM helper ported from BitChord 1.12 `BackgroundVocals.kt`:
 * splits trailing parenthetical backing vocals (e.g. `"I'm patient (Patient)"`)
 * into `backgroundText`, preserving word-level timings for the lead vocal and ignoring
 * mid-word parentheses like `"wait(ing)"` or already-tagged TTML `x-bg` lines.
 */
internal fun splitBackingVocals(lines: List<LyricLine>): List<LyricLine> =
    lines.map { line -> splitSingleBackingVocal(line) }

private fun splitSingleBackingVocal(line: LyricLine): LyricLine {
    if (!line.backgroundText.isNullOrBlank()) return line
    val text = line.rawText.trim()
    if (text.length < 4 || !text.endsWith(")")) return line

    var depth = 0
    var openIdx = -1
    for (i in text.lastIndex downTo 0) {
        when (text[i]) {
            ')' -> depth++
            '(' -> {
                depth--
                if (depth == 0) {
                    openIdx = i
                    break
                }
            }
        }
    }
    if (openIdx <= 0) return line
    // Must be preceded by whitespace (skip mid-word brackets like "wait(ing)")
    if (!text[openIdx - 1].isWhitespace()) return line

    val lead = text.substring(0, openIdx).trimEnd()
    val backing = text.substring(openIdx).trim()
    if (lead.isEmpty() || !backing.any { it.isLetterOrDigit() }) return line

    if (line.words.isEmpty()) {
        return line.copy(rawText = lead, backgroundText = backing)
    }

    // Find the first word starting with '(' that matches the trailing backing phrase
    val splitWordIdx = line.words.indexOfLast { it.text.trimStart().startsWith("(") }
    if (splitWordIdx <= 0) {
        return line.copy(rawText = lead, backgroundText = backing)
    }
    return line.copy(
        rawText = lead,
        words = line.words.take(splitWordIdx),
        backgroundText = backing
    )
}

@Composable
fun AuraSyncLyricsView(
    track: TrackEntity?,
    currentPositionMs: Long = 0L,
    totalDurationMs: Long = 0L,
    positionProvider: () -> Long = { currentPositionMs },
    durationProvider: () -> Long = { totalDurationMs },
    positionSampledAtMsProvider: () -> Double = { Double.NaN },
    discontinuityProvider: () -> Long = { 0L },
    isPlaying: Boolean,
    isVisible: Boolean = true,
    overBlurredCover: Boolean = false,
    accentColor: Color,
    musixmatchEnabled: Boolean,
    sfProFont: FontFamily,
    lyricsOffsetMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
    onAdjustOffsetMs: (Long) -> Unit = {},
    onResetOffset: () -> Unit = {},
    onSeekToMs: (Long) -> Unit,
    onClose: () -> Unit,
    onOpenScreenshotStudio: ((List<String>, Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val reduceMotion = rememberSystemReduceMotion()
    val listState = rememberLazyListState()
    var lyricsLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    val searchingDefaultText = izemStr(R.string.lyrics_searching)
    val unavailableDefaultText = izemStr(R.string.lyrics_unavailable)
    var lyricsSourceLabel by remember(searchingDefaultText) { mutableStateOf(searchingDefaultText) }
    var lyricsRefreshCounter by remember { mutableIntStateOf(0) }
    var manualScrollPauseUntilMs by remember { mutableLongStateOf(0L) }
    var showSourcePicker by remember { mutableStateOf(false) }

    val lyricsPrefs = remember(context) { context.getSharedPreferences("izem_prefs", Context.MODE_PRIVATE) }
    var selectedSource by remember(track?.uri) {
        val key = com.example.miplayerv13.data.lyricsSourcePrefKeyForTrack(track?.uri)
        mutableStateOf(
            com.example.miplayerv13.data.parseLyricsSourcePreference(lyricsPrefs.getString(key, null))
        )
    }

    val currentPosProvider by rememberUpdatedState(positionProvider)
    val currentDurProvider by rememberUpdatedState(durationProvider)
    val currentSampledProvider by rememberUpdatedState(positionSampledAtMsProvider)
    val currentDiscProvider by rememberUpdatedState(discontinuityProvider)
    @Suppress("UNUSED_VARIABLE")
    val latestSpeed by rememberUpdatedState(playbackSpeed)

    // Reloj guiado en Double (portado de BitChord 1.12 `LyricClock`): cero deriva por truncado entero
    val smoothPositionState = remember { mutableLongStateOf(currentPosProvider()) }
    val lyricClock = remember(track?.uri) { IzemLyricClock(currentPosProvider()) }

    LaunchedEffect(track?.uri) {
        val initPos = currentPosProvider()
        val nowMs = System.nanoTime() / 1_000_000.0
        lyricClock.hold(initPos, nowMs, currentDiscProvider(), preserveDisplay = false)
        smoothPositionState.longValue = initPos
        manualScrollPauseUntilMs = 0L
        runCatching { listState.scrollToItem(0) }
    }

    LaunchedEffect(isPlaying, isVisible, track?.uri) {
        if (!isVisible || !isPlaying) {
            val nowMs = System.nanoTime() / 1_000_000.0
            val reading = IzemLyricClockReading(
                positionMs = currentPosProvider(),
                sampledAtMs = currentSampledProvider(),
                discontinuity = currentDiscProvider(),
                isPlaying = isPlaying
            )
            lyricClock.observe(reading, nowMs, active = isVisible)?.let { held ->
                smoothPositionState.longValue = held
            }
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { frameNanos ->
                val capDur = currentDurProvider()
                val nowMs = frameNanos / 1_000_000.0
                val reading = IzemLyricClockReading(
                    positionMs = currentPosProvider(),
                    sampledAtMs = currentSampledProvider(),
                    discontinuity = currentDiscProvider(),
                    isPlaying = true
                )
                val nextMs = lyricClock.frame(nowMs = nowMs, reading = reading).coerceAtLeast(0L)
                smoothPositionState.longValue = if (capDur > 0L) nextMs.coerceAtMost(capDur) else nextMs
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            manualScrollPauseUntilMs = System.currentTimeMillis() + 2600L
        }
    }

    val stableDurationMs = remember(track?.uri, track?.durationMs) {
        (track?.durationMs ?: 0L).takeIf { it > 0L } ?: currentDurProvider()
    }

    LaunchedEffect(track?.uri, track?.title, track?.artist, track?.album, musixmatchEnabled, lyricsRefreshCounter, selectedSource) {
        lyricsSourceLabel = searchingDefaultText
        var receivedLocal = false
        IzemLyricsEngine.loadLyricsProgressive(
            context = context,
            track = track,
            durationMs = stableDurationMs,
            onlineEnabled = musixmatchEnabled,
            preferredSource = selectedSource,
            onImmediateLocal = { localRes ->
                receivedLocal = true
                lyricsLines = splitBackingVocals(localRes.lines)
                lyricsSourceLabel = localRes.sourceLabel
            }
        )?.let { finalRes ->
            lyricsLines = splitBackingVocals(finalRes.lines)
            lyricsSourceLabel = finalRes.sourceLabel
        } ?: run {
            if (!receivedLocal) {
                lyricsLines = IzemLyricsEngine.parsePlainLyricsLines(unavailableDefaultText)
                lyricsSourceLabel = unavailableDefaultText
            }
        }
    }

    val hasWordTimestamps = remember(lyricsLines) { lyricsLines.any { it.words.isNotEmpty() } }
    val hasLineTimestamps = remember(lyricsLines) { lyricsLines.any { it.startMs >= 0L } }

    // derivedStateOf: sólo recompone el LazyColumn cuando cambia realmente el índice de línea activo
    val activeLineIndex by remember(lyricsLines, hasLineTimestamps, lyricsOffsetMs) {
        derivedStateOf {
            if (lyricsLines.isEmpty() || !hasLineTimestamps) -1
            else {
                val eff = (smoothPositionState.longValue + lyricsOffsetMs).coerceAtLeast(0L)
                val idx = lyricsLines.indexOfLast { it.startMs >= 0L && eff >= it.startMs }
                if (idx >= 0) {
                    val line = lyricsLines[idx]
                    val nextStart = lyricsLines.getOrNull(idx + 1)?.startMs
                    val longInstrumentalBreak = nextStart != null && (nextStart - line.endMs) >= 3200L && eff > line.endMs + 2200L
                    if (longInstrumentalBreak) -1 else idx
                } else -1
            }
        }
    }

    LaunchedEffect(activeLineIndex) {
        if (activeLineIndex >= 0 &&
            activeLineIndex < lyricsLines.size &&
            System.currentTimeMillis() >= manualScrollPauseUntilMs
        ) {
            val targetScroll = (activeLineIndex - 1).coerceAtLeast(0)
            listState.animateScrollToItem(targetScroll)
        }
    }

    val primaryCoverInk = if (overBlurredCover) Color.White else colors.textPrimary
    val secondaryCoverInk = if (overBlurredCover) Color.White.copy(alpha = 0.78f) else colors.textSecondary
    val highlightInk = if (overBlurredCover) lerp(accentColor, Color(0xFFFFE09E), 0.58f) else colors.accentText
    val chipFill = if (overBlurredCover) Color.Black.copy(alpha = 0.44f) else colors.surfaceSubtle

    val containerModifier = if (overBlurredCover) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .height(330.dp)
            .trueLiquidGlass(
                cornerRadius = IzemTokens.RadiusXl,
                topAlpha = 0.24f,
                bottomAlpha = 0.10f,
                borderAlpha = 0.45f,
                tintColor = colors.accent,
                isLightTheme = !colors.isDark
            )
    }

    Box(modifier = containerModifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 48.dp, bottom = if (hasLineTimestamps) 62.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(if (hasLineTimestamps) 12.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            itemsIndexed(
                items = lyricsLines,
                key = { idx, line -> "${idx}_${line.startMs}_${line.rawText.hashCode()}" }
            ) { index, line ->
                val isCurrentLine = index == activeLineIndex
                val isTimed = line.startMs >= 0L
                val distance = if (activeLineIndex >= 0) abs(index - activeLineIndex) else 0
                val falloffAlpha = if (!isTimed) {
                    0.94f
                } else {
                    BITCHORD_LINE_FALLOFF_ALPHA[distance.coerceAtMost(BITCHORD_LINE_FALLOFF_ALPHA.lastIndex)]
                }
                val lineAlpha by animateFloatAsState(
                    targetValue = falloffAlpha,
                    animationSpec = tween(durationMillis = BITCHORD_LYRIC_SETTLE_MS, easing = BITCHORD_LYRIC_EASING),
                    label = "BitChordLineAlpha"
                )
                val lineScale by animateFloatAsState(
                    targetValue = if (!isTimed || isCurrentLine) 1f else BITCHORD_INACTIVE_SCALE,
                    animationSpec = tween(durationMillis = BITCHORD_LYRIC_SETTLE_MS, easing = BITCHORD_LYRIC_EASING),
                    label = "BitChordLineScale"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = lineAlpha
                            scaleX = lineScale
                            scaleY = lineScale
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isCurrentLine && line.words.isEmpty()) {
                                if (overBlurredCover) Color.White.copy(alpha = 0.14f)
                                else colors.surfaceSubtle.copy(alpha = 0.35f)
                            } else Color.Transparent
                        )
                        .then(
                            if (isTimed) {
                                Modifier.clickable {
                                    manualScrollPauseUntilMs = 0L
                                    onSeekToMs((line.startMs - lyricsOffsetMs).coerceAtLeast(0L))
                                }
                            } else Modifier
                        )
                        .padding(vertical = 5.dp, horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (line.words.isNotEmpty()) {
                        BitChordSweptLyricLine(
                            line = line,
                            positionProvider = { (smoothPositionState.longValue + lyricsOffsetMs).coerceAtLeast(0L) },
                            style = TextStyle(
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isCurrentLine) 20.sp else 18.sp,
                                lineHeight = 27.sp,
                                textAlign = TextAlign.Center
                            ),
                            litColor = if (overBlurredCover) Color.White else primaryCoverInk,
                            dimAlpha = BITCHORD_UNSUNG_ALPHA,
                            glowAlpha = if (isCurrentLine) 0.58f else 0f,
                            reduceMotion = reduceMotion,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = line.rawText,
                            color = if (isCurrentLine) highlightInk else primaryCoverInk,
                            fontFamily = sfProFont,
                            fontWeight = if (isCurrentLine) FontWeight.Bold else if (!isTimed) FontWeight.Medium else FontWeight.SemiBold,
                            fontSize = when {
                                isCurrentLine -> 20.sp
                                !isTimed -> 17.sp
                                else -> 16.sp
                            },
                            lineHeight = 24.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (!line.backgroundText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = line.backgroundText,
                            color = (if (isCurrentLine) highlightInk else secondaryCoverInk).copy(
                                alpha = if (isCurrentLine) 0.76f else 0.54f
                            ),
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = if (isCurrentLine) 14.sp else 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    if (overBlurredCover) {
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.54f), Color.Transparent)
                        )
                    } else {
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val syncTag = when {
                    hasWordTimestamps -> izemStr(R.string.lyrics_sync_word)
                    hasLineTimestamps -> izemStr(R.string.lyrics_sync_line)
                    lyricsLines.isNotEmpty() -> izemStr(R.string.lyrics_sync_unsynced)
                    else -> ""
                }
                val combinedBadge = when {
                    syncTag.isEmpty() -> lyricsSourceLabel
                    lyricsSourceLabel.contains("Palabra", ignoreCase = true) ||
                        lyricsSourceLabel.contains("Frase", ignoreCase = true) ||
                        lyricsSourceLabel.contains("Sin sincron", ignoreCase = true) ||
                        lyricsSourceLabel.contains("Word", ignoreCase = true) -> lyricsSourceLabel
                    else -> "$lyricsSourceLabel · $syncTag"
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .clip(CircleShape)
                        .clickable { showSourcePicker = !showSourcePicker }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = combinedBadge,
                        color = secondaryCoverInk,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = izemStr(R.string.lyrics_source_picker_title),
                        tint = secondaryCoverInk,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenScreenshotStudio != null && lyricsLines.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(chipFill)
                                .clickable {
                                    onOpenScreenshotStudio(
                                        lyricsLines.map { it.rawText.trim() }.filter { it.isNotEmpty() },
                                        activeLineIndex
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = izemStr(R.string.player_capture_lyric),
                                tint = secondaryCoverInk,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    if (track != null) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(chipFill)
                                .clickable {
                                    invalidateTrackLyricsCache(context, track, stableDurationMs)
                                    lyricsRefreshCounter++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh lyrics",
                                tint = secondaryCoverInk,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(chipFill)
                            .clickable { onClose() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = izemStr(R.string.action_close),
                            tint = primaryCoverInk,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (showSourcePicker) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val options = listOf(
                        com.example.miplayerv13.data.IzemLyricsSourcePreference.AUTO to izemStr(R.string.lyrics_source_auto),
                        com.example.miplayerv13.data.IzemLyricsSourcePreference.EMBEDDED to izemStr(R.string.lyrics_source_embedded),
                        com.example.miplayerv13.data.IzemLyricsSourcePreference.TTML to izemStr(R.string.lyrics_source_ttml),
                        com.example.miplayerv13.data.IzemLyricsSourcePreference.LYRICS_PLUS to izemStr(R.string.lyrics_source_lyricsplus),
                        com.example.miplayerv13.data.IzemLyricsSourcePreference.LRCLIB to izemStr(R.string.lyrics_source_lrclib)
                    )
                    options.forEach { (pref, label) ->
                        val active = selectedSource == pref
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) highlightInk else chipFill)
                                .clickable {
                                    selectedSource = pref
                                    showSourcePicker = false
                                    val key = com.example.miplayerv13.data.lyricsSourcePrefKeyForTrack(track?.uri)
                                    lyricsPrefs.edit().putString(key, pref.id).apply()
                                    if (track != null) {
                                        invalidateTrackLyricsCache(context, track, stableDurationMs)
                                    }
                                    lyricsRefreshCounter++
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color(0xFF1A120C) else primaryCoverInk,
                                fontFamily = sfProFont,
                                fontSize = 10.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (hasLineTimestamps) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (overBlurredCover) Color.Black.copy(alpha = 0.62f) else colors.surface.copy(alpha = 0.90f))
                    .border(
                        0.8.dp,
                        if (overBlurredCover) Color.White.copy(alpha = 0.22f) else colors.divider,
                        RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "-0.2s",
                    color = primaryCoverInk,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onAdjustOffsetMs(-200L) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = if (lyricsOffsetMs >= 0) "Sync +${lyricsOffsetMs}ms" else "Sync ${lyricsOffsetMs}ms",
                    color = highlightInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.clickable { onResetOffset() }
                )
                Text(
                    text = "+0.2s",
                    color = primaryCoverInk,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onAdjustOffsetMs(200L) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private fun stripParenthesesAndTags(raw: String): String {
    val noParens = raw.replace(Regex("\\(.*?\\)|\\[.*?]"), "")
    val noTags = noParens.replace(Regex("(?i)\\b(remastered|remaster|official|audio|video|hd|hq)\\b"), "")
    return noTags.trim()
}

private fun lyricsCacheKeys(track: TrackEntity, durationMs: Long): Pair<String, String> {
    val durSec = if (durationMs > 0) (durationMs / 1000L).toInt() else (track.durationMs / 1000L).toInt()
    val sig = "${track.title.trim().lowercase().hashCode()}_${track.artist.trim().lowercase().hashCode()}_${track.album.trim().lowercase().hashCode()}_$durSec"
    return "lrc_v5_$sig.lrc" to "lrc_v5_$sig.txt"
}

fun invalidateTrackLyricsCache(context: Context, track: TrackEntity, durationMs: Long) {
    try {
        val (lrcKey, txtKey) = lyricsCacheKeys(track, durationMs)
        File(context.filesDir, lrcKey).delete()
        File(context.filesDir, txtKey).delete()
        IzemLyricsEngine.invalidateV6Cache(context, track, durationMs)
    } catch (_: Exception) {}
}

suspend fun loadBestLyrics(
    context: Context,
    track: TrackEntity?,
    durationMs: Long,
    onlineEnabled: Boolean
): Pair<List<LyricLine>, String> = IzemLyricsEngine.loadUnifiedLyrics(context, track, durationMs, onlineEnabled)

fun parseLrcText(lrcContent: String, totalDurationMs: Long): List<LyricLine> {
    val enhanced = EnhancedLrcParser.parse(lrcContent)
    if (enhanced.isNotEmpty()) {
        return enhanced.map { it.toLyricLine() }
    }
    return emptyList()
}

// =========================================================================
// 6. CONTROLES DE AUDIO (TEMPO/PITCH 0.01x) Y PANEL DE AJUSTES IZEM WRAPPED
// =========================================================================

@Composable
fun MetricSpeedAndPitchCard(
    currentSpeed: Float,
    currentPitch: Float,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onReset: () -> Unit,
    sfProFont: FontFamily,
    activeAccent: Color,
    isEmbedded: Boolean = false
) {
    val colors = IzemTheme.colors
    val cardModifier = if (isEmbedded) {
        Modifier.fillMaxWidth()
    } else {
        Modifier
            .fillMaxWidth()
            .trueLiquidGlass(
                cornerRadius = 20.dp,
                topAlpha = 0.16f,
                bottomAlpha = 0.05f,
                borderAlpha = 0.32f,
                tintColor = colors.accent,
                isLightTheme = !colors.isDark
            )
            .padding(16.dp)
    }

    Column(
        modifier = cardModifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Velocidad y Tono",
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceSubtle)
                    .clickable { onReset() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Reset 1.00x",
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    fontFamily = sfProFont,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Velocidad (Tempo)", color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = String.format("%.2fx", currentSpeed),
                    color = colors.accentText,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepPillButton("-0.05", colors.accentText) { onSpeedChange(currentSpeed - 0.05f) }
                StepPillButton("-0.01", colors.accentText) { onSpeedChange(currentSpeed - 0.01f) }
                Slider(
                    value = currentSpeed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.50f..2.00f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.surface,
                        activeTrackColor = colors.accentText,
                        inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                    )
                )
                StepPillButton("+0.01", colors.accentText) { onSpeedChange(currentSpeed + 0.01f) }
                StepPillButton("+0.05", colors.accentText) { onSpeedChange(currentSpeed + 0.05f) }
            }
        }

        HorizontalDivider(color = colors.divider)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Tono (Pitch)", color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = String.format("%.2fx", currentPitch),
                    color = colors.accentText,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepPillButton("-0.05", colors.accentText) { onPitchChange(currentPitch - 0.05f) }
                StepPillButton("-0.01", colors.accentText) { onPitchChange(currentPitch - 0.01f) }
                Slider(
                    value = currentPitch,
                    onValueChange = onPitchChange,
                    valueRange = 0.50f..1.50f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.surface,
                        activeTrackColor = colors.accentText,
                        inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                    )
                )
                StepPillButton("+0.01", colors.accentText) { onPitchChange(currentPitch + 0.01f) }
                StepPillButton("+0.05", colors.accentText) { onPitchChange(currentPitch + 0.05f) }
            }
        }
    }
}

@Composable
private fun StepPillButton(label: String, accent: Color, onClick: () -> Unit) {
    val colors = IzemTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(0.6.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun IzemSettingsAndWrappedView(
    settings: IzemSettingsState,
    allTracks: List<TrackEntity>,
    currentSpeed: Float,
    currentPitch: Float,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onResetSpeedPitch: () -> Unit,
    currentSortOrder: TrackSortOrder = TrackSortOrder.TITLE_ASC,
    onSortOrderChange: (TrackSortOrder) -> Unit = {},
    onClearLyricsCache: () -> Unit = {},
    onCrossfadeChange: (Int) -> Unit = {},
    onReplayGainChange: (Boolean) -> Unit = {},
    onVinylWarmthChange: (Boolean) -> Unit = {},
    activeAccent: Color,
    sfProFont: FontFamily,
    onOpenWrappedStory: () -> Unit = {},
    onPlayTimeCapsule: (List<TrackEntity>) -> Unit
) {
    val totalTracks = allTracks.size
    val losslessCount = allTracks.count {
        it.format.contains("flac", ignoreCase = true) ||
                it.format.contains("wav", ignoreCase = true) ||
                it.format.contains("alac", ignoreCase = true)
    }
    val losslessPercent = if (totalTracks > 0) (losslessCount * 100) / totalTracks else 0
    val topArtistEntry = allTracks
        .groupBy { it.artist.ifBlank { "Desconocido" } }
        .maxByOrNull { it.value.size }
    val topArtistName = topArtistEntry?.key ?: "Sin datos"
    val topArtistSongs = topArtistEntry?.value?.size ?: 0
    val estimatedMinutes = (totalTracks * 3.8f).toInt()

    var cacheClearedBanner by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .trueLiquidGlass(
                        cornerRadius = IzemTokens.RadiusLg,
                        topAlpha = 0.28f,
                        bottomAlpha = 0.10f,
                        borderAlpha = 0.48f,
                        tintColor = activeAccent,
                        glassDensity = settings.glassOpacityMultiplier
                    )
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IzemLogoBadge(size = 38.dp, accentColor = activeAccent)
                            Text(
                                text = "Resumen de Biblioteca",
                                color = IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "$losslessPercent% Hi-Res",
                                color = IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Artista principal",
                                color = IzemTokens.TextSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                            Text(
                                text = topArtistName,
                                color = IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$topArtistSongs pistas",
                                color = activeAccent,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(40.dp)
                                .background(Color.White.copy(alpha = 0.12f))
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 16.dp)
                        ) {
                            Text(
                                text = "Catálogo",
                                color = IzemTokens.TextSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "$totalTracks pistas",
                                color = IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "$estimatedMinutes min de audio",
                                color = activeAccent,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(activeAccent.copy(alpha = 0.18f))
                            .clickable { onOpenWrappedStory() }
                            .padding(vertical = 11.dp, horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Ver Historias Wrapped",
                            tint = activeAccent,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ver Historias Wrapped",
                            color = IzemTokens.TextPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable {
                                if (allTracks.isNotEmpty()) {
                                    onPlayTimeCapsule(allTracks.shuffled().take(15))
                                }
                            }
                            .padding(vertical = 11.dp, horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Lanzar Cápsula del Tiempo",
                            color = IzemTokens.TextPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        item {
            SettingsSection(
                title = "Ordenación de biblioteca",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TrackSortOrder.entries.toList()) { order ->
                        val isSelected = currentSortOrder == order
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) activeAccent.copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) activeAccent else Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSortOrderChange(order) }
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = order.label,
                                color = if (isSelected) activeAccent else IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            SettingsSection(
                title = "Velocidad y tono",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                MetricSpeedAndPitchCard(
                    currentSpeed = currentSpeed,
                    currentPitch = currentPitch,
                    onSpeedChange = onSpeedChange,
                    onPitchChange = onPitchChange,
                    onReset = onResetSpeedPitch,
                    sfProFont = sfProFont,
                    activeAccent = activeAccent,
                    isEmbedded = true
                )
            }
        }

        item {
            SettingsSection(
                title = "Efectos DSP y audio analógico",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Fundido suave entre pistas (Crossfade)",
                        color = IzemTokens.TextPrimary,
                        fontSize = 13.sp,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (settings.crossfadeSeconds > 0) "${settings.crossfadeSeconds}s" else "Desactivado",
                        color = activeAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Slider(
                    value = settings.crossfadeSeconds.toFloat(),
                    onValueChange = {
                        val sec = (it + 0.5f).toInt()
                        settings.updateCrossfade(sec)
                        onCrossfadeChange(sec)
                    },
                    valueRange = 0f..10f,
                    steps = 9,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = activeAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    )
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                SettingsToggleRow(
                    title = "Normalización de Ganancia (ReplayGain)",
                    subtitle = "Nivelación dinámica de volumen para evitar saltos y distorsiones",
                    checked = settings.replayGainNormalized,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = {
                        settings.updateReplayGain(it)
                        onReplayGainChange(it)
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                SettingsToggleRow(
                    title = "Calidez Analógica Vinilo (Analog Warmth)",
                    subtitle = "Realce armónico en graves/medios con la resonancia de un tocadiscos",
                    checked = settings.vinylAnalogWarmth,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = {
                        settings.updateVinylWarmth(it)
                        onVinylWarmthChange(it)
                    }
                )
            }
        }

        item {
            SettingsSection(
                title = "Pantalla y respuesta táctil",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val modes = listOf(
                        false to "Modo Esencial",
                        true to "Modo Estudio Pro"
                    )
                    modes.forEach { (adv, label) ->
                        val selected = settings.isAdvancedMode == adv
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) activeAccent.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) activeAccent else Color.White.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { settings.updateAdvancedMode(adv) }
                                .padding(vertical = 11.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) activeAccent else IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                SettingsToggleRow(
                    title = "Motor 120Hz Nativo (Ultra-Smooth)",
                    subtitle = "Desbloquea 120 FPS reales en animaciones, listas y giro del vinilo",
                    checked = settings.highRefreshRate120Hz,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = { settings.update120Hz(it) }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                SettingsToggleRow(
                    title = "Físicas Elásticas (Spring Feedback)",
                    subtitle = "Compresión táctil con respuesta háptica al interactuar",
                    checked = settings.appleSpringPhysics,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = { settings.updateApplePhysics(it) }
                )
            }
        }

        item {
            SettingsSection(
                title = "Aspecto y Liquid Glass",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IzemThemeMode.entries.toList()) { mode ->
                        val isSelected = settings.themeMode == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) mode.baseColor.copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) mode.baseColor else Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { settings.updateThemeMode(mode) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(mode.baseColor)
                                )
                                Text(
                                    text = mode.title,
                                    color = IzemTokens.TextPrimary,
                                    fontFamily = sfProFont,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Densidad óptica Liquid Glass", color = IzemTokens.TextPrimary, fontSize = 12.sp)
                    Text("${(settings.glassOpacityMultiplier * 100).toInt()}%", color = activeAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.glassOpacityMultiplier,
                    onValueChange = { settings.updateGlassOpacity(it) },
                    valueRange = 0.6f..1.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = activeAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Desenfoque de fondo (Backdrop Blur)", color = IzemTokens.TextPrimary, fontSize = 12.sp)
                    Text("${(settings.blurIntensityMultiplier * 100).toInt()}%", color = activeAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.blurIntensityMultiplier,
                    onValueChange = { settings.updateBlurIntensity(it) },
                    valueRange = 0.4f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = activeAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    )
                )
            }
        }

        item {
            SettingsSection(
                title = "Letras y filtros de biblioteca",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                SettingsToggleRow(
                    title = "Sincronización Online LRCLIB",
                    subtitle = "Descarga letras sincronizadas exactas por duración si no hay archivo .lrc local",
                    checked = settings.musixmatchSyncEnabled,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = { settings.updateMusixmatch(it) }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                SettingsToggleRow(
                    title = "Omitir audios cortos (< 30 s)",
                    subtitle = "Filtra notas de voz de WhatsApp y alertas al escanear carpetas",
                    checked = settings.skipShortAudioFiles,
                    accent = activeAccent,
                    sfProFont = sfProFont,
                    onCheckedChange = { settings.updateSkipShort(it) }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable {
                            onClearLyricsCache()
                            cacheClearedBanner = true
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (cacheClearedBanner) "Caché de letras vaciada" else "Limpiar caché de letras (.LRC)",
                            color = if (cacheClearedBanner) activeAccent else IzemTokens.TextPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Fuerza una nueva descarga sincronizada por duración",
                            color = IzemTokens.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = activeAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        item {
            SettingsSection(
                title = "Acerca de Izem",
                accent = activeAccent,
                glassDensity = settings.glassOpacityMultiplier,
                sfProFont = sfProFont
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IzemLogoBadge(size = 36.dp, accentColor = activeAccent)
                        Column {
                            Text(
                                text = "Izem Hi-Fi Music Player",
                                color = IzemTokens.TextPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "v1.0.0 • Studio Edition",
                                color = IzemTokens.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(activeAccent.copy(alpha = 0.18f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Pro Studio",
                            color = activeAccent,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    accent: Color,
    glassDensity: Float,
    sfProFont: FontFamily,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            color = IzemTokens.TextSecondary,
            fontFamily = sfProFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .trueLiquidGlass(
                    cornerRadius = 20.dp,
                    topAlpha = 0.14f,
                    bottomAlpha = 0.04f,
                    borderAlpha = 0.28f,
                    tintColor = accent,
                    glassDensity = glassDensity
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    sfProFont: FontFamily,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = IzemTokens.TextPrimary,
                fontFamily = sfProFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Text(
                text = subtitle,
                color = IzemTokens.TextSecondary,
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF090B10),
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@Composable
fun SleepTimerAnalogSheet(
    state: SleepTimerUiState,
    currentAlbum: String,
    sfProFont: FontFamily,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onSelectEndOfAlbum: () -> Unit,
    onExtendMinutes: (Int) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val candleGlow = Color(0xFFFFB74D)
    val warmIvory = Color(0xFFF9F1E4)
    val warmMuted = Color(0xFFD0C1AE)

    fun formatTimerClock(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        val hrs = s / 3600
        val mins = (s % 3600) / 60
        val remS = s % 60
        return if (hrs > 0) String.format("%d:%02d:%02d", hrs, mins, remS)
        else String.format("%02d:%02d", mins, remS)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF19130E),
        shape = ContinuousSquircle(26.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(candleGlow.copy(alpha = 0.18f))
                        .border(0.75.dp, candleGlow.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = candleGlow,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Temporizador nocturno",
                        color = warmIvory,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = if (state.isFadingOut) {
                            "Atenuación analógica en curso..."
                        } else {
                            "Desvanecimiento suave al pausar"
                        },
                        color = if (state.isFadingOut) candleGlow else warmMuted,
                        fontFamily = sfProFont,
                        fontSize = 12.sp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.isActive) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(18.dp))
                            .background(Color(0xFF241B13))
                            .border(0.75.dp, candleGlow.copy(alpha = 0.35f), ContinuousSquircle(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (state.mode) {
                                    SleepTimerMode.COUNTDOWN -> "Tiempo restante"
                                    SleepTimerMode.END_OF_TRACK -> "Fin de esta pista"
                                    SleepTimerMode.END_OF_ALBUM -> if (state.remainingAlbumTracks > 0) {
                                        "Fin de álbum (+${state.remainingAlbumTracks} restantes)"
                                    } else {
                                        "Última pista del álbum"
                                    }
                                    SleepTimerMode.OFF -> ""
                                },
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = formatTimerClock(state.remainingSeconds),
                                color = candleGlow,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        if (state.isFadingOut) {
                            LinearProgressIndicator(
                                progress = { (1f - state.fadeProgress).coerceIn(0f, 1f) },
                                color = candleGlow,
                                trackColor = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                Text(
                    text = "Duración",
                    color = warmMuted,
                    fontFamily = sfProFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        val activeChip = state.mode == SleepTimerMode.COUNTDOWN &&
                            ((state.totalSeconds + 59) / 60) == mins
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(ContinuousSquircle(14.dp))
                                .background(if (activeChip) candleGlow else Color(0xFF281F17))
                                .border(
                                    0.75.dp,
                                    if (activeChip) candleGlow else Color.White.copy(alpha = 0.14f),
                                    ContinuousSquircle(14.dp)
                                )
                                .clickable {
                                    onSelectMinutes(mins)
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${mins}m",
                                color = if (activeChip) Color(0xFF1A120B) else warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }

                // Al terminar la canción actual
                val endTrackSelected = state.mode == SleepTimerMode.END_OF_TRACK
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(14.dp))
                        .background(if (endTrackSelected) candleGlow.copy(alpha = 0.22f) else Color(0xFF261D15))
                        .border(
                            0.75.dp,
                            if (endTrackSelected) candleGlow else Color.White.copy(alpha = 0.12f),
                            ContinuousSquircle(14.dp)
                        )
                        .clickable {
                            onSelectEndOfTrack()
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = if (endTrackSelected) candleGlow else warmMuted, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Al terminar esta canción",
                        color = warmIvory,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Al terminar el álbum actual
                if (currentAlbum.isNotBlank()) {
                    val endAlbumSelected = state.mode == SleepTimerMode.END_OF_ALBUM
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(14.dp))
                            .background(if (endAlbumSelected) candleGlow.copy(alpha = 0.22f) else Color(0xFF261D15))
                            .border(
                                0.75.dp,
                                if (endAlbumSelected) candleGlow else Color.White.copy(alpha = 0.12f),
                                ContinuousSquircle(14.dp)
                            )
                            .clickable {
                                onSelectEndOfAlbum()
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Album, null, tint = if (endAlbumSelected) candleGlow else warmMuted, modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Al terminar el álbum",
                                color = warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = currentAlbum,
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.mode == SleepTimerMode.COUNTDOWN) {
                    TextButton(onClick = { onExtendMinutes(5) }) {
                        Text("+5 min", color = candleGlow, fontWeight = FontWeight.Bold)
                    }
                }
                if (state.isActive) {
                    TextButton(
                        onClick = {
                            onCancel()
                            onDismiss()
                        }
                    ) {
                        Text("Desactivar", color = Color(0xFFFF7A85), fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    TextButton(onClick = onDismiss) {
                        Text("Cerrar", color = warmMuted)
                    }
                }
            }
        }
    )
}

@Composable
fun CozyLampAtmosphereSheet(
    warmLampEnabled: Boolean,
    lampIntensity: Float,
    rainEnabled: Boolean,
    rainVolume: Float,
    crackleEnabled: Boolean,
    crackleVolume: Float,
    vinylWarmthEnabled: Boolean,
    sfProFont: FontFamily,
    onWarmLampToggle: (Boolean) -> Unit,
    onLampIntensityChange: (Float) -> Unit,
    onRainChange: (Boolean, Float) -> Unit,
    onCrackleChange: (Boolean, Float) -> Unit,
    onVinylWarmthChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val candleGlow = Color(0xFFFFB74D)
    val warmIvory = Color(0xFFF9F1E4)
    val warmMuted = Color(0xFFD0C1AE)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF19130E),
        shape = ContinuousSquircle(26.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(candleGlow.copy(alpha = 0.20f))
                        .border(0.75.dp, candleGlow.copy(alpha = 0.50f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = candleGlow,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Luz, lluvia y vinilo",
                        color = warmIvory,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "Atmósfera nocturna analógica",
                        color = warmMuted,
                        fontFamily = sfProFont,
                        fontSize = 12.sp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Presets rápidos
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isRainNightPreset = warmLampEnabled && rainEnabled && crackleEnabled
                    val isLampOnlyPreset = warmLampEnabled && !rainEnabled && !crackleEnabled
                    val isOffPreset = !warmLampEnabled && !rainEnabled && !crackleEnabled

                    listOf(
                        Triple("Noche lluvia", isRainNightPreset) {
                            onWarmLampToggle(true)
                            onLampIntensityChange(0.85f)
                            onRainChange(true, 0.38f)
                            onCrackleChange(true, 0.22f)
                        },
                        Triple("Solo luz", isLampOnlyPreset) {
                            onWarmLampToggle(true)
                            onLampIntensityChange(0.85f)
                            onRainChange(false, rainVolume)
                            onCrackleChange(false, crackleVolume)
                        },
                        Triple("Apagar", isOffPreset) {
                            onWarmLampToggle(false)
                            onRainChange(false, rainVolume)
                            onCrackleChange(false, crackleVolume)
                        }
                    ).forEach { (label, active, action) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(ContinuousSquircle(12.dp))
                                .background(if (active) candleGlow else Color(0xFF261D15))
                                .border(
                                    0.75.dp,
                                    if (active) candleGlow else Color.White.copy(alpha = 0.14f),
                                    ContinuousSquircle(12.dp)
                                )
                                .clickable { action() }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color(0xFF1A120B) else warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 1. Lámpara cálida + intensidad
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(16.dp))
                        .background(Color(0xFF241B13))
                        .border(0.75.dp, Color.White.copy(alpha = 0.10f), ContinuousSquircle(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Modo Lámpara Cálida",
                                color = warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Luz tenue ámbar y vela viva",
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = warmLampEnabled,
                            onCheckedChange = onWarmLampToggle,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A120B),
                                checkedTrackColor = candleGlow
                            )
                        )
                    }
                    if (warmLampEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Intensidad",
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                            Slider(
                                value = lampIntensity,
                                onValueChange = onLampIntensityChange,
                                valueRange = 0.25f..1.0f,
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = candleGlow,
                                    activeTrackColor = candleGlow,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            Text(
                                text = "${(lampIntensity * 100).toInt()}%",
                                color = candleGlow,
                                fontFamily = sfProFont,
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }

                // 2. Lluvia en la ventana
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(16.dp))
                        .background(Color(0xFF241B13))
                        .border(0.75.dp, Color.White.copy(alpha = 0.10f), ContinuousSquircle(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lluvia en la ventana",
                                color = warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Sonido suave procedimental al reproducir",
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = rainEnabled,
                            onCheckedChange = { onRainChange(it, rainVolume) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A120B),
                                checkedTrackColor = candleGlow
                            )
                        )
                    }
                    if (rainEnabled) {
                        Slider(
                            value = rainVolume,
                            onValueChange = { onRainChange(true, it) },
                            valueRange = 0.05f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = candleGlow,
                                activeTrackColor = candleGlow,
                                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                            )
                        )
                    }
                }

                // 3. Crujido LP + Calidez analógica
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(16.dp))
                        .background(Color(0xFF241B13))
                        .border(0.75.dp, Color.White.copy(alpha = 0.10f), ContinuousSquircle(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Crujido de vinilo LP",
                                color = warmIvory,
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Textura cálida de aguja sobre surco",
                                color = warmMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = crackleEnabled,
                            onCheckedChange = { onCrackleChange(it, crackleVolume) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A120B),
                                checkedTrackColor = candleGlow
                            )
                        )
                    }
                    if (crackleEnabled) {
                        Slider(
                            value = crackleVolume,
                            onValueChange = { onCrackleChange(true, it) },
                            valueRange = 0.05f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = candleGlow,
                                activeTrackColor = candleGlow,
                                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                            )
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Calidez analógica (graves suaves)",
                            color = warmIvory,
                            fontFamily = sfProFont,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = vinylWarmthEnabled,
                            onCheckedChange = onVinylWarmthChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A120B),
                                checkedTrackColor = candleGlow
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Listo", color = candleGlow, fontWeight = FontWeight.Bold)
            }
        }
    )
}
