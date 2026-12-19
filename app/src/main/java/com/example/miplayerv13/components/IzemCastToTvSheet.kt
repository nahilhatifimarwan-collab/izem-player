package com.example.miplayerv13.components

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme

private data class CastOutputDeviceItem(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isTvOrWireless: Boolean,
    val icon: ImageVector
)

private fun queryOutputDevices(context: Context): List<CastOutputDeviceItem> {
    return runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        devices.mapNotNull { info ->
            val (label, icon, isWirelessOrTv) = when (info.type) {
                AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC ->
                    Triple("HDMI / TV", Icons.Rounded.Tv, true)
                AudioDeviceInfo.TYPE_HDMI_EARC ->
                    Triple("HDMI eARC / TV", Icons.Rounded.Tv, true)
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO ->
                    Triple("Bluetooth", Icons.Rounded.BluetoothAudio, true)
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
                    Triple("USB DAC", Icons.Rounded.Usb, false)
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET ->
                    Triple("Auriculares", Icons.Rounded.Headphones, false)
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ->
                    Triple("Altavoz del dispositivo", Icons.Rounded.Speaker, false)
                else -> return@mapNotNull null
            }
            val prodName = info.productName?.toString()?.trim().orEmpty()
            CastOutputDeviceItem(
                id = info.id,
                name = if (prodName.isNotBlank() && !prodName.equals("SM-G", ignoreCase = true)) prodName else label,
                typeLabel = label,
                isTvOrWireless = isWirelessOrTv,
                icon = icon
            )
        }.distinctBy { "${it.typeLabel}|${it.name}" }
    }.getOrDefault(emptyList())
}

/**
 * Universal Cast to TV & Output Switcher sheet.
 * Works cleanly on standard Android AND Windows/Win.apk compatibility runtimes (zero GMS Cast SDK crash risk).
 */
@Composable
fun IzemCastToTvSheet(
    currentTrack: TrackEntity?,
    trackTitle: String,
    trackArtist: String,
    accentColor: Color,
    sfProFont: FontFamily,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = IzemTheme.colors
    var refreshTick by remember { mutableIntStateOf(0) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val devices = remember(refreshTick) { queryOutputDevices(context) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 420.dp)
                    .heightIn(max = 560.dp)
                    .clip(ContinuousSquircle(26.dp))
                    .background(colors.surface.copy(alpha = 0.97f))
                    .border(1.dp, colors.divider, ContinuousSquircle(26.dp))
                    .clickable(enabled = false) {}
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Cast, null, tint = colors.accentText, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(
                                text = "Enviar a TV y salidas",
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            )
                            Text(
                                text = trackTitle.ifBlank { "IZEM Hi-Fi" },
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = { refreshTick++ }) {
                        Icon(Icons.Rounded.Refresh, "Actualizar dispositivos", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Cerrar", tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                    }
                }

                // Primary action: Android Wireless Display / Cast Settings
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(16.dp))
                        .background(accentColor)
                        .clickable {
                            val opened = runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.isSuccess || runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.isSuccess
                            statusMessage = if (opened) {
                                "Abriendo pantalla inalámbrica / Cast del sistema..."
                            } else {
                                "Este entorno no dispone de menú Cast nativo. Usa 'Compartir pista' o conecta por HDMI/Bluetooth."
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Tv, null, tint = Color(0xFF140F0A), modifier = Modifier.size(22.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Conectar a TV (Cast / Miracast)",
                            color = Color(0xFF140F0A),
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Abre el selector de pantalla inalámbrica del sistema",
                            color = Color(0xFF2E2218),
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF140F0A))
                }

                // Secondary actions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ContinuousSquircle(14.dp))
                            .background(colors.surfaceElevated)
                            .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                            .clickable {
                                val opened = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }.isSuccess
                                } else false) || runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.isSuccess
                                if (!opened) {
                                    statusMessage = "No se pudo abrir el selector de salida de audio en este dispositivo."
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.SpeakerGroup, null, tint = colors.accentText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Salida audio",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ContinuousSquircle(14.dp))
                            .background(colors.surfaceElevated)
                            .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                            .clickable {
                                val uriStr = currentTrack?.uri
                                if (uriStr.isNullOrBlank()) {
                                    statusMessage = "Reproduce una pista local para enviarla a otra app de TV o DLNA."
                                } else {
                                    val opened = runCatching {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "audio/*"
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                                            putExtra(Intent.EXTRA_SUBJECT, "$trackTitle — $trackArtist")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(share, "Enviar a app de TV / DLNA")
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }.isSuccess
                                    if (!opened) {
                                        statusMessage = "No hay aplicaciones de TV o DLNA disponibles para recibir audio."
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Share, null, tint = colors.accentText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "App TV / DLNA",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage!!,
                        color = colors.accentText,
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(10.dp))
                            .background(accentColor.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                HorizontalDivider(color = colors.divider)

                Text(
                    text = "Salidas detectadas (${devices.size})",
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                if (devices.isEmpty()) {
                    Text(
                        text = "No se detectaron rutas de salida adicionales ahora mismo. Conecta tu TV, HDMI o Bluetooth y pulsa actualizar.",
                        color = colors.textMuted,
                        fontFamily = sfProFont,
                        fontSize = 12.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        devices.forEach { dev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(12.dp))
                                    .background(colors.surfaceElevated)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = dev.icon,
                                    contentDescription = null,
                                    tint = if (dev.isTvOrWireless) colors.accentText else colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.name,
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dev.typeLabel,
                                        color = colors.textMuted,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp
                                    )
                                }
                                if (dev.isTvOrWireless) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(accentColor.copy(alpha = 0.16f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "TV / Inal.",
                                            color = colors.accentText,
                                            fontFamily = sfProFont,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
