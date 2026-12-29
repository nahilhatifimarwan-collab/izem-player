package com.example.miplayerv13.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// =========================================================================
// IZEM EDITORIAL PALETTE — Warm Ivory, Light Oak & Studio Obsidian
// =========================================================================

// Light Mode: Sunlit Warm Ivory & Scandinavian Light Oak
val IzemLightBackground = Color(0xFFF6F1E7)        // Warm parchment ivory (never harsh white)
val IzemLightBackgroundSecondary = Color(0xFFEFE8DA)
val IzemLightSurface = Color(0xFFFFFCF6)           // Cream linen elevated card
val IzemLightSurfaceElevated = Color(0xFFE9DFCE)   // Soft oak tint
val IzemLightSurfaceSubtle = Color(0xFFE2D7C3)
val IzemLightTextPrimary = Color(0xFF1A1713)       // Deep espresso charcoal
val IzemLightTextSecondary = Color(0xFF665E52)     // Warm walnut taupe
val IzemLightTextMuted = Color(0xFF978D7E)

// Dark Mode: Deep Studio Acoustic Obsidian & Bone Ivory
val IzemDarkBackground = Color(0xFF0E1015)         // Warm deep acoustic obsidian
val IzemDarkBackgroundSecondary = Color(0xFF14171F)
val IzemDarkSurface = Color(0xFF181B24)            // Satin dark panel
val IzemDarkSurfaceElevated = Color(0xFF212531)    // Elevated slate
val IzemDarkSurfaceSubtle = Color(0xFF282D3B)
val IzemDarkTextPrimary = Color(0xFFF7F4EE)        // Warm bone ivory ink
val IzemDarkTextSecondary = Color(0xFFA8A095)      // Warm stone grey
val IzemDarkTextMuted = Color(0xFF6D675E)

// Signature Light Oak & Acoustic Brass Tokens
val IzemOakWarm = Color(0xFFE7D6B9)                // Scandinavian blonde oak
val IzemOakGlow = Color(0xFFD4B895)                // Warm honey oak midtone
val IzemOakGrain = Color(0xFF9C794D)               // Natural oak fiber grain
val IzemOakDeep = Color(0xFF5D462B)                // Recessed oak shadow
val IzemAmberAccent = Color(0xFFD9872E)            // Acoustic brass amber
val IzemGoldAccent = Color(0xFFC9984D)             // Satin bronze highlight

@Immutable
data class IzemThemeColors(
    val isDark: Boolean,
    val background: Color,
    val backgroundSecondary: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val oakLight: Color,
    val oakMid: Color,
    val oakGrain: Color,
    val oakBorder: Color,
    val accent: Color,
    val accentText: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val glassTop: Color,
    val glassBottom: Color,
    val glassBorder: Color,
    val glassShadow: Color
)

