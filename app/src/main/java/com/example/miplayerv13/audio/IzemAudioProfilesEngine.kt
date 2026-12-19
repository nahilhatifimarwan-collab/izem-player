package com.example.miplayerv13.audio

import kotlin.math.roundToInt

/**
 * Motor puro de Perfiles de Audio y Auto-EQ por Dispositivo de Salida.
 * 100% libre de dependencias Android en su núcleo para pruebas unitarias JVM deterministas.
 */
enum class AudioOutputRoute(
    val id: String,
    val label: String,
    val shortBadge: String
) {
    SPEAKER("speaker", "Altavoz integrado", "Altavoz"),
    WIRED_HEADSET("wired", "Cable / USB-DAC", "Cable · DAC"),
    BLUETOOTH("bluetooth", "Audio Bluetooth", "Bluetooth")
}

// Constantes enteras oficiales de android.media.AudioDeviceInfo (evita stubs en unit tests JVM)
private const val DEVICE_TYPE_WIRED_HEADSET = 3
private const val DEVICE_TYPE_WIRED_HEADPHONES = 4
private const val DEVICE_TYPE_LINE_ANALOG = 5
private const val DEVICE_TYPE_LINE_DIGITAL = 6
private const val DEVICE_TYPE_BLUETOOTH_SCO = 7
private const val DEVICE_TYPE_BLUETOOTH_A2DP = 8
private const val DEVICE_TYPE_USB_DEVICE = 11
private const val DEVICE_TYPE_USB_ACCESSORY = 12
private const val DEVICE_TYPE_USB_HEADSET = 22
private const val DEVICE_TYPE_BLE_HEADSET = 26
private const val DEVICE_TYPE_BLE_SPEAKER = 27
private const val DEVICE_TYPE_BLE_BROADCAST = 30

/**
 * Clasifica la ruta activa priorizando auriculares/DAC por cable sobre Bluetooth y altavoz integrado.
 * En Android el altavoz interno siempre suele aparecer listado junto con BT/cable.
 */
internal fun classifyOutputDeviceTypes(deviceTypes: IntArray): AudioOutputRoute {
    var hasBluetooth = false
    for (type in deviceTypes) {
        when (type) {
            DEVICE_TYPE_WIRED_HEADSET,
            DEVICE_TYPE_WIRED_HEADPHONES,
            DEVICE_TYPE_LINE_ANALOG,
            DEVICE_TYPE_LINE_DIGITAL,
            DEVICE_TYPE_USB_DEVICE,
            DEVICE_TYPE_USB_ACCESSORY,
            DEVICE_TYPE_USB_HEADSET -> return AudioOutputRoute.WIRED_HEADSET

            DEVICE_TYPE_BLUETOOTH_A2DP,
            DEVICE_TYPE_BLUETOOTH_SCO,
            DEVICE_TYPE_BLE_HEADSET,
            DEVICE_TYPE_BLE_SPEAKER,
            DEVICE_TYPE_BLE_BROADCAST -> hasBluetooth = true
        }
    }
    return if (hasBluetooth) AudioOutputRoute.BLUETOOTH else AudioOutputRoute.SPEAKER
}

data class IzemSoundProfile(
    val id: String,
    val name: String,
    val subtitle: String,
    val eqEnabled: Boolean,
    val eqPresetName: String,
    val eqBandsDb: List<Float>,
    val vinylWarmth: Boolean,
    val replayGainMode: ReplayGainMode,
    val crossfadeSec: Int,
    val recommendsWarmLamp: Boolean = false,
    val isCustom: Boolean = false
)

object IzemSoundProfileCatalog {
    val builtInProfiles: List<IzemSoundProfile> = listOf(
        IzemSoundProfile(
            id = "hifi_pure",
            name = "Hi-Fi Puro / DAC",
            subtitle = "Señal directa sin EQ · ReplayGain de álbum",
            eqEnabled = false,
            eqPresetName = "Plano",
            eqBandsDb = listOf(0f, 0f, 0f, 0f, 0f),
            vinylWarmth = false,
            replayGainMode = ReplayGainMode.ALBUM,
            crossfadeSec = 0
        ),
        IzemSoundProfile(
            id = "izem_studio",
            name = "Izem Studio",
            subtitle = "Curva equilibrada de referencia con aire en agudos",
            eqEnabled = true,
            eqPresetName = "Izem Studio",
            eqBandsDb = listOf(2.5f, 1.2f, 0.0f, 1.8f, 3.0f),
            vinylWarmth = false,
            replayGainMode = ReplayGainMode.AUTO,
            crossfadeSec = 0
        ),
        IzemSoundProfile(
            id = "bt_punch",
            name = "Bluetooth Dinámico",
            subtitle = "Refuerzo de cuerpo para compresión inalámbrica",
            eqEnabled = true,
            eqPresetName = "Bluetooth",
            eqBandsDb = listOf(3.5f, 1.8f, 0.5f, 2.2f, 2.8f),
            vinylWarmth = true,
            replayGainMode = ReplayGainMode.TRACK,
            crossfadeSec = 2
        ),
        IzemSoundProfile(
            id = "speaker_clear",
            name = "Altavoz Nítido",
            subtitle = "Recorta subgraves y abre voces para altavoz móvil",
            eqEnabled = true,
            eqPresetName = "Altavoz",
            eqBandsDb = listOf(-2.5f, 0.5f, 3.8f, 3.5f, 2.0f),
            vinylWarmth = false,
            replayGainMode = ReplayGainMode.TRACK,
            crossfadeSec = 0
        ),
        IzemSoundProfile(
            id = "night_vinyl",
            name = "Vinilo Nocturno",
            subtitle = "Graves sedosos y agudos suaves para baja escucha",
            eqEnabled = true,
            eqPresetName = "Cálido",
            eqBandsDb = listOf(3.2f, 2.4f, 0.2f, -1.2f, -2.5f),
            vinylWarmth = true,
            replayGainMode = ReplayGainMode.ALBUM,
            crossfadeSec = 0,
            recommendsWarmLamp = true
        )
    )

