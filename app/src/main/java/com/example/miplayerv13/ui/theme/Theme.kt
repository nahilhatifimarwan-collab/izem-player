package com.example.miplayerv13.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalIzemColors = staticCompositionLocalOf {
    buildIzemThemeColors(isDark = false, accentColor = IzemAmberAccent)
}

object IzemTheme {
    val colors: IzemThemeColors
        @Composable
        get() = LocalIzemColors.current
}

val IzemDarkColorScheme = darkColorScheme(
    primary = IzemOakGlow,
    secondary = IzemOakWarm,
    tertiary = IzemAmberAccent,
    background = IzemDarkBackground,
    surface = IzemDarkSurface,
    surfaceVariant = IzemDarkSurfaceElevated,
    onPrimary = IzemLightTextPrimary,
    onBackground = IzemDarkTextPrimary,
    onSurface = IzemDarkTextPrimary,
    onSurfaceVariant = IzemDarkTextSecondary
)

val IzemLightColorScheme = lightColorScheme(
    primary = IzemAmberAccent,
    secondary = IzemOakGrain,
    tertiary = IzemOakGlow,
    background = IzemLightBackground,
    surface = IzemLightSurface,
    surfaceVariant = IzemLightSurfaceElevated,
    onPrimary = IzemDarkTextPrimary,
    onBackground = IzemLightTextPrimary,
    onSurface = IzemLightTextPrimary,
    onSurfaceVariant = IzemLightTextSecondary
)

@Composable
fun MiPlayerV13Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val sfProFont = remember(context) { AppFonts.getSFPro(context) }
    val colorScheme = if (darkTheme) IzemDarkColorScheme else IzemLightColorScheme
    val izemColors = remember(darkTheme) {
        buildIzemThemeColors(isDark = darkTheme, accentColor = IzemAmberAccent)
    }

    CompositionLocalProvider(LocalIzemColors provides izemColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = remember(sfProFont) { createAppTypography(sfProFont) },
            content = content
        )
    }
}