private fun colorToHsvArray(c: Color): FloatArray {
    val r = if (c.red.isFinite()) c.red.coerceIn(0f, 1f) else 0f
    val g = if (c.green.isFinite()) c.green.coerceIn(0f, 1f) else 0f
    val b = if (c.blue.isFinite()) c.blue.coerceIn(0f, 1f) else 0f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val rawH = when {
        delta <= 1e-5f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    val h = if (rawH.isFinite()) ((rawH % 360f) + 360f) % 360f else 0f
    val s = if (max <= 1e-5f || !delta.isFinite()) 0f else (delta / max).coerceIn(0f, 1f)
    return floatArrayOf(h, s, max.coerceIn(0f, 1f))
}

private fun safeColorHsv(h: Float, s: Float, v: Float): Color {
    val safeH = if (h.isFinite()) ((h % 360f) + 360f) % 360f else 0f
    val safeS = if (s.isFinite()) s.coerceIn(0f, 1f) else 0f
    val safeV = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
    return Color.hsv(safeH, safeS, safeV)
}

/**
 * Ensures any dynamically extracted Nuvio album accent retains legible contrast
 * on both Warm Ivory surfaces and Deep Obsidian surfaces.
 */
fun computeAccessibleAccent(rawAccent: Color, isDark: Boolean): Color {
    val hsv = colorToHsvArray(rawAccent)
    if (isDark) {
        hsv[1] = hsv[1].coerceIn(0.30f, 0.85f)
        hsv[2] = hsv[2].coerceIn(0.72f, 0.96f)
    } else {
        hsv[1] = hsv[1].coerceIn(0.42f, 0.88f)
        hsv[2] = hsv[2].coerceIn(0.36f, 0.62f)
    }
    return safeColorHsv(hsv[0], hsv[1], hsv[2])
}

fun contrastForegroundOn(bg: Color): Color {
    val lum = 0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue
    return if (lum > 0.56f) Color(0xFF1A1713) else Color(0xFFF7F4EE)
}

private fun clampDarkWash(color: Color, maxBrightness: Float = 0.16f): Color {
    val hsv = colorToHsvArray(color)
    hsv[1] = hsv[1].coerceAtMost(0.75f)
    hsv[2] = hsv[2].coerceAtMost(maxBrightness)
    return safeColorHsv(hsv[0], hsv[1], hsv[2])
}

private fun clampLightTint(color: Color, minBrightness: Float = 0.45f): Color {
    val hsv = colorToHsvArray(color)
    hsv[1] = hsv[1].coerceIn(0.28f, 0.85f)
    hsv[2] = hsv[2].coerceAtLeast(minBrightness)
    return safeColorHsv(hsv[0], hsv[1], hsv[2])
}

fun buildIzemThemeColors(
    isDark: Boolean,
    accentColor: Color,
    secondaryTint: Color = accentColor,
    deepAtmosphere: Color = accentColor,
    tintIntensity: Float = 1.25f,
    warmLampMode: Boolean = false
): IzemThemeColors {
    if (warmLampMode) {
        val lampAmber = lerp(Color(0xFFE8A252), accentColor, 0.22f)
        val lampSafe = computeAccessibleAccent(lampAmber, isDark = true)
        return IzemThemeColors(
            isDark = true,
            background = Color(0xFF0E0A07),
            backgroundSecondary = Color(0xFF140E0A),
            surface = Color(0xFF17110C),
            surfaceElevated = Color(0xFF211811),
            surfaceSubtle = Color(0xFF2B1F16).copy(alpha = 0.78f),
            oakLight = Color(0xFFE5C49A),
            oakMid = Color(0xFFC99B66),
            oakGrain = Color(0xFF8F6A42),
            oakBorder = Color(0xFFFFE2BC).copy(alpha = 0.22f),
            accent = lampAmber,
            accentText = lampSafe,
            onAccent = Color(0xFF1A120B),
            textPrimary = Color(0xFFEFE3D2),
            textSecondary = Color(0xFFB5A38E),
            textMuted = Color(0xFF7D6D5C),
            divider = Color(0xFFFFE6C7).copy(alpha = 0.09f),
            glassTop = Color(0xFF241911).copy(alpha = 0.86f),
            glassBottom = Color(0xFF110C08).copy(alpha = 0.94f),
            glassBorder = Color(0xFFFFE2BC).copy(alpha = 0.28f),
            glassShadow = Color.Black.copy(alpha = 0.65f)
        )
    }

    val safeAccent = computeAccessibleAccent(accentColor, isDark)
    val onAccentInk = contrastForegroundOn(accentColor)
    val k = tintIntensity.coerceIn(0f, 1.6f)

    return if (isDark) {
        val darkWash = clampDarkWash(
            lerp(deepAtmosphere, accentColor, (0.28f + 0.08f * k).coerceIn(0f, 0.55f)),
            maxBrightness = (0.14f + 0.055f * k).coerceAtMost(0.24f)
        )
        val darkSecWash = clampDarkWash(
            lerp(deepAtmosphere, secondaryTint, 0.45f),
            maxBrightness = (0.18f + 0.06f * k).coerceAtMost(0.28f)
        )
        val tintedBg = lerp(IzemDarkBackground, darkWash, (0.68f * k).coerceIn(0f, 0.96f))
        val tintedBgSec = lerp(tintedBg, darkSecWash, (0.34f * k).coerceIn(0f, 0.55f))
        val tintedSurface = lerp(IzemDarkSurface, darkSecWash, (0.58f * k).coerceIn(0f, 0.88f))
        val tintedSurfaceElevated = lerp(tintedSurface, clampDarkWash(accentColor, 0.34f), (0.22f * k).coerceIn(0f, 0.42f))
        val tintedSurfaceSubtle = lerp(tintedSurfaceElevated, darkSecWash, (0.20f * k).coerceIn(0f, 0.36f)).copy(alpha = 0.76f)

        IzemThemeColors(
            isDark = true,
            background = tintedBg,
            backgroundSecondary = tintedBgSec,
            surface = tintedSurface,
            surfaceElevated = tintedSurfaceElevated,
            surfaceSubtle = tintedSurfaceSubtle,
            oakLight = lerp(IzemOakWarm, safeAccent, (0.26f * k).coerceIn(0f, 0.45f)),
            oakMid = lerp(IzemOakGlow, safeAccent, (0.34f * k).coerceIn(0f, 0.55f)),
            oakGrain = lerp(IzemOakGrain, accentColor, (0.22f * k).coerceIn(0f, 0.40f)),
            oakBorder = lerp(IzemOakWarm, safeAccent, (0.38f * k).coerceIn(0f, 0.60f)).copy(alpha = 0.34f),
            accent = accentColor,
            accentText = safeAccent,
            onAccent = onAccentInk,
            textPrimary = IzemDarkTextPrimary,
            textSecondary = IzemDarkTextSecondary,
            textMuted = IzemDarkTextMuted,
            divider = IzemDarkTextPrimary.copy(alpha = 0.10f),
            glassTop = lerp(tintedSurfaceElevated, safeAccent, (0.22f * k).coerceIn(0f, 0.38f)).copy(alpha = 0.84f),
            glassBottom = lerp(tintedBg, darkWash, (0.45f * k).coerceIn(0f, 0.75f)).copy(alpha = 0.92f),
            glassBorder = lerp(Color(0xFFFFF8EE), safeAccent, (0.30f * k).coerceIn(0f, 0.50f)).copy(alpha = 0.36f),
            glassShadow = Color.Black.copy(alpha = 0.55f)
        )
    } else {
        val lightPrimaryTint = clampLightTint(accentColor)
        val lightSecTint = clampLightTint(secondaryTint)
        val tintedBg = lerp(IzemLightBackground, lightPrimaryTint, (0.12f * k).coerceIn(0f, 0.28f))
        val tintedBgSec = lerp(IzemLightBackgroundSecondary, lightSecTint, (0.15f * k).coerceIn(0f, 0.32f))
        val tintedSurface = lerp(IzemLightSurface, lightPrimaryTint, (0.08f * k).coerceIn(0f, 0.20f))
        val tintedSurfaceElevated = lerp(IzemLightSurfaceElevated, lightSecTint, (0.16f * k).coerceIn(0f, 0.34f))
        val tintedSurfaceSubtle = lerp(IzemLightSurfaceSubtle, lightPrimaryTint, (0.14f * k).coerceIn(0f, 0.30f)).copy(alpha = 0.70f)

        IzemThemeColors(
            isDark = false,
            background = tintedBg,
            backgroundSecondary = tintedBgSec,
            surface = tintedSurface,
            surfaceElevated = tintedSurfaceElevated,
            surfaceSubtle = tintedSurfaceSubtle,
            oakLight = lerp(IzemOakWarm, safeAccent, (0.20f * k).coerceIn(0f, 0.38f)),
            oakMid = lerp(IzemOakGlow, safeAccent, (0.26f * k).coerceIn(0f, 0.45f)),
            oakGrain = lerp(IzemOakGrain, safeAccent, (0.20f * k).coerceIn(0f, 0.38f)),
            oakBorder = lerp(Color(0xFFB5966D), safeAccent, (0.28f * k).coerceIn(0f, 0.48f)).copy(alpha = 0.40f),
            accent = safeAccent,
            accentText = safeAccent,
            onAccent = contrastForegroundOn(safeAccent),
            textPrimary = IzemLightTextPrimary,
            textSecondary = IzemLightTextSecondary,
            textMuted = IzemLightTextMuted,
            divider = IzemLightTextPrimary.copy(alpha = 0.09f),
            glassTop = lerp(Color(0xFFFFFCF6), lightPrimaryTint, (0.14f * k).coerceIn(0f, 0.28f)).copy(alpha = 0.90f),
            glassBottom = lerp(Color(0xFFF1E7D5), lightSecTint, (0.18f * k).coerceIn(0f, 0.34f)).copy(alpha = 0.84f),
            glassBorder = Color.White.copy(alpha = 0.92f),
            glassShadow = lerp(Color(0xFF3E301D), safeAccent, (0.24f * k).coerceIn(0f, 0.40f)).copy(alpha = 0.16f)
        )
    }
}
