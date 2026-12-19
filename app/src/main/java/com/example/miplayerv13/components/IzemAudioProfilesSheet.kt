package com.example.miplayerv13.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miplayerv13.audio.AudioOutputRoute
import com.example.miplayerv13.audio.IzemSoundProfile
import com.example.miplayerv13.audio.IzemSoundProfileCatalog
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme

private fun routeIcon(route: AudioOutputRoute): ImageVector = when (route) {
    AudioOutputRoute.SPEAKER -> Icons.Rounded.Speaker
    AudioOutputRoute.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
}

@Composable
fun IzemAudioProfilesSheet(
    activeRoute: AudioOutputRoute,
    activeProfileId: String,
    autoProfileEnabled: Boolean,
    customProfiles: List<IzemSoundProfile>,
    routeAssignedProfiles: Map<AudioOutputRoute, String>,
    sfProFont: FontFamily,
    onToggleAutoProfile: (Boolean) -> Unit,
    onApplyProfile: (IzemSoundProfile) -> Unit,
    onAssignRouteProfile: (AudioOutputRoute, String) -> Unit,
    onSaveCurrentAsProfile: (String) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = IzemTheme.colors
    val allProfiles = remember(customProfiles) {
        IzemSoundProfileCatalog.builtInProfiles + customProfiles
    }
    var newProfileName by remember { mutableStateOf("") }
    var showCreateBox by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        val sheetShape = ContinuousSquircle(28.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .shadow(26.dp, sheetShape, spotColor = Color.Black.copy(alpha = 0.50f))
                .clip(sheetShape)
                .background(colors.surface)
                .border(0.9.dp, colors.oakBorder, sheetShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Perfiles de Audio",
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = routeIcon(activeRoute),
                            contentDescription = null,
                            tint = colors.accentText,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Salida detectada: ${activeRoute.label}",
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Cerrar perfiles", tint = colors.textPrimary)
                }
            }

            // Switch Auto-EQ por dispositivo
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousSquircle(16.dp))
                    .background(colors.surfaceElevated)
                    .border(0.75.dp, colors.divider, ContinuousSquircle(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Auto-EQ por dispositivo",
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Cambia EQ, calidez y ReplayGain al conectar auriculares o BT",
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = autoProfileEnabled,
                    onCheckedChange = onToggleAutoProfile,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.surface,
                        checkedTrackColor = colors.accentText
                    )
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Asignación por ruta (Altavoz / Cable / Bluetooth)
                if (autoProfileEnabled) {
                    item(key = "route_mappings") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(16.dp))
                                .background(colors.background.copy(alpha = 0.55f))
                                .border(0.75.dp, colors.divider, ContinuousSquircle(16.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Perfil asignado a cada salida",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                            AudioOutputRoute.entries.forEach { route ->
                                val assignedId = routeAssignedProfiles[route]
                                    ?: IzemSoundProfileCatalog.defaultProfileIdForRoute(route)
                                val isCurrentRoute = route == activeRoute
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            routeIcon(route),
                                            contentDescription = null,
                                            tint = if (isCurrentRoute) colors.accentText else colors.textSecondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (isCurrentRoute) "${route.label} (activa)" else route.label,
                                            color = if (isCurrentRoute) colors.accentText else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (isCurrentRoute) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(allProfiles, key = { "${route.id}_${it.id}" }) { prof ->
                                            val chosen = assignedId == prof.id
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (chosen) colors.oakLight else colors.surface
                                                    )
                                                    .border(
                                                        0.75.dp,
                                                        if (chosen) colors.oakBorder else colors.divider,
                                                        CircleShape
                                                    )
                                                    .clickable { onAssignRouteProfile(route, prof.id) }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = prof.name,
                                                    color = if (chosen) Color(0xFF1A1713) else colors.textSecondary,
                                                    fontFamily = sfProFont,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Lista de perfiles
                items(allProfiles, key = { "prof_${it.id}" }) { profile ->
                    val isActive = profile.id == activeProfileId
                    val eqTag = if (profile.eqEnabled) "EQ ${profile.eqPresetName}" else "Directo (Sin EQ)"
                    val rgTag = "RG: ${profile.replayGainMode.name.lowercase().replaceFirstChar { c -> c.uppercase() }}"
                    val warmthTag = if (profile.vinylWarmth) " · Cálido" else ""
                    val cfTag = if (profile.crossfadeSec > 0) " · CF ${profile.crossfadeSec}s" else ""

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(16.dp))
                            .background(
                                if (isActive) colors.oakLight.copy(alpha = if (colors.isDark) 0.24f else 0.42f)
                                else colors.surfaceElevated
                            )
                            .border(
                                width = if (isActive) 1.2.dp else 0.75.dp,
                                color = if (isActive) colors.accentText else colors.divider,
                                shape = ContinuousSquircle(16.dp)
                            )
                            .clickable { onApplyProfile(profile) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isActive) colors.accentText else colors.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (profile.id) {
                                    "hifi_pure" -> Icons.Rounded.GraphicEq
                                    "bt_punch" -> Icons.Rounded.BluetoothAudio
                                    "speaker_clear" -> Icons.Rounded.Speaker
                                    "night_vinyl" -> Icons.Rounded.Bedtime
                                    else -> if (profile.isCustom) Icons.Rounded.Tune else Icons.Rounded.Equalizer
                                },
                                contentDescription = null,
                                tint = if (isActive) colors.surface else colors.textPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.name,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (profile.isCustom) {
                                    Text(
                                        text = "Tuyo",
                                        color = colors.accentText,
                                        fontFamily = sfProFont,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(colors.accentText.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = profile.subtitle,
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$eqTag · $rgTag$warmthTag$cfTag",
                                color = colors.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }

                        if (profile.isCustom) {
                            IconButton(
                                onClick = { onDeleteCustomProfile(profile.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Borrar perfil",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else if (isActive) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Activo",
                                tint = colors.accentText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Guardar ajuste actual como perfil
                item(key = "create_custom_profile") {
                    HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 2.dp))
                    if (!showCreateBox) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(14.dp))
                                .background(colors.surfaceElevated)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                                .clickable { showCreateBox = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = colors.accentText, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Guardar ajuste actual como perfil",
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newProfileName,
                                onValueChange = { newProfileName = it.take(28) },
                                placeholder = { Text("Ej: Mis AirPods, Estudio Sony...", color = colors.textMuted, fontSize = 13.sp) },
                                singleLine = true,
                                shape = ContinuousSquircle(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.textPrimary,
                                    unfocusedTextColor = colors.textPrimary,
                                    focusedBorderColor = colors.accentText,
                                    unfocusedBorderColor = colors.divider
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated)
                                        .clickable {
                                            newProfileName = ""
                                            showCreateBox = false
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Cancelar", color = colors.textSecondary, fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(colors.oakLight)
                                        .clickable {
                                            val clean = newProfileName.trim()
                                            if (clean.isNotEmpty()) {
                                                onSaveCurrentAsProfile(clean)
                                                newProfileName = ""
                                                showCreateBox = false
                                            }
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Guardar perfil", color = Color(0xFF1A1713), fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
