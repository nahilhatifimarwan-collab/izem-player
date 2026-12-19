package com.example.miplayerv13.utils

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

enum class IzemLanguageMode(val code: String, val nativeLabel: String) {
    SYSTEM("system", "System"),
    EN("en", "English"),
    ES("es", "Español")
}

/**
 * Provides localized Android Resources inside Compose without replacing LocalContext
 * (so Activity casts, launchers, and Intent calls continue to work reliably everywhere).
 */
val LocalIzemResources = compositionLocalOf<Resources?> { null }

@Composable
@ReadOnlyComposable
fun izemStr(@StringRes id: Int): String {
    val res = LocalIzemResources.current ?: LocalContext.current.resources
    return res.getString(id)
}

@Composable
@ReadOnlyComposable
fun izemStr(@StringRes id: Int, vararg formatArgs: Any): String {
    val res = LocalIzemResources.current ?: LocalContext.current.resources
    return res.getString(id, *formatArgs)
}

/**
 * Pure Kotlin locale resolver (safe for JVM unit tests without Android stubs).
 * Defaults to English ("en") unless the user explicitly chooses "es" or the device
 * system language starts with "es".
 */
fun resolveEffectiveLanguageTag(
    selectedModeCode: String?,
    systemLanguageTag: String?
): String {
    val cleanMode = selectedModeCode?.trim()?.lowercase().orEmpty()
    return when (cleanMode) {
        "en" -> "en"
        "es" -> "es"
        else -> {
            val sys = systemLanguageTag?.trim()?.lowercase().orEmpty()
            if (sys == "es" || sys.startsWith("es-") || sys.startsWith("es_")) "es" else "en"
        }
    }
}

/**
 * Wraps an Android Context + Configuration so Compose stringResource(...) updates
 * immediately when switching language inside Settings (works even on API 24+ and Win.apk).
 */
fun createLocalizedContextAndConfig(
    baseContext: Context,
    mode: IzemLanguageMode
): Pair<Context, Configuration> {
    val sysTag = Locale.getDefault().language
    val tag = resolveEffectiveLanguageTag(mode.code, sysTag)
    val locale = Locale.forLanguageTag(tag)
    val config = Configuration(baseContext.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    val localizedCtx = baseContext.createConfigurationContext(config)
    return localizedCtx to config
}