    fun defaultProfileIdForRoute(route: AudioOutputRoute): String = when (route) {
        AudioOutputRoute.SPEAKER -> "speaker_clear"
        AudioOutputRoute.WIRED_HEADSET -> "hifi_pure"
        AudioOutputRoute.BLUETOOTH -> "bt_punch"
    }

    fun findById(id: String, customProfiles: List<IzemSoundProfile> = emptyList()): IzemSoundProfile? =
        builtInProfiles.firstOrNull { it.id == id } ?: customProfiles.firstOrNull { it.id == id }
}

private fun escapeField(raw: String): String =
    raw.replace("\\", "\\\\")
        .replace("\t", " ")
        .replace("\n", " ")
        .replace("\r", " ")
        .replace("|", "\\p")

private fun unescapeField(raw: String): String =
    raw.replace("\\p", "|").replace("\\\\", "\\")

/** Serialización compacta en texto plano (sin org.json) compatible con JVM tests y SharedPreferences. */
internal fun serializeCustomProfiles(profiles: List<IzemSoundProfile>): String {
    return profiles.filter { it.isCustom }.joinToString(separator = "\n") { p ->
        val bands = (0 until 5).joinToString(",") { idx ->
            val g = p.eqBandsDb.getOrElse(idx) { 0f }.coerceIn(-12f, 12f)
            ((g * 10f).roundToInt() / 10f).toString()
        }
        listOf(
            escapeField(p.id),
            escapeField(p.name),
            escapeField(p.subtitle),
            if (p.eqEnabled) "1" else "0",
            escapeField(p.eqPresetName),
            bands,
            if (p.vinylWarmth) "1" else "0",
            p.replayGainMode.name,
            p.crossfadeSec.coerceIn(0, 10).toString(),
            if (p.recommendsWarmLamp) "1" else "0"
        ).joinToString("|")
    }
}

internal fun deserializeCustomProfiles(encoded: String): List<IzemSoundProfile> {
    if (encoded.isBlank()) return emptyList()
    val result = mutableListOf<IzemSoundProfile>()
    encoded.lineSequence().forEach { line ->
        if (line.isBlank()) return@forEach
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var escaped = false
        for (ch in line) {
            if (escaped) {
                if (ch == 'p') sb.append('|') else sb.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '|') {
                tokens.add(sb.toString())
                sb.setLength(0)
            } else {
                sb.append(ch)
            }
        }
        tokens.add(sb.toString())
        if (tokens.size < 9) return@forEach

        val id = unescapeField(tokens[0]).trim()
        val name = unescapeField(tokens[1]).trim()
        if (id.isEmpty() || name.isEmpty()) return@forEach

        val subtitle = unescapeField(tokens[2]).trim().ifEmpty { "Perfil personalizado" }
        val eqEnabled = tokens[3] == "1"
        val presetName = unescapeField(tokens[4]).trim().ifEmpty { name }
        val parsedBands = tokens[5].split(",").mapNotNull { it.trim().toFloatOrNull() }
        val bands = List(5) { idx -> parsedBands.getOrElse(idx) { 0f }.coerceIn(-12f, 12f) }
        val warmth = tokens[6] == "1"
        val rgMode = ReplayGainMode.entries.firstOrNull { it.name == tokens[7].trim() } ?: ReplayGainMode.AUTO
        val crossfade = tokens[8].trim().toIntOrNull()?.coerceIn(0, 10) ?: 0
        val warmLamp = tokens.getOrNull(9)?.trim() == "1"

        result.add(
            IzemSoundProfile(
                id = id,
                name = name,
                subtitle = subtitle,
                eqEnabled = eqEnabled,
                eqPresetName = presetName,
                eqBandsDb = bands,
                vinylWarmth = warmth,
                replayGainMode = rgMode,
                crossfadeSec = crossfade,
                recommendsWarmLamp = warmLamp,
                isCustom = true
            )
        )
    }
    return result
}
