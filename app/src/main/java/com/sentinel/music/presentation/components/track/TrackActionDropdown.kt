package com.sentinel.music.presentation.components.track

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.ui.theme.SentinelTheme

/**
 * Переиспользуемое контекстное меню действий с треком (3 точки ⋮).
 * Содержит:
 * - Играть следующим
 * - Добавить в плейлист
 * - Не тот трек / Заменить (поиск альтернативных релизов/качества)
 * - Скачать в кеш / Удалить из кеша
 * - Удалить с сервера
 */
@Composable
fun TrackActionDropdown(
    track: TrackDto,
    isDownloaded: Boolean,
    onPlayNextClick: ((TrackDto) -> Unit)? = null,
    onAddToPlaylistClick: ((TrackDto) -> Unit)? = null,
    onReplaceTrackClick: ((TrackDto) -> Unit)? = null,
    onDownloadTrack: ((TrackDto) -> Unit)? = null,
    onDeleteDownloadedTrack: ((TrackDto) -> Unit)? = null,
    onDeleteFromServerClick: ((TrackDto) -> Unit)? = null,
    onRefreshMetadataClick: ((TrackDto) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val hasMenu = onPlayNextClick != null ||
            onAddToPlaylistClick != null ||
            onReplaceTrackClick != null ||
            onDownloadTrack != null ||
            onDeleteDownloadedTrack != null ||
            onDeleteFromServerClick != null ||
            onRefreshMetadataClick != null

    if (!hasMenu) return

    Box(modifier = modifier) {
        IconButton(onClick = { menuExpanded = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = "Опции трека",
                tint = SentinelTheme.colors.textMuted
            )
        }

        if (menuExpanded) {
            val colors = SentinelTheme.colors

            DropdownMenu(
                expanded = true,
                onDismissRequest = { menuExpanded = false },
                containerColor = colors.bgModal,
                border = BorderStroke(1.dp, colors.borderColor)
            ) {
            if (onPlayNextClick != null) {
                DropdownMenuItem(
                    text = { Text("Играть следующим", color = colors.textPrimary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null,
                            tint = colors.primarySoft
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onPlayNextClick(track)
                    }
                )
            }

            if (onAddToPlaylistClick != null) {
                DropdownMenuItem(
                    text = { Text("Добавить в плейлист", color = colors.textPrimary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = null,
                            tint = colors.textSecondary
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylistClick(track)
                    }
                )
            }

            if (onReplaceTrackClick != null) {
                DropdownMenuItem(
                    text = { Text("Не тот трек / Заменить", color = colors.textPrimary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.FindReplace,
                            contentDescription = null,
                            tint = colors.primarySoft
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onReplaceTrackClick(track)
                    }
                )
            }

            if (isDownloaded) {
                if (onDeleteDownloadedTrack != null) {
                    DropdownMenuItem(
                        text = { Text("Удалить из кеша", color = colors.accentRose) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = null,
                                tint = colors.accentRose
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDeleteDownloadedTrack(track)
                        }
                    )
                }
            } else {
                if (onDownloadTrack != null) {
                    DropdownMenuItem(
                        text = { Text("Скачать в кеш", color = colors.textPrimary) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.CloudDownload,
                                contentDescription = null,
                                tint = colors.accentGreen
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDownloadTrack(track)
                        }
                    )
                }
            }

            if (onRefreshMetadataClick != null && track.id > 0 && !track.isPreview) {
                DropdownMenuItem(
                    text = { Text("Обновить обложку и текст", color = colors.textPrimary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = colors.accentCyan
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onRefreshMetadataClick(track)
                    }
                )
            }

            if (onDeleteFromServerClick != null) {
                DropdownMenuItem(
                    text = { Text("Удалить с сервера", color = colors.accentRose) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            tint = colors.accentRose
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDeleteFromServerClick(track)
                    }
                )
            }
            }
        }
    }
}
