package com.example.miplayerv13.data

/**
 * Perfil / cuenta personal 100% local de IZEM.
 * Puro Kotlin (sin dependencias Android) para serialización JSON y pruebas unitarias JVM.
 */
data class IzemUserProfile(
    val displayName: String = "Mi Estudio Izem",
    val handle: String = "@izem",
    val bio: String = "Mi colección personal · 100% local",
    val avatarPath: String = "",
    val signatureQuote: String = "",
    val createdAtMs: Long = 0L
) {
    fun toJsonMap(): Map<String, Any?> = linkedMapOf(
        "displayName" to displayName,
        "handle" to normalizeUserHandle(handle),
        "bio" to bio,
        "avatarPath" to avatarPath,
        "signatureQuote" to signatureQuote,
        "createdAtMs" to createdAtMs
    )

    companion object {
        fun fromJsonMap(raw: Map<String, Any?>?): IzemUserProfile {
            if (raw == null) return IzemUserProfile()
            val name = raw["displayName"]?.toString()?.trim()?.take(48).orEmpty().ifEmpty { "Mi Estudio Izem" }
            val handle = normalizeUserHandle(raw["handle"]?.toString().orEmpty()).ifEmpty { "@izem" }
            val bio = raw["bio"]?.toString()?.trim()?.take(180).orEmpty().ifEmpty { "Mi colección personal · 100% local" }
            val avatar = raw["avatarPath"]?.toString()?.trim().orEmpty()
            val quote = raw["signatureQuote"]?.toString()?.trim()?.take(120).orEmpty()
            val created = when (val v = raw["createdAtMs"]) {
                is Number -> v.toLong()
                is String -> v.toLongOrNull() ?: 0L
                else -> 0L
            }
            return IzemUserProfile(
                displayName = name,
                handle = handle,
                bio = bio,
                avatarPath = avatar,
                signatureQuote = quote,
                createdAtMs = created
            )
        }
    }
}

/** Normaliza un identificador de usuario local garantizando el prefijo `@` si no está vacío. */
internal fun normalizeUserHandle(raw: String): String {
    val clean = raw.trim()
        .replace(Regex("\\s+"), "")
        .replace(Regex("[^@a-zA-Z0-9._-]"), "")
    if (clean.isEmpty()) return ""
    val withoutLeadingAt = clean.trimStart('@')
    if (withoutLeadingAt.isEmpty()) return ""
    return "@${withoutLeadingAt.take(23)}"
}
