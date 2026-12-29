package com.sentinel.music.presentation.main.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.presentation.home.HomeScreen
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.MainViewModel
import com.sentinel.music.presentation.navigation.MainTab
import com.sentinel.music.presentation.playlists.PlaylistsScreen
import com.sentinel.music.presentation.settings.SettingsScreen
import com.sentinel.music.presentation.stream.StreamScreen
import com.sentinel.music.presentation.tracks.TracksScreen

@Composable
fun MainTabContent(
    state: MainUiState,
    viewModel: MainViewModel,
    sessionManager: SessionManager,
    serverUrl: String,
    token: String,
    api: MusicApiService,
    offlineManager: OfflineManager,
    isSearchVisible: Boolean,
    onCloseSearch: () -> Unit,
    onHideSearch: () -> Unit,
    onOpenLyrics: () -> Unit,
    onSelectTrackForPlaylist: (TrackDto) -> Unit,
    onSelectTrackForReplace: (TrackDto) -> Unit,
    onSelectTrackForDelete: (TrackDto) -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAdmin = state.isCurrentUserAdmin
    val replaceAction: ((TrackDto) -> Unit)? = if (isAdmin) onSelectTrackForReplace else null
    val deleteFromServerAction: ((TrackDto) -> Unit)? = if (isAdmin) onSelectTrackForDelete else null

    val refreshMetaAction = remember(viewModel, context) {
        { track: TrackDto ->
            viewModel.refreshTrackMetadata(track.id) { _, msg ->
                msg?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            }
        }
    }
    val onRefreshLibrary = remember(viewModel) { { viewModel.loadInitialData() } }
    val onLoadMoreRecents = remember(viewModel) { { viewModel.loadMoreRecentTracks() } }
    val onViewAllTracks = remember(viewModel) { { viewModel.setTab(MainTab.TRACKS) } }
    val onTrackClick = remember(viewModel) { { track: TrackDto, queue: List<TrackDto> -> viewModel.playTrack(track, queue) } }
    val onLikeTrack = remember(viewModel) { { track: TrackDto -> viewModel.toggleLike(track) } }
    val onPlayNextAction = remember(viewModel, context) {
        { track: TrackDto ->
            viewModel.playTrackNext(track)
            Toast.makeText(context, "«${track.title}» будет воспроизведен следующим", Toast.LENGTH_SHORT).show()
        }
    }
    val onDownloadTrackAction = remember(viewModel) { { track: TrackDto -> viewModel.downloadTrack(track) } }
    val onDeleteDownloadedAction = remember(viewModel) { { track: TrackDto -> viewModel.deleteDownloadedTrack(track) } }

    val saveableStateHolder = rememberSaveableStateHolder()
    val errorBannerMessage = state.errorMessage?.takeIf { it.isNotBlank() && state.selectedTab != MainTab.SETTINGS }

    Column(modifier = modifier.fillMaxSize()) {
        if (errorBannerMessage != null) {
            ConnectionErrorBanner(
                message = errorBannerMessage,
                serverUrl = serverUrl,
                onRetry = { viewModel.retryConnection() },
                onChangeServer = onLogout,
                onDismiss = { viewModel.dismissError() }
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        saveableStateHolder.SaveableStateProvider(state.selectedTab) {
        when (state.selectedTab) {
            MainTab.HOME -> {
                HomeScreen(
                    recentTracks = state.recentTracks,
                    moodCounts = state.moodCounts,
                    totalServerTracksCount = state.totalServerTracksCount,
                    currentTrack = state.currentTrack,
                    serverUrl = serverUrl,
                    token = token,
                    downloadedTrackIds = state.downloadedTrackIds,
                    downloadingTrackIds = state.downloadingTrackIds,
                    isRefreshing = state.isLoadingTracks,
                    isLoadingMoreRecents = state.isLoadingMoreRecents,
                    hasMoreRecents = state.hasMoreRecents,
                    onRefresh = onRefreshLibrary,
                    onLoadMoreRecents = onLoadMoreRecents,
                    onViewAllTracksClick = onViewAllTracks,
                    onTrackClick = onTrackClick,
                    onStartStreamClick = {
                        viewModel.startStream()
                        viewModel.setTab(MainTab.STREAM)
                    },
                    onMoodClick = { moodKey -> viewModel.selectMoodInLibrary(moodKey) },
                    onPlayMoodMix = { moodKey -> viewModel.playMoodMix(moodKey) },
                    onLikeTrack = onLikeTrack,
                    onPlayNextClick = onPlayNextAction,
                    onAddToPlaylistClick = onSelectTrackForPlaylist,
                    onReplaceTrackClick = replaceAction,
                    onDownloadTrack = onDownloadTrackAction,
                    onDeleteDownloadedTrack = onDeleteDownloadedAction,
                    onDeleteFromServerClick = deleteFromServerAction,
                    onRefreshMetadataClick = refreshMetaAction
                )
            }
            MainTab.STREAM -> {
                StreamScreen(
                    currentTrack = state.currentTrack,
                    isPlaying = state.isPlaying,
                    isLiked = state.isLiked,
                    isDisliked = state.isDisliked,
                    selectedMood = state.selectedMood,
                    selectedDiscoveryRatio = state.selectedDiscoveryRatio,
                    serverUrl = serverUrl,
                    token = token,
                    isStreamActive = state.isStreamActive,
                    onStartStream = { viewModel.startStream() },
                    onMoodSelected = { mood -> viewModel.setMood(mood) },
                    onDiscoveryRatioSelected = { ratio -> viewModel.setDiscoveryRatio(ratio) },
                    onPlayPause = { viewModel.playPause() },
                    onNextStreamTrack = { viewModel.playNext() },
                    onLike = { viewModel.toggleLike() },
                    onDislike = { viewModel.toggleDislike() },
                    onOpenLyricsClick = onOpenLyrics
                )
            }
            MainTab.TRACKS -> {
                TracksScreen(
                    tracks = state.tracks,
                    currentTrack = state.currentTrack,
                    isPlaying = state.isPlaying,
                    serverUrl = serverUrl,
                    token = token,
                    offlineManager = offlineManager,
                    downloadedTrackIds = state.downloadedTrackIds,
                    downloadingTrackIds = state.downloadingTrackIds,
                    initialFilter = state.trackFilter,
                    selectedSortOrder = state.trackSortOrder,
                    onSortOrderSelected = { viewModel.setSortOrder(it) },
                    isSearchVisible = isSearchVisible,
                    onCloseSearch = onCloseSearch,
                    onHideSearch = onHideSearch,
                    searchQuery = state.trackSearchQuery,
                    searchTab = state.searchTab,
                    searchResults = state.searchResults,
                    isSearching = state.isSearching,
                    newCandidates = state.newCandidateResults,
                    isSearchingNewCandidates = state.isSearchingNewCandidates,
                    isLoadingTracks = state.isLoadingTracks,
                    downloadingCandidateIds = state.downloadingCandidateIds,
                    downloadedCandidateIds = state.downloadedCandidateIds,
                    canDownloadCandidates = isAdmin,
                    onRefresh = onRefreshLibrary,
                    onSearchQueryChange = { viewModel.setSearchQuery(it) },
                    onSearchTabChange = { viewModel.setSearchTab(it) },
                    onTrackClick = onTrackClick,
                    onLikeTrack = onLikeTrack,
                    onPlayNextClick = onPlayNextAction,
                    onAddToPlaylistClick = onSelectTrackForPlaylist,
                    onReplaceTrackClick = replaceAction,
                    onDownloadTrack = onDownloadTrackAction,
                    onDeleteDownloadedTrack = onDeleteDownloadedAction,
                    onDeleteFromServerClick = deleteFromServerAction,
                    onRefreshMetadataClick = refreshMetaAction,
                    onDownloadCandidate = { candidate, onComplete ->
                        viewModel.downloadNewCandidate(candidate) { success, message ->
                            onComplete(success, message)
                        }
                    },
                    onPreviewCandidate = { candidate ->
                        viewModel.playCandidatePreview(candidate)
                    }
                )
            }
            MainTab.PLAYLISTS -> {
                PlaylistsScreen(
                    playlists = state.playlists,
                    smartPlaylists = state.smartPlaylists,
                    selectedPlaylistDetails = state.selectedPlaylistDetails,
                    isLoading = state.isLoadingPlaylists,
                    errorMessage = state.playlistsError,
                    serverUrl = serverUrl,
                    token = token,
                    downloadedTrackIds = state.downloadedTrackIds,
                    downloadingTrackIds = state.downloadingTrackIds,
                    onLoadPlaylists = { viewModel.loadPlaylists() },
                    onOpenPlaylist = { viewModel.openPlaylist(it.id) },
                    onOpenSmartPlaylist = { viewModel.openSmartPlaylist(it) },
                    onBackFromPlaylist = { viewModel.closePlaylistDetails() },
                    onCreatePlaylist = { title, onComplete -> viewModel.createPlaylist(title, onComplete) },
                    onRenamePlaylist = { plId, newTitle, onComplete -> viewModel.renamePlaylist(plId, newTitle, onComplete) },
                    onDeletePlaylist = { pl ->
                        viewModel.deletePlaylist(pl.id) { _, msg ->
                            msg?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    onRemoveTrackFromPlaylist = { plId, trackId ->
                        viewModel.removeTrackFromPlaylist(plId, trackId) { _, msg ->
                            msg?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    onTrackClick = onTrackClick,
                    currentTrack = state.currentTrack,
                    onPlayNextClick = onPlayNextAction,
                    onAddToPlaylistClick = onSelectTrackForPlaylist,
                    onReplaceTrackClick = replaceAction,
                    onDownloadTrack = onDownloadTrackAction,
                    onDownloadPlaylistTracks = { batchTracks -> viewModel.downloadTracksBatch(batchTracks) },
                    onDeleteDownloadedTrack = onDeleteDownloadedAction,
                    onDeleteFromServerClick = deleteFromServerAction,
                    onRefreshMetadataClick = refreshMetaAction
                )
            }
            MainTab.SETTINGS -> {
                SettingsScreen(
                    viewModel = viewModel,
                    sessionManager = sessionManager,
                    onLogout = onLogout
                )
            }
        }
        }
        }
    }
}

@Composable
private fun ConnectionErrorBanner(
    message: String,
    serverUrl: String,
    onRetry: () -> Unit,
    onChangeServer: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = SentinelTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.bgCard,
        border = BorderStroke(1.dp, c.accentRose.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.WifiOff,
                    contentDescription = null,
                    tint = c.accentRose,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Нет связи с сервером",
                    color = c.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Скрыть",
                        tint = c.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (serverUrl.isNotBlank()) {
                Text(
                    text = serverUrl,
                    color = c.textMuted,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                color = c.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRetry,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.primary,
                        contentColor = c.textOnAccent
                    )
                ) {
                    Text("Повторить", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onChangeServer,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = c.textPrimary),
                    border = BorderStroke(1.dp, c.borderColor)
                ) {
                    Text("Сменить адрес", fontSize = 12.sp)
                }
            }
        }
    }
}
