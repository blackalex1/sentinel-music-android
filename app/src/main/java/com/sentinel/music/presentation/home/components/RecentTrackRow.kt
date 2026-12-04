package com.sentinel.music.presentation.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.presentation.components.DownloadStatusIndicator
import com.sentinel.music.presentation.components.media.TrackCover
import com.sentinel.music.presentation.components.track.TrackActionDropdown

private val RECENT_ROW_ACTIVE_BG = Color(0x228A2BE2)
private val RECENT_ROW_ACTIVE_SHAPE = RoundedCornerShape(12.dp)
private val RECENT_ROW_ACTIVE_TITLE_COLOR = Color(0xFFBB86FC)

/**
 * Строка отображения недавнего трека на главном экране.
 */
@Composable
fun RecentTrackRow(
    track: TrackDto,
    isPlayingCurrent: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    serverUrl: String,
    token: String,
    onClick: () -> Unit,
    onLikeClick: () -> Unit,
    onPlayNextClick: ((TrackDto) -> Unit)? = null,
    onAddToPlaylistClick: ((TrackDto) -> Unit)? = null,
    onReplaceTrackClick: ((TrackDto) -> Unit)? = null,
    onDownloadTrack: ((TrackDto) -> Unit)? = null,
    onDeleteDownloadedTrack: ((TrackDto) -> Unit)? = null,
    onDeleteFromServerClick: ((TrackDto) -> Unit)? = null,
    onRefreshMetadataClick: ((TrackDto) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isPlayingCurrent) {
                    Modifier.background(RECENT_ROW_ACTIVE_BG, RECENT_ROW_ACTIVE_SHAPE)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackCover(
            trackId = track.id,
            serverUrl = serverUrl,
            token = token,
            size = 48.dp,
            shapeRadius = 8.dp
        )

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = track.safeTitle,
                    color = if (isPlayingCurrent) RECENT_ROW_ACTIVE_TITLE_COLOR else Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.safeArtist,
                        color = Color.Gray,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.safeAudioFormat.equals("flac", ignoreCase = true)) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "FLAC",
                            fontSize = 10.sp,
                            color = Color(0xFF1DB954),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (isDownloaded || isDownloading) {
                        Spacer(Modifier.width(6.dp))
                        DownloadStatusIndicator(
                            isDownloaded = isDownloaded,
                            isDownloading = isDownloading,
                            showText = true
                        )
                    }
                }
            }

            // Кнопка Лайка
            IconButton(onClick = onLikeClick) {
                Icon(
                    imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Лайк",
                    tint = if (track.isLiked) Color(0xFFFF3366) else Color.Gray,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Контекстное меню действий (Играть следующим / Добавить в плейлист / Заменить трек / Скачать в кеш / Удалить с сервера)
            TrackActionDropdown(
                track = track,
                isDownloaded = isDownloaded,
                onPlayNextClick = onPlayNextClick,
                onAddToPlaylistClick = onAddToPlaylistClick,
                onReplaceTrackClick = onReplaceTrackClick,
                onDownloadTrack = onDownloadTrack,
                onDeleteDownloadedTrack = onDeleteDownloadedTrack,
                onDeleteFromServerClick = onDeleteFromServerClick,
                onRefreshMetadataClick = onRefreshMetadataClick
            )
    }
}
