package com.sentinel.music.presentation.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.presentation.components.media.LocalDeferUncachedCovers
import com.sentinel.music.presentation.components.media.rememberIsFastScrolling
import com.sentinel.music.presentation.home.components.MoodCollectionsSection
import com.sentinel.music.presentation.home.components.RecentTrackRow
import com.sentinel.music.presentation.home.models.DEFAULT_HOME_MOODS
import com.sentinel.music.presentation.main.MoodCountsSummary

private val HOME_DIVIDER_COLOR = Color(0xFF1F1F1F)

// Экспорт для обратной совместимости
typealias HomeMoodItem = com.sentinel.music.presentation.home.models.HomeMoodItem
val HOME_MOODS = DEFAULT_HOME_MOODS

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentTracks: List<TrackDto>,
    moodCounts: MoodCountsSummary = MoodCountsSummary(),
    totalServerTracksCount: Int = 0,
    currentTrack: TrackDto?,
    serverUrl: String,
    token: String,
    downloadedTrackIds: Set<Int> = emptySet(),
    downloadingTrackIds: Set<Int> = emptySet(),
    isRefreshing: Boolean = false,
    isLoadingMoreRecents: Boolean = false,
    hasMoreRecents: Boolean = false,
    onRefresh: () -> Unit = {},
    onLoadMoreRecents: () -> Unit = {},
    onViewAllTracksClick: () -> Unit = {},
    onTrackClick: (TrackDto, List<TrackDto>) -> Unit,
    onStartStreamClick: () -> Unit = {},
    onMoodClick: (String) -> Unit = {},
    onPlayMoodMix: (String) -> Unit = {},
    onLikeTrack: (TrackDto) -> Unit,
    onPlayNextClick: ((TrackDto) -> Unit)? = null,
    onAddToPlaylistClick: ((TrackDto) -> Unit)? = null,
    onReplaceTrackClick: ((TrackDto) -> Unit)? = null,
    onDownloadTrack: ((TrackDto) -> Unit)? = null,
    onDeleteDownloadedTrack: ((TrackDto) -> Unit)? = null,
    onDeleteFromServerClick: ((TrackDto) -> Unit)? = null,
    onRefreshMetadataClick: ((TrackDto) -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val isFastScrolling by rememberIsFastScrolling(listState)

    // Дозагрузка с сервера активна только при нестандартной сортировке или фоллбэке, без чтения layoutInfo каждый кадр
    LaunchedEffect(listState, recentTracks.size, hasMoreRecents, isLoadingMoreRecents) {
        if (!hasMoreRecents || isLoadingMoreRecents) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .collect { firstIdx ->
                if (recentTracks.isNotEmpty() && firstIdx + 18 >= recentTracks.size) {
                    onLoadMoreRecents()
                }
            }
    }

    val totalDisplayCount = maxOf(totalServerTracksCount, recentTracks.size)

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        CompositionLocalProvider(LocalDeferUncachedCovers provides isFastScrolling) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = 100.dp, top = 8.dp)
            ) {
                // Секция коллекций настроений
                item(key = "home_moods", contentType = "moods") {
                    MoodCollectionsSection(
                        moodCounts = moodCounts,
                        onMoodClick = onMoodClick,
                        onPlayMoodMix = onPlayMoodMix
                    )
                }

                // Заголовок "Недавно добавленные" и ссылка на всю фонотеку
                item(key = "home_recents_header", contentType = "header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Недавно добавленные",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        if (totalDisplayCount > 0) {
                            Text(
                                text = "Все треки ($totalDisplayCount) →",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFBB86FC),
                                modifier = Modifier
                                    .clickable(onClick = onViewAllTracksClick)
                                    .padding(vertical = 4.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }

                if (recentTracks.isEmpty()) {
                    item(key = "home_loading_placeholder", contentType = "status") {
                        Text(
                            text = "Загрузка фонотеки...",
                            color = Color.Gray,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        items = recentTracks,
                        key = { _, track -> track.id },
                        contentType = { _, _ -> "track" }
                    ) { index, track ->
                        RecentTrackRow(
                            track = track,
                            isPlayingCurrent = currentTrack?.id == track.id,
                            isDownloaded = downloadedTrackIds.contains(track.id),
                            isDownloading = downloadingTrackIds.contains(track.id),
                            serverUrl = serverUrl,
                            token = token,
                            onClick = {
                                val upcoming = if (index + 1 < recentTracks.size) {
                                    recentTracks.subList(index + 1, recentTracks.size)
                                } else emptyList()
                                onTrackClick(track, upcoming)
                            },
                            onLikeClick = { onLikeTrack(track) },
                            onPlayNextClick = onPlayNextClick,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onReplaceTrackClick = onReplaceTrackClick,
                            onDownloadTrack = onDownloadTrack,
                            onDeleteDownloadedTrack = onDeleteDownloadedTrack,
                            onDeleteFromServerClick = onDeleteFromServerClick,
                            onRefreshMetadataClick = onRefreshMetadataClick
                        )
                        HorizontalDivider(color = HOME_DIVIDER_COLOR)
                    }

                    if (isLoadingMoreRecents) {
                        item(key = "home_recents_loading_more", contentType = "footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF8A2BE2)
                                )
                            }
                        }
                    } else if (!hasMoreRecents && recentTracks.size > 30) {
                        item(key = "home_recents_end", contentType = "footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Показаны все треки (${recentTracks.size})",
                                    color = Color.Gray,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
