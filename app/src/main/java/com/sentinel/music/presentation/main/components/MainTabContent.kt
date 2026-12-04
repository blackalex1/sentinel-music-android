package com.sentinel.music.presentation.main.components

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

    Box(modifier = modifier.fillMaxSize()) {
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
