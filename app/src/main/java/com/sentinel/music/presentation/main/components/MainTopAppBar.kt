package com.sentinel.music.presentation.main.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.presentation.navigation.MainTab
import com.sentinel.music.ui.theme.SentinelTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTopAppBar(
    selectedTab: MainTab,
    isSearchVisible: Boolean,
    isSearchActive: Boolean,
    isQueueAvailable: Boolean,
    activeDevice: RemoteDeviceDto?,
    isPcOnline: Boolean,
    onSearchClick: () -> Unit,
    onQueueClick: () -> Unit,
    onCastClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    Column(modifier = modifier) {
        TopAppBar(
            title = {
                Text(
                    text = selectedTab.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = c.textPrimary
                )
            },
            actions = {
                // Кнопка поиска
                IconButton(onClick = onSearchClick) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Поиск",
                        tint = if ((isSearchVisible || isSearchActive) && selectedTab == MainTab.TRACKS) {
                            c.primarySoft
                        } else {
                            c.textSecondary
                        }
                    )
                }

                // Кнопка открытия текущей очереди треков
                if (isQueueAvailable) {
                    IconButton(onClick = onQueueClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "Очередь воспроизведения",
                            tint = c.primarySoft
                        )
                    }
                }

                // Трансляция на ПК (Sentinel Connect)
                IconButton(onClick = onCastClick) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = Icons.Filled.Cast,
                            contentDescription = "Трансляция на ПК",
                            tint = if (activeDevice != null) {
                                c.accentGreen
                            } else if (isPcOnline) {
                                c.primarySoft
                            } else {
                                c.textMuted
                            }
                        )
                        if (isPcOnline) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(c.accentGreen)
                            )
                        }
                    }
                }

                // Настройки приложения
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Настройки",
                        tint = if (selectedTab == MainTab.SETTINGS) c.primarySoft else c.textSecondary
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = c.bgChrome)
        )
        HorizontalDivider(color = c.borderSubtle, thickness = 1.dp)
    }
}
