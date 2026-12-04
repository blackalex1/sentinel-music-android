package com.sentinel.music.presentation.components.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.sentinel.music.data.model.PartyInfoDto
import com.sentinel.music.data.model.RemoteDeviceDto

@Composable
fun DevicesDialog(
    availableDevices: List<RemoteDeviceDto>,
    activeDevice: RemoteDeviceDto?,
    partyInfo: PartyInfoDto? = null,
    onSelectDevice: (RemoteDeviceDto?) -> Unit,
    onCreateParty: () -> Unit = {},
    onJoinParty: () -> Unit = {},
    onLeaveParty: () -> Unit = {},
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF1E1A26),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Заголовок
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF8A2BE2).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cast,
                                contentDescription = null,
                                tint = Color(0xFFBB86FC),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "SENTINEL CONNECT",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFBB86FC),
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Устройства воспроизведения",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Закрыть",
                            tint = Color.Gray
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Этот телефон (Локальное воспроизведение)
                    item {
                        val isCurrentPhone = activeDevice == null
                        DeviceItemRow(
                            name = "Этот телефон",
                            description = if (isCurrentPhone) "Локальное воспроизведение" else "Воспроизведение через динамик/наушники",
                            icon = Icons.Filled.Smartphone,
                            isSelected = isCurrentPhone,
                            onClick = {
                                onSelectDevice(null)
                                onDismiss()
                            }
                        )
                    }

                    // 2. Список удаленных устройств (ПК, браузеры)
                    itemsIndexed(availableDevices, key = { index, dev -> "${dev.id}_$index" }) { _, dev ->
                        val isSelected = activeDevice?.id == dev.id
                        val desc = if (dev.isPlaying && dev.currentTrack != null) {
                            "Сейчас играет: ${dev.currentTrack.artist} - ${dev.currentTrack.title}"
                        } else {
                            "В сети • Доступно для подключения"
                        }

                        DeviceItemRow(
                            name = dev.name,
                            description = desc,
                            icon = Icons.Filled.Computer,
                            isSelected = isSelected,
                            isOnline = true,
                            onClick = {
                                onSelectDevice(dev)
                                onDismiss()
                            }
                        )
                    }

                    // 3. Party Mode (Совместное прослушивание)
                    item {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF231D30),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3E2D59))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Groups,
                                        contentDescription = null,
                                        tint = Color(0xFFBB86FC),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Party Mode",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    if (partyInfo != null) {
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            text = "${partyInfo.safeMembers.size} уч.",
                                            fontSize = 11.sp,
                                            color = Color(0xFF1DB954),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                if (partyInfo != null) {
                                    val trackLine = partyInfo.currentTrack?.let { "${it.safeArtist} — ${it.safeTitle}" } ?: "Нет трека"
                                    Text(
                                        text = "${partyInfo.name} • $trackLine",
                                        fontSize = 12.sp,
                                        color = Color.LightGray,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = onJoinParty,
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(vertical = 6.dp)
                                        ) {
                                            Text("Синхр.", fontSize = 12.sp)
                                        }
                                        Button(
                                            onClick = onLeaveParty,
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFCF6679)),
                                            contentPadding = PaddingValues(vertical = 6.dp)
                                        ) {
                                            Text("Выйти", fontSize = 12.sp, color = Color.Black)
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Слушайте треки синхронно с другими вашими устройствами.",
                                        fontSize = 12.sp,
                                        color = Color.Gray
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = onCreateParty,
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF8A2BE2))
                                        ) {
                                            Text("Создать", fontSize = 12.sp, color = Color.White)
                                        }
                                        OutlinedButton(
                                            onClick = onJoinParty,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Войти", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Подсказка, если ПК не обнаружен
                    if (availableDevices.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF16121D)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Computer,
                                        contentDescription = null,
                                        tint = Color.Gray,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "Откройте Sentinel Music на компьютере или в браузере, чтобы управлять воспроизведением с телефона.",
                                        fontSize = 12.sp,
                                        color = Color.LightGray,
                                        lineHeight = 16.sp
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

@Composable
private fun DeviceItemRow(
    name: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    isOnline: Boolean = true,
    onClick: () -> Unit
) {
    val borderColor = if (isSelected) Color(0xFF1DB954) else Color(0xFF2C2638)
    val bgColor = if (isSelected) Color(0x1A1DB954) else Color(0xFF241F30)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onClick() },
        color = bgColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) Color(0xFF1DB954).copy(alpha = 0.2f) else Color(0xFF332B45)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) Color(0xFF1DB954) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        fontSize = 15.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color(0xFF1DB954) else Color.White
                    )
                    if (isOnline) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1DB954))
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    fontSize = 11.sp,
                    color = if (isSelected) Color.White.copy(alpha = 0.8f) else Color.Gray,
                    maxLines = 1
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Активно",
                    tint = Color(0xFF1DB954),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

