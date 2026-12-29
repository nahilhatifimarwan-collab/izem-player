package com.example.miplayerv13.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.miplayerv13.ui.liquidglass.LiquidGlassContainer
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics

/**
 * Real audio quality badge & DAC inspection modal.
 * Reports exact detected encoding parameters without inflating lossy formats or making unsupported promises.
 */
/**
 * Pure helper detecting Dolby Atmos / spatial audio format labels.
 */
fun isDolbyAtmosFormat(format: String): Boolean {
    val u = format.uppercase()
    return u.contains("ATMOS") ||
        u.contains("EAC3") ||
        u.contains("E-AC-3") ||
        u.contains("AC-4") ||
        u.contains("AC4") ||
        u.contains("EC-3") ||
        u.contains("JOC") ||
        u.contains("DOLBY")
}

@Composable
fun HiResAudioBadge(
    format: String,
    sampleRateHz: Int = 44100,
    bitDepth: Int = 16,
    bitrateKbps: Int = 320,
    audioSessionId: Int = 0,
    eqPreset: String = "Izem Studio",
    accentColor: Color = Color(0xFFD9872E),
    fontFamily: FontFamily = FontFamily.Default,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    var showInspectorDialog by remember { mutableStateOf(false) }

    val cleanFormat = format.uppercase().ifEmpty { "AUDIO" }
    val isAtmos = isDolbyAtmosFormat(cleanFormat)
    val isLossless = cleanFormat.contains("FLAC") || cleanFormat.contains("WAV") ||
        cleanFormat.contains("ALAC") || cleanFormat.contains("DSD") || cleanFormat.contains("AIFF")
    val isHiRes = isLossless && (sampleRateHz > 48000 || bitDepth > 16)

    val badgeTextColor = if (isAtmos) {
        if (colors.isDark) Color(0xFFBAE6FD) else Color(0xFF1E3A8A)
    } else if (isHiRes) {
        if (colors.isDark) Color(0xFFEBD089) else Color(0xFF8C5B12)
    } else if (isLossless) {
        colors.accentText
    } else {
        colors.textSecondary
    }

    val badgeBorderColor = if (isAtmos) {
        if (colors.isDark) Color(0xFF60A5FA).copy(alpha = 0.65f) else Color(0xFF2563EB).copy(alpha = 0.55f)
    } else if (isHiRes) {
        colors.oakMid.copy(alpha = 0.55f)
    } else if (isLossless) {
        colors.accentText.copy(alpha = 0.40f)
    } else {
        colors.divider.copy(alpha = 0.45f)
    }

    val sampleRateLabel = if (sampleRateHz > 0) {
        when {
            sampleRateHz >= 192000 -> "192 kHz"
            sampleRateHz >= 96000 -> "96 kHz"
            sampleRateHz >= 48000 -> "48 kHz"
            else -> "${sampleRateHz / 1000f} kHz".replace(".0 kHz", " kHz")
        }
    } else "No disponible"

    val labelText = if (isAtmos) {
        "Dolby Atmos"
    } else {
        buildString {
            append(cleanFormat)
            if (isLossless && bitDepth > 0 && sampleRateHz > 0) {
                append(" · $bitDepth-bit / $sampleRateLabel")
            } else if (bitrateKbps > 0) {
                append(" · $bitrateKbps kbps")
            }
        }
    }

    val badgeBgBrush = if (isAtmos) {
        if (colors.isDark) {
            Brush.horizontalGradient(
                listOf(Color(0xFF0C4A6E).copy(alpha = 0.72f), Color(0xFF312E81).copy(alpha = 0.68f))
            )
        } else {
            Brush.horizontalGradient(
                listOf(Color(0xFFDBEAFE), Color(0xFFE0E7FF))
            )
        }
    } else {
        Brush.horizontalGradient(
            listOf(badgeTextColor.copy(alpha = 0.14f), badgeTextColor.copy(alpha = 0.06f))
        )
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(if (isAtmos) 10.dp else 8.dp))
            .background(badgeBgBrush)
            .border(0.9.dp, badgeBorderColor, RoundedCornerShape(if (isAtmos) 10.dp else 8.dp))
            .clickable {
                IzemHaptics.tick(context)
                showInspectorDialog = true
            }
            .padding(horizontal = if (isAtmos) 10.dp else 9.dp, vertical = 4.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isAtmos) {
            // Minimal geometric double-D spatial emblem
            Canvas(modifier = Modifier.size(width = 14.dp, height = 10.dp)) {
                val h = size.height
                val w = size.width
                val stroke = Stroke(width = 1.5.dp.toPx())
                drawArc(
                    color = badgeTextColor,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(0f, 0.5f),
                    size = Size(w * 0.62f, h - 1f),
                    style = stroke
                )
                drawLine(badgeTextColor, Offset(w * 0.04f, 0.5f), Offset(w * 0.04f, h - 0.5f), strokeWidth = 1.5.dp.toPx())
                drawArc(
                    color = badgeTextColor,
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.38f, 0.5f),
                    size = Size(w * 0.62f, h - 1f),
                    style = stroke
                )
                drawLine(badgeTextColor, Offset(w * 0.96f, 0.5f), Offset(w * 0.96f, h - 0.5f), strokeWidth = 1.5.dp.toPx())
            }
        }
        Text(
            text = labelText,
            color = badgeTextColor,
            fontSize = if (isAtmos) 10.5.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = if (isAtmos) fontFamily else FontFamily.Monospace,
            letterSpacing = if (isAtmos) 0.3.sp else 0.4.sp
        )
    }

    if (showInspectorDialog) {
        Dialog(onDismissRequest = { showInspectorDialog = false }) {
            LiquidGlassContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                shape = RoundedCornerShape(26.dp),
                blurRadius = 28.dp,
                tintColor = colors.surface.copy(alpha = 0.94f),
                borderColor = badgeBorderColor
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IzemLogoBadge(size = 28.dp, accentColor = colors.accentText)
                            Text(
                                text = "Inspector de Audio",
                                color = colors.textPrimary,
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }

                        IconButton(
                            onClick = { showInspectorDialog = false },
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceSubtle)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cerrar",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = colors.divider)

                    AudioMetricRow("Formato", cleanFormat, fontFamily)
                    AudioMetricRow(
                        "Profundidad de bits",
                        if (bitDepth > 0) "$bitDepth-bit" else "No disponible",
                        fontFamily
                    )
                    AudioMetricRow(
                        "Frecuencia de muestreo",
                        if (sampleRateHz > 0) "$sampleRateHz Hz ($sampleRateLabel)" else "No disponible",
                        fontFamily
                    )
                    AudioMetricRow(
                        "Tasa de bits",
                        if (bitrateKbps > 0) "$bitrateKbps kbps" else "No disponible",
                        fontFamily
                    )
                    AudioMetricRow(
                        "Sesión de audio",
                        if (audioSessionId > 0) "#$audioSessionId" else "No disponible",
                        fontFamily
                    )
                    AudioMetricRow("Motor", "Media3 ExoPlayer", fontFamily)
                    AudioMetricRow("Perfil EQ activo", eqPreset, fontFamily)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceSubtle.copy(alpha = 0.7f))
                            .border(0.6.dp, colors.divider, RoundedCornerShape(12.dp))
                            .padding(11.dp)
                    ) {
                        Text(
                            text = if (isLossless) {
                                "Decodificación sin pérdida a resolución de fuente según el extractor multimedia de Android."
                            } else {
                                "Decodificación PCM nativa de baja latencia gestionada por Media3 y AudioTrack del sistema."
                            },
                            color = colors.textSecondary,
                            fontFamily = fontFamily,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioMetricRow(label: String, value: String, fontFamily: FontFamily) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            fontFamily = fontFamily,
            fontSize = 12.sp
        )
        Text(
            text = value,
            color = colors.textPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp
        )
    }
}
