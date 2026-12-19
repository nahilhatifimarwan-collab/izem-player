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
    ES("es", "Español"),
    FR("fr", "Français"),
    DE("de", "Deutsch"),
    PT("pt", "Português"),
    IT("it", "Italiano"),
    NL("nl", "Nederlands"),
    PL("pl", "Polski"),
    JA("ja", "日本語"),
    KO("ko", "한국어"),
    ZH("zh-CN", "简体中文"),
    AR("ar", "العربية"),
    RU("ru", "Русский"),
    TR("tr", "Türkçe"),
    ID("id", "Bahasa Indonesia")
}

private val SUPPORTED_BASE_TAGS = mapOf(
    "en" to "en",
    "es" to "es",
    "fr" to "fr",
    "de" to "de",
    "pt" to "pt",
    "it" to "it",
    "nl" to "nl",
    "pl" to "pl",
    "ja" to "ja",
    "ko" to "ko",
    "zh" to "zh-CN",
    "zh-cn" to "zh-CN",
    "ar" to "ar",
    "ru" to "ru",
    "tr" to "tr",
    "id" to "id",
    "in" to "id"
)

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
 * Supports all 15 bundled languages and defaults cleanly to English ("en").
 */
fun resolveEffectiveLanguageTag(
    selectedModeCode: String?,
    systemLanguageTag: String?
): String {
    val cleanMode = selectedModeCode?.trim()?.lowercase().orEmpty()
    if (cleanMode.isNotBlank() && cleanMode != "system") {
        SUPPORTED_BASE_TAGS[cleanMode]?.let { return it }
        val modePrefix = cleanMode.substringBefore('-').substringBefore('_')
        SUPPORTED_BASE_TAGS[modePrefix]?.let { return it }
    }
    val sys = systemLanguageTag?.trim()?.lowercase().orEmpty()
    if (sys.isNotBlank()) {
        SUPPORTED_BASE_TAGS[sys]?.let { return it }
        val sysPrefix = sys.substringBefore('-').substringBefore('_')
        SUPPORTED_BASE_TAGS[sysPrefix]?.let { return it }
    }
    return "en"
}

/**
 * Wraps an Android Context + Configuration so Compose string helpers update
 * immediately when switching language inside Settings (works on API 24+ and Win.apk).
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
