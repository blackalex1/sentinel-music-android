package com.sentinel.music.presentation.main.modules

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.model.PlaybackEventRequest
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.model.candidateToTrackDto
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.AudioCacheManager
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.PlaybackRepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Модуль управления воспроизведением, очередью, ползунком прогресса и MediaController
 */
class PlaybackModule(
    private val scope: CoroutineScope,
    private val api: MusicApiService,
    private val sessionManager: SessionManager,
    private val offlineManager: OfflineManager,
    private val lyricsRepository: LyricsRepository,
    private val remoteController: RemoteController,
    private val dspModule: DspModule,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val onSyncRemoteState: (RemoteDeviceDto?) -> Unit,
    private val onStreamNext: (String?, Float?) -> Unit,
    private val onRecordTrackPlayed: (TrackDto) -> Unit = {},
    private val onRecordSkippedArtist: (String?) -> Unit = {}
) {
    var mediaController: MediaController? = null
        private set

    private val _liveProgressMs = MutableStateFlow(uiStateFlow.value.currentProgressMs)
    val liveProgressMs: StateFlow<Long> = _liveProgressMs.asStateFlow()

    fun updateLiveProgress(positionMs: Long) {
        _liveProgressMs.value = positionMs.coerceAtLeast(0L)
    }

    private var progressJob: Job? = null
    private var preloadJob: Job? = null
    private var playbackGeneration: Long = 0L
    private var lastReportedGeneration: Long = -1L
    private var lastReportedTrackId: Int? = null

    private fun reportPlaybackTransition(prevTrack: TrackDto?, naturalCompletion: Boolean, explicitSkip: Boolean) {
        if (prevTrack == null || prevTrack.id <= 0 || prevTrack.isPreview) return
        if (lastReportedGeneration == playbackGeneration && lastReportedTrackId == prevTrack.id) return
        lastReportedGeneration = playbackGeneration
        lastReportedTrackId = prevTrack.id

        val state = uiStateFlow.value
        val posMs = if (state.activeDevice == null) {
            mediaController?.currentPosition ?: state.currentProgressMs
        } else {
            state.currentProgressMs
        }
        val durMs = state.durationMs.coerceAtLeast(1L)
        val isCompleted = naturalCompletion || posMs >= (durMs * 0.85).toLong()
        val isSkipped = explicitSkip && !isCompleted

        if (isSkipped) {
            onRecordSkippedArtist(prevTrack.artist)
        }
        val listenedSec = (posMs / 1000.0).coerceAtLeast(0.0)
        scope.launch(Dispatchers.IO) {
            runCatching {
                api.logPlaybackEvent(
                    PlaybackEventRequest(
                        trackId = prevTrack.id,
                        listenedDuration = listenedSec,
                        completed = isCompleted,
                        skipped = isSkipped
                    )
                )
            }
        }
    }

    companion object {
        private const val MAX_CONTROLLER_QUEUE_WINDOW = 50
    }

    private data class PendingPlayback(
        val track: TrackDto,
        val upcomingList: List<TrackDto>?,
        val startPositionMs: Long,
        val autoPlay: Boolean
    )

    private var pendingPlayback: PendingPlayback? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (uiStateFlow.value.activeDevice != null) return
            if (state == Player.STATE_ENDED) {
                val controller = mediaController
                if (controller == null || controller.currentMediaItem == null) return
                if (!controller.playWhenReady) return // Не переключать трек, если плеер на паузе или восстанавливает состояние
                if (controller.duration > 0 && controller.currentPosition < controller.duration - 2000L) {
                    return
                }

                if (uiStateFlow.value.repeatMode == PlaybackRepeatMode.ONE) {
                    reportPlaybackTransition(uiStateFlow.value.currentTrack, naturalCompletion = true, explicitSkip = false)
                    playbackGeneration++
                    mediaController?.seekTo(0)
                    mediaController?.play()
                } else {
                    reportPlaybackTransition(uiStateFlow.value.currentTrack, naturalCompletion = true, explicitSkip = false)
                    playNext()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (uiStateFlow.value.activeDevice != null) {
                // Если сейчас активно удаленное воспроизведение на ПК, изменения локального плеера игнорируются
                return
            }
            uiStateFlow.update { it.copy(isPlaying = isPlaying) }
            val current = uiStateFlow.value
            if (current.activeDevice == null && current.currentTrack != null) {
                broadcastCurrentLocalState(
                    isPlaying = isPlaying,
                    currentTrack = current.currentTrack,
                    positionMs = mediaController?.currentPosition ?: current.currentProgressMs,
                    durationMs = current.durationMs,
                    queue = current.queue,
                    force = true
                )
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (uiStateFlow.value.activeDevice != null) return
            val mode = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> PlaybackRepeatMode.ONE
                Player.REPEAT_MODE_ALL -> PlaybackRepeatMode.ALL
                else -> PlaybackRepeatMode.OFF
            }
            uiStateFlow.update { it.copy(repeatMode = mode) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            // Перемешивание управляется порядком очереди в Sentinel; локальный ExoPlayer shuffle остается выключенным.
            if (uiStateFlow.value.activeDevice != null) return
            if (shuffleModeEnabled) {
                mediaController?.shuffleModeEnabled = false
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (uiStateFlow.value.activeDevice != null) return
            val trackId = mediaItem?.mediaId?.toIntOrNull() ?: return
            val current = uiStateFlow.value
            val prevTrack = current.currentTrack
            if (prevTrack?.id == trackId) return

            val isAuto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            reportPlaybackTransition(prevTrack, naturalCompletion = isAuto, explicitSkip = !isAuto)
            playbackGeneration++

            val nextTrack = current.queue.find { it.id == trackId }
                ?: current.tracks.find { it.id == trackId }
                ?: current.recentTracks.find { it.id == trackId }
                ?: return

            onRecordTrackPlayed(nextTrack)
            val wasInQueue = current.queue.any { it.id == trackId }
            val updatedQueue = when {
                current.repeatMode == PlaybackRepeatMode.ALL -> {
                    val base = current.queue.filterNot { it.id == trackId || (prevTrack != null && it.id == prevTrack.id) }
                    if (prevTrack != null && prevTrack.id != trackId && prevTrack.id > 0) base + prevTrack else base
                }
                !wasInQueue && prevTrack != null && prevTrack.id != trackId -> {
                    listOf(prevTrack) + current.queue.filterNot { it.id == prevTrack.id || it.id == trackId }
                }
                else -> {
                    current.queue.filterNot { it.id == trackId }
                }
            }
            val nextDur = (nextTrack.duration * 1000).toLong().coerceAtLeast(1L)
            _liveProgressMs.value = 0L
            uiStateFlow.update {
                it.copy(
                    currentTrack = nextTrack,
                    durationMs = nextDur,
                    isLiked = nextTrack.isLiked,
                    isDisliked = nextTrack.isDisliked,
                    queue = updatedQueue,
                    lyrics = emptyList()
                )
            }

            // Постепенная дозагрузка окна MediaItem в ExoPlayer, если очередь > 50 треков
            mediaController?.let { mc ->
                val remainingInController = (mc.mediaItemCount - 1 - mc.currentMediaItemIndex).coerceAtLeast(0)
                if (remainingInController < 10 && updatedQueue.size > remainingInController) {
                    val existingIds = (mc.currentMediaItemIndex until mc.mediaItemCount)
                        .mapNotNull { idx -> mc.getMediaItemAt(idx).mediaId.toIntOrNull() }
                        .toSet()
                    val toAppend = updatedQueue
                        .filterNot { it.id in existingIds }
                        .take(MAX_CONTROLLER_QUEUE_WINDOW - remainingInController)
                    if (toAppend.isNotEmpty()) {
                        val token = sessionManager.token ?: ""
                        val serverUrl = sessionManager.serverUrl
                        mc.addMediaItems(toAppend.map { buildMediaItem(it, token, serverUrl) })
                    }
                }
            }

            if (current.activeDevice == null) {
                broadcastCurrentLocalState(
                    isPlaying = mediaController?.isPlaying == true,
                    currentTrack = nextTrack,
                    positionMs = 0L,
                    durationMs = nextDur,
                    queue = updatedQueue,
                    force = true
                )
            }

            dspModule.applyVolumeGain(nextTrack.gainDb)

            val token = sessionManager.token ?: ""
            if (uiStateFlow.value.isDownloadMode && !nextTrack.isPreview && nextTrack.id > 0) {
                scope.launch(Dispatchers.IO) {
                    offlineManager.downloadTrack(nextTrack, token)
                }
            }
            preloadNextTrackIfNeeded(updatedQueue.firstOrNull())

            scope.launch {
                val fetchedLyrics = lyricsRepository.getLyrics(nextTrack.id)
                if (uiStateFlow.value.currentTrack?.id == nextTrack.id) {
                    uiStateFlow.update { it.copy(lyrics = fetchedLyrics) }
                }
            }
        }
    }

    private fun applyPlaybackToController(
        controller: MediaController,
        mediaItems: List<MediaItem>,
        startPositionMs: Long,
        autoPlay: Boolean
    ) {
        try {
            controller.stop()
            controller.clearMediaItems()
            controller.setMediaItems(mediaItems, 0, startPositionMs)
            controller.repeatMode = when (uiStateFlow.value.repeatMode) {
                PlaybackRepeatMode.ONE -> Player.REPEAT_MODE_ONE
                PlaybackRepeatMode.ALL -> Player.REPEAT_MODE_ALL
                PlaybackRepeatMode.OFF -> Player.REPEAT_MODE_OFF
            }
            controller.shuffleModeEnabled = false
            controller.prepare()
            if (autoPlay) {
                controller.play()
            } else {
                controller.pause()
            }
        } catch (e: Exception) {
            android.util.Log.w("PlaybackModule", "Ошибка установки медиа-элементов: ${e.message}")
        }
    }

    private fun buildWindowedMediaItems(tracks: List<TrackDto>, token: String, serverUrl: String): List<MediaItem> {
        return tracks.take(MAX_CONTROLLER_QUEUE_WINDOW).map { buildMediaItem(it, token, serverUrl) }
    }

    private fun replaceUpcomingControllerItems(upcomingTracks: List<TrackDto>) {
        val controller = mediaController ?: return
        if (controller.mediaItemCount > 0) {
            val nextIdx = (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
            if (nextIdx < controller.mediaItemCount) {
                controller.removeMediaItems(nextIdx, controller.mediaItemCount)
            }
        }
        if (upcomingTracks.isNotEmpty()) {
            val token = sessionManager.token ?: ""
            val serverUrl = sessionManager.serverUrl
            controller.addMediaItems(buildWindowedMediaItems(upcomingTracks, token, serverUrl))
        }
    }

    private fun preloadNextTrackIfNeeded(nextTrack: TrackDto?) {
        preloadJob?.cancel()
        val state = uiStateFlow.value
        if (!state.preloadNextTrack || nextTrack == null || nextTrack.isPreview || nextTrack.id <= 0) return
        if (offlineManager.isTrackDownloaded(nextTrack.id, nextTrack.safeAudioFormat)) return
        if (offlineManager.downloadOnlyOnWifi && !offlineManager.isWifiConnected()) return

        val token = sessionManager.token ?: ""
        preloadJob = scope.launch(Dispatchers.IO) {
            if (state.isDownloadMode) {
                offlineManager.downloadTrack(nextTrack, token)
            } else {
                AudioCacheManager.preloadTrackStream(
                    context = sessionManager.context,
                    track = nextTrack,
                    serverUrl = sessionManager.serverUrl,
                    token = token
                )
            }
        }
    }

    fun bindController(controller: MediaController?) {
        if (mediaController == controller) return
        mediaController?.removeListener(playerListener)
        mediaController = controller
        mediaController?.addListener(playerListener)
        if (controller != null) {
            val pending = pendingPlayback
            if (pending != null) {
                val token = sessionManager.token ?: ""
                val serverUrl = sessionManager.serverUrl
                val allTracks = listOf(pending.track) + (pending.upcomingList ?: emptyList())
                val mediaItems = buildWindowedMediaItems(allTracks, token, serverUrl)
                applyPlaybackToController(controller, mediaItems, pending.startPositionMs, pending.autoPlay)
                dspModule.applyVolumeGain(pending.track.gainDb)
                pendingPlayback = null
            } else {
                val state = uiStateFlow.value
                val curTrack = state.currentTrack
                if (curTrack != null && state.activeDevice == null) {
                    val currentExoId = controller.currentMediaItem?.mediaId?.toIntOrNull()
                    if (currentExoId != curTrack.id) {
                        val token = sessionManager.token ?: ""
                        val serverUrl = sessionManager.serverUrl
                        val allTracks = listOf(curTrack) + state.queue
                        val mediaItems = buildWindowedMediaItems(allTracks, token, serverUrl)
                        applyPlaybackToController(controller, mediaItems, state.currentProgressMs, state.isPlaying)
                    } else {
                        val mode = when (controller.repeatMode) {
                            Player.REPEAT_MODE_ONE -> PlaybackRepeatMode.ONE
                            Player.REPEAT_MODE_ALL -> PlaybackRepeatMode.ALL
                            else -> PlaybackRepeatMode.OFF
                        }
                        val pos = controller.currentPosition
                        if (controller.isPlaying || pos > 0L) {
                            _liveProgressMs.value = pos
                        }
                        uiStateFlow.update {
                            it.copy(
                                isPlaying = controller.isPlaying,
                                currentProgressMs = if (controller.isPlaying || pos > 0L) pos else it.currentProgressMs,
                                durationMs = if (controller.duration > 0) controller.duration else it.durationMs,
                                repeatMode = mode,
                                isShuffleEnabled = controller.shuffleModeEnabled
                            )
                        }
                    }
                    dspModule.applyVolumeGain(curTrack.gainDb)
                }
            }
            onSyncRemoteState(uiStateFlow.value.activeDevice)
        }
    }

    fun buildMediaItem(track: TrackDto, token: String, serverUrl: String): MediaItem {
        val coverUrl = com.sentinel.music.data.model.PlaybackUrlResolver.resolveCoverUrl(track, serverUrl, token)
        val extras = Bundle().apply {
            putBoolean("IS_LIKED", track.isLiked)
            putBoolean("IS_DISLIKED", track.isDisliked)
        }
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album ?: "Sentinel Music")
            .apply {
                if (!coverUrl.isNullOrBlank()) {
                    setArtworkUri(Uri.parse(coverUrl))
                }
            }
            .setDisplayTitle(track.title)
            .setExtras(extras)
            .build()

        val playUri = offlineManager.getPlaybackUri(track, token)
        return MediaItem.Builder()
            .setUri(playUri)
            .setMediaId(track.id.toString())
            .setMediaMetadata(mediaMetadata)
            .build()
    }

    fun prepareLocalPlayback(
        track: TrackDto,
        upcomingList: List<TrackDto>? = null,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = false
    ) {
        val token = sessionManager.token ?: ""
        val serverUrl = sessionManager.serverUrl

        // Нормализация громкости (EBU R128 gain_db)
        dspModule.applyVolumeGain(track.gainDb)

        val queue = upcomingList ?: run {
            val currentTracks = uiStateFlow.value.tracks
            val idx = currentTracks.indexOfFirst { it.id == track.id }
            if (idx != -1 && idx < currentTracks.size - 1) {
                currentTracks.subList(idx + 1, minOf(idx + 30, currentTracks.size))
            } else {
                uiStateFlow.value.queue
            }
        }

        val allTracks = listOf(track) + queue
        val mediaItems = buildWindowedMediaItems(allTracks, token, serverUrl)

        val controller = mediaController
        if (controller != null) {
            applyPlaybackToController(controller, mediaItems, startPositionMs, autoPlay)
            pendingPlayback = null
        } else {
            pendingPlayback = PendingPlayback(track, queue, startPositionMs, autoPlay)
        }

        val dur = (track.duration * 1000).toLong().coerceAtLeast(1L)
        _liveProgressMs.value = startPositionMs
        uiStateFlow.update {
            it.copy(
                activeDevice = null,
                currentTrack = track,
                isPlaying = autoPlay,
                currentProgressMs = startPositionMs,
                durationMs = dur,
                isLiked = track.isLiked,
                isDisliked = track.isDisliked,
                queue = queue,
                isStreamActive = false,
                lyrics = emptyList()
            )
        }

        broadcastCurrentLocalState(
            isPlaying = autoPlay,
            currentTrack = track,
            positionMs = startPositionMs,
            durationMs = dur,
            queue = queue,
            force = true
        )

        if (uiStateFlow.value.isDownloadMode && !track.isPreview && track.id > 0) {
            scope.launch(Dispatchers.IO) {
                offlineManager.downloadTrack(track, token)
            }
        }
        preloadNextTrackIfNeeded(queue.firstOrNull())

        if (!track.isPreview && track.id > 0) {
            scope.launch {
                val fetchedLyrics = lyricsRepository.getLyrics(track.id)
                if (uiStateFlow.value.currentTrack?.id == track.id) {
                    uiStateFlow.update { it.copy(lyrics = fetchedLyrics) }
                }
            }
        }
    }

    fun playTrack(track: TrackDto, upcomingList: List<TrackDto>? = null, isFromStream: Boolean = false) {
        val current = uiStateFlow.value
        val prev = current.currentTrack
        if (prev != null && prev.id != track.id) {
            reportPlaybackTransition(prev, naturalCompletion = false, explicitSkip = true)
        }
        onRecordTrackPlayed(track)

        val active = current.activeDevice
        if (active != null) {
            val fullQueue = if (upcomingList != null) {
                if (upcomingList.any { it.id == track.id }) upcomingList else listOf(track) + upcomingList
            } else listOf(track)
            remoteController.playTrack(track, queue = fullQueue, autoPlay = true)
            val updatedDev = active.copy(
                currentTrack = track,
                isPlaying = true,
                positionMs = 0L,
                durationMs = (track.duration * 1000).toLong().coerceAtLeast(1L),
                queue = fullQueue
            )
            _liveProgressMs.value = 0L
            uiStateFlow.update {
                it.copy(
                    activeDevice = updatedDev,
                    currentTrack = track,
                    isPlaying = true,
                    currentProgressMs = 0L,
                    durationMs = (track.duration * 1000).toLong().coerceAtLeast(1L),
                    queue = fullQueue,
                    isLiked = track.isLiked,
                    isDisliked = track.isDisliked,
                    isStreamActive = isFromStream
                )
            }
            onSyncRemoteState(updatedDev)
            scope.launch {
                val fetchedLyrics = lyricsRepository.getLyrics(track.id)
                if (uiStateFlow.value.currentTrack?.id == track.id) {
                    uiStateFlow.update { it.copy(lyrics = fetchedLyrics) }
                }
            }
            return
        }

        prepareLocalPlayback(
            track = track,
            upcomingList = if (isFromStream) emptyList() else upcomingList,
            startPositionMs = 0L,
            autoPlay = true
        )
        if (isFromStream) {
            uiStateFlow.update { it.copy(isStreamActive = true) }
        }

        if (uiStateFlow.value.isShuffleEnabled && !isFromStream) {
            initServerShuffleQueue(track)
        }
    }

    fun initServerShuffleQueue(seedTrack: TrackDto) {
        if (!uiStateFlow.value.isShuffleEnabled || uiStateFlow.value.isStreamActive) return
        scope.launch {
            try {
                val shuffled = withContext(Dispatchers.IO) {
                    api.getShuffledTracks(limit = 50, excludeIds = seedTrack.id.toString())
                }
                if (shuffled.isNotEmpty() && uiStateFlow.value.isShuffleEnabled && uiStateFlow.value.currentTrack?.id == seedTrack.id) {
                    val filtered = shuffled.filterNot { it.id == seedTrack.id }
                    uiStateFlow.update { it.copy(queue = filtered) }
                    val active = uiStateFlow.value.activeDevice
                    if (active != null) {
                        remoteController.setQueue(listOf(seedTrack) + filtered, seedTrack.id)
                    } else {
                        replaceUpcomingControllerItems(filtered)
                        preloadNextTrackIfNeeded(filtered.firstOrNull())
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun playCandidatePreview(candidate: Map<String, Any?>) {
        val cid = (candidate["candidate_id"] ?: candidate["id"] ?: candidate["url"] ?: "").toString()
        if (cid.isBlank()) return

        val state = uiStateFlow.value
        val cur = state.currentTrack
        if (cur != null && cur.isPreview && cur.candidateId == cid) {
            playPause()
            return
        }

        val track = candidateToTrackDto(candidate)

        val active = state.activeDevice
        if (active != null) {
            remoteController.playTrack(track, queue = listOf(track), autoPlay = true)
            val dur = (track.duration * 1000).toLong().coerceAtLeast(1L)
            val updatedDev = active.copy(
                currentTrack = track,
                isPlaying = true,
                positionMs = 0L,
                durationMs = dur,
                queue = listOf(track)
            )
            uiStateFlow.update {
                it.copy(
                    activeDevice = updatedDev,
                    currentTrack = track,
                    isPlaying = true,
                    currentProgressMs = 0L,
                    durationMs = dur,
                    isLiked = false,
                    isDisliked = false,
                    queue = listOf(track),
                    isStreamActive = false,
                    lyrics = emptyList()
                )
            }
            onSyncRemoteState(updatedDev)
            return
        }

        val token = sessionManager.token ?: ""
        val serverUrl = sessionManager.serverUrl

        val preservedQueue = state.queue
        val mediaItem = buildMediaItem(track, token, serverUrl)

        val controller = mediaController
        if (controller != null) {
            applyPlaybackToController(controller, listOf(mediaItem), 0L, autoPlay = true)
            pendingPlayback = null
        } else {
            pendingPlayback = PendingPlayback(track, emptyList(), 0L, autoPlay = true)
        }

        val dur = (track.duration * 1000).toLong().coerceAtLeast(1L)
        _liveProgressMs.value = 0L
        uiStateFlow.update {
            it.copy(
                activeDevice = null,
                currentTrack = track,
                isPlaying = true,
                currentProgressMs = 0L,
                durationMs = dur,
                isLiked = false,
                isDisliked = false,
                queue = preservedQueue,
                isStreamActive = false,
                lyrics = emptyList()
            )
        }

        remoteController.broadcastLocalState(
            isPlaying = true,
            currentTrack = track,
            positionMs = 0L,
            durationMs = dur,
            queue = preservedQueue,
            isShuffle = false,
            repeatMode = "off",
            force = true
        )
    }

    private fun playOrRecoverController(controller: MediaController, autoPlay: Boolean = true) {
        val state = uiStateFlow.value
        if (controller.currentMediaItem == null && state.currentTrack != null) {
            val token = sessionManager.token ?: ""
            val serverUrl = sessionManager.serverUrl
            val allTracks = if (state.currentTrack.isPreview) listOf(state.currentTrack) else listOf(state.currentTrack) + state.queue
            val mediaItems = buildWindowedMediaItems(allTracks, token, serverUrl)
            applyPlaybackToController(controller, mediaItems, state.currentProgressMs, autoPlay = autoPlay)
            return
        }
        if (controller.playerError != null || (controller.currentMediaItem != null && controller.playbackState == Player.STATE_IDLE)) {
            controller.prepare()
        }
        if (autoPlay) {
            controller.play()
        }
    }

    /**
     * Восстанавливает состояние ExoPlayer, уведомления с обложкой и текст трека,
     * если до подтверждения TOFU-сертификата плеер ушёл в Source error.
     */
    fun recoverPlaybackAfterCertTrust() {
        val state = uiStateFlow.value
        val controller = mediaController
        val curTrack = state.currentTrack
        if (state.activeDevice == null && controller != null) {
            val hasError = controller.playerError != null
            val isIdleWithItem = controller.playbackState == Player.STATE_IDLE && controller.currentMediaItem != null
            if (hasError || isIdleWithItem || (controller.currentMediaItem == null && curTrack != null)) {
                val keepPlaying = state.isPlaying || controller.playWhenReady
                if (curTrack != null) {
                    val token = sessionManager.token ?: ""
                    val serverUrl = sessionManager.serverUrl
                    val allTracks = if (curTrack.isPreview) listOf(curTrack) else listOf(curTrack) + state.queue
                    val mediaItems = buildWindowedMediaItems(allTracks, token, serverUrl)
                    val pos = controller.currentPosition.takeIf { it > 0L } ?: state.currentProgressMs
                    applyPlaybackToController(controller, mediaItems, pos, autoPlay = keepPlaying)
                } else {
                    controller.prepare()
                }
            }
            preloadNextTrackIfNeeded(state.queue.firstOrNull())
        }
        if (curTrack != null && !curTrack.isPreview && curTrack.id > 0 && state.lyrics.isEmpty()) {
            scope.launch {
                val fetchedLyrics = lyricsRepository.getLyrics(curTrack.id)
                if (uiStateFlow.value.currentTrack?.id == curTrack.id && fetchedLyrics.isNotEmpty()) {
                    uiStateFlow.update { it.copy(lyrics = fetchedLyrics) }
                }
            }
        }
    }

    fun play() {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.play()
            val updatedDev = active.copy(isPlaying = true)
            uiStateFlow.update { it.copy(isPlaying = true, activeDevice = updatedDev) }
            onSyncRemoteState(updatedDev)
            return
        }
        mediaController?.let { playOrRecoverController(it, autoPlay = true) }
    }

    fun pause() {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.pause()
            val updatedDev = active.copy(isPlaying = false)
            uiStateFlow.update { it.copy(isPlaying = false, activeDevice = updatedDev) }
            onSyncRemoteState(updatedDev)
            return
        }
        mediaController?.pause()
    }

    fun playPause() {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.togglePlay()
            val nextPlaying = !uiStateFlow.value.isPlaying
            val updatedDev = active.copy(isPlaying = nextPlaying)
            uiStateFlow.update { it.copy(isPlaying = nextPlaying, activeDevice = updatedDev) }
            onSyncRemoteState(updatedDev)
            return
        }
        val controller = mediaController
        if (controller != null) {
            if (controller.isPlaying) {
                controller.pause()
            } else {
                playOrRecoverController(controller, autoPlay = true)
            }
        }
    }

    fun playNext(customMood: String? = null, customRatio: Float? = null) {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.next()
            return
        }
        val state = uiStateFlow.value
        reportPlaybackTransition(state.currentTrack, naturalCompletion = false, explicitSkip = true)
        val controller = mediaController
        if (state.isStreamActive) {
            onStreamNext(customMood, customRatio)
        } else {
            if (controller != null && controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
                return
            }

            if (state.queue.isNotEmpty()) {
                val nextTrack = state.queue.first()
                val remaining = state.queue.filterNot { it.id == nextTrack.id }
                playTrack(nextTrack, upcomingList = remaining, isFromStream = false)

                // Если в режиме перемешивания очередь подходит к концу — подтягиваем случайные треки с сервера
                if (state.isShuffleEnabled && remaining.size <= 2) {
                    scope.launch {
                        try {
                            val more = withContext(Dispatchers.IO) {
                                api.getShuffledTracks(limit = 30, excludeIds = nextTrack.id.toString())
                            }
                            if (more.isNotEmpty() && uiStateFlow.value.isShuffleEnabled) {
                                val currentQ = uiStateFlow.value.queue
                                val existingIds = currentQ.map { it.id }.toSet()
                                val fresh = more.filterNot { existingIds.contains(it.id) }
                                if (fresh.isNotEmpty()) {
                                    uiStateFlow.update { it.copy(queue = currentQ + fresh) }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
                return
            }

            val list = state.tracks
            if (state.isShuffleEnabled) {
                scope.launch {
                    val shuffled = runCatching {
                        withContext(Dispatchers.IO) {
                            api.getShuffledTracks(limit = 50, excludeIds = state.currentTrack?.id?.toString())
                        }
                    }.getOrNull().orEmpty()
                    if (shuffled.isNotEmpty()) {
                        val next = shuffled.first()
                        val remaining = shuffled.drop(1)
                        playTrack(next, upcomingList = remaining, isFromStream = false)
                    } else if (list.isNotEmpty()) {
                        val candidateList = list.filterNot { it.id == state.currentTrack?.id }
                        val nextTrack = if (candidateList.isNotEmpty()) candidateList.random() else list.random()
                        playTrack(nextTrack, isFromStream = false)
                    }
                }
                return
            }

            if (list.isNotEmpty()) {
                val idx = list.indexOfFirst { it.id == state.currentTrack?.id }
                if (idx != -1 && idx < list.size - 1) {
                    playTrack(list[idx + 1], isFromStream = false)
                } else if (state.repeatMode == PlaybackRepeatMode.ALL) {
                    playTrack(list[0], isFromStream = false)
                }
            }
        }
    }

    fun playPrev() {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.prev()
            return
        }
        val controller = mediaController
        if (controller != null && controller.currentPosition > 3000L) {
            controller.seekTo(0)
            return
        }
        if (controller != null && controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
            return
        }
        val list = uiStateFlow.value.tracks
        val idx = list.indexOfFirst { it.id == uiStateFlow.value.currentTrack?.id }
        if (idx > 0) {
            playTrack(list[idx - 1])
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _liveProgressMs.value = clamped
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            remoteController.seekTo(clamped)
            val updatedDev = active.copy(positionMs = clamped)
            uiStateFlow.update { it.copy(currentProgressMs = clamped, activeDevice = updatedDev) }
            onSyncRemoteState(updatedDev)
            return
        }
        mediaController?.seekTo(clamped)
        uiStateFlow.update { it.copy(currentProgressMs = clamped) }
        val curTrack = uiStateFlow.value.currentTrack
        if (curTrack != null) {
            broadcastCurrentLocalState(
                isPlaying = mediaController?.isPlaying == true,
                currentTrack = curTrack,
                positionMs = clamped,
                durationMs = uiStateFlow.value.durationMs,
                queue = uiStateFlow.value.queue,
                force = true
            )
        }
    }

    fun toggleRepeatMode() {
        val nextMode = when (uiStateFlow.value.repeatMode) {
            PlaybackRepeatMode.OFF -> PlaybackRepeatMode.ALL
            PlaybackRepeatMode.ALL -> PlaybackRepeatMode.ONE
            PlaybackRepeatMode.ONE -> PlaybackRepeatMode.OFF
        }
        setRepeatModeDirect(nextMode, sendToRemote = true)
    }

    fun setRepeatModeDirect(mode: PlaybackRepeatMode, sendToRemote: Boolean = false) {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            if (sendToRemote) {
                remoteController.toggleRepeat(mode.name.lowercase())
            }
            uiStateFlow.update { it.copy(repeatMode = mode) }
            return
        }
        val exoMode = when (mode) {
            PlaybackRepeatMode.OFF -> Player.REPEAT_MODE_OFF
            PlaybackRepeatMode.ALL -> Player.REPEAT_MODE_ALL
            PlaybackRepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        mediaController?.repeatMode = exoMode
        uiStateFlow.update { it.copy(repeatMode = mode) }
    }

    fun toggleShuffleMode() {
        setShuffleEnabled(!uiStateFlow.value.isShuffleEnabled, sendToRemote = true)
    }

    fun setShuffleEnabled(enabled: Boolean, sendToRemote: Boolean = false) {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            if (sendToRemote) {
                remoteController.toggleShuffle(enabled)
            }
            uiStateFlow.update { it.copy(isShuffleEnabled = enabled) }
            return
        }
        mediaController?.shuffleModeEnabled = false
        uiStateFlow.update { it.copy(isShuffleEnabled = enabled) }
        val current = uiStateFlow.value
        val curTrack = current.currentTrack
        if (enabled && !current.isStreamActive && curTrack != null) {
            if (current.queue.size >= 5) {
                val shuffledQueue = current.queue.shuffled()
                uiStateFlow.update { it.copy(queue = shuffledQueue) }
                replaceUpcomingControllerItems(shuffledQueue)
            } else {
                initServerShuffleQueue(curTrack)
            }
        }
    }

    fun applyInboundQueue(queue: List<TrackDto>, targetTrackId: Int? = null) {
        val current = uiStateFlow.value
        val curTrack = if (targetTrackId != null && targetTrackId > 0) {
            queue.find { it.id == targetTrackId } ?: current.currentTrack
        } else {
            current.currentTrack
        }
        val upcoming = if (curTrack != null) {
            RemoteModule.extractUpcomingQueue(curTrack, queue)
        } else {
            queue
        }
        if (curTrack != null && curTrack.id != current.currentTrack?.id) {
            prepareLocalPlayback(
                track = curTrack,
                upcomingList = upcoming,
                startPositionMs = 0L,
                autoPlay = current.isPlaying
            )
        } else {
            uiStateFlow.update { it.copy(queue = upcoming) }
            replaceUpcomingControllerItems(upcoming)
        }
    }

    fun setMuted(muted: Boolean) {
        runCatching {
            val am = sessionManager.context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            if (am != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                am.adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC,
                    if (muted) android.media.AudioManager.ADJUST_MUTE else android.media.AudioManager.ADJUST_UNMUTE,
                    0
                )
            }
        }
        if (!muted) {
            dspModule.applyVolumeGain(uiStateFlow.value.currentTrack?.gainDb)
        } else {
            mediaController?.volume = 0f
        }
        uiStateFlow.update { it.copy(isMuted = muted) }
    }

    fun removeFromQueue(index: Int) {
        val current = uiStateFlow.value
        if (index !in current.queue.indices) return
        val mutable = current.queue.toMutableList()
        val removedTrack = mutable.removeAt(index)
        val active = current.activeDevice
        if (active != null) {
            val fullQueue = listOfNotNull(current.currentTrack) + mutable
            remoteController.setQueue(fullQueue, current.currentTrack?.id ?: 0)
            uiStateFlow.update { it.copy(queue = mutable, activeDevice = active.copy(queue = fullQueue)) }
            return
        }

        uiStateFlow.update { it.copy(queue = mutable) }
        val controller = mediaController
        if (controller != null) {
            val startAfterCurrent = (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
            val expectedIdx = startAfterCurrent + index
            if (expectedIdx in startAfterCurrent until controller.mediaItemCount &&
                controller.getMediaItemAt(expectedIdx).mediaId.toIntOrNull() == removedTrack.id
            ) {
                controller.removeMediaItem(expectedIdx)
            } else {
                val targetIdStr = removedTrack.id.toString()
                val foundIdx = (startAfterCurrent until controller.mediaItemCount).firstOrNull { idx ->
                    controller.getMediaItemAt(idx).mediaId == targetIdStr
                }
                if (foundIdx != null) {
                    controller.removeMediaItem(foundIdx)
                }
            }
        }
        val curTrack = uiStateFlow.value.currentTrack
        if (curTrack != null) {
            broadcastCurrentLocalState(
                isPlaying = uiStateFlow.value.isPlaying,
                currentTrack = curTrack,
                positionMs = controller?.currentPosition ?: uiStateFlow.value.currentProgressMs,
                durationMs = uiStateFlow.value.durationMs,
                queue = mutable,
                force = true
            )
        }
    }

    fun playTrackNext(track: TrackDto) {
        val active = uiStateFlow.value.activeDevice
        if (active != null) {
            val currentQueue = uiStateFlow.value.queue.filterNot { it.id == track.id }
            val updatedQueue = listOf(track) + currentQueue
            val curTrack = uiStateFlow.value.currentTrack ?: track
            val fullQueue = listOf(curTrack) + updatedQueue
            remoteController.playTrack(curTrack, queue = fullQueue, autoPlay = uiStateFlow.value.isPlaying)
            val updatedDev = active.copy(queue = fullQueue)
            uiStateFlow.update { it.copy(queue = updatedQueue, activeDevice = updatedDev) }
            onSyncRemoteState(updatedDev)
            return
        }

        val state = uiStateFlow.value
        if (state.currentTrack == null) {
            playTrack(track)
            return
        }

        val currentQueue = state.queue.filterNot { it.id == track.id }
        val updatedQueue = listOf(track) + currentQueue
        uiStateFlow.update { it.copy(queue = updatedQueue) }

        val controller = mediaController
        if (controller != null) {
            val token = sessionManager.token ?: ""
            val serverUrl = sessionManager.serverUrl
            val mediaItem = buildMediaItem(track, token, serverUrl)
            val startAfterCurrent = (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
            val targetIdStr = track.id.toString()
            for (idx in (controller.mediaItemCount - 1) downTo startAfterCurrent) {
                if (controller.getMediaItemAt(idx).mediaId == targetIdStr) {
                    controller.removeMediaItem(idx)
                }
            }
            val nextIdx = (controller.currentMediaItemIndex + 1).coerceAtMost(controller.mediaItemCount)
            controller.addMediaItem(nextIdx, mediaItem)
        }

        val cur = uiStateFlow.value
        if (cur.currentTrack != null) {
            broadcastCurrentLocalState(
                isPlaying = cur.isPlaying,
                currentTrack = cur.currentTrack,
                positionMs = controller?.currentPosition ?: cur.currentProgressMs,
                durationMs = cur.durationMs,
                queue = updatedQueue,
                force = true
            )
        }
    }

    fun clearQueue() {
        val current = uiStateFlow.value
        val active = current.activeDevice
        if (active != null) {
            val fullQueue = listOfNotNull(current.currentTrack)
            remoteController.setQueue(fullQueue, current.currentTrack?.id ?: 0)
            uiStateFlow.update { it.copy(queue = emptyList(), activeDevice = active.copy(queue = fullQueue)) }
            return
        }

        uiStateFlow.update { it.copy(queue = emptyList()) }
        replaceUpcomingControllerItems(emptyList())
        val curTrack = uiStateFlow.value.currentTrack
        if (curTrack != null) {
            broadcastCurrentLocalState(
                isPlaying = uiStateFlow.value.isPlaying,
                currentTrack = curTrack,
                positionMs = mediaController?.currentPosition ?: uiStateFlow.value.currentProgressMs,
                durationMs = uiStateFlow.value.durationMs,
                queue = emptyList(),
                force = true
            )
        }
    }

    fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val active = uiStateFlow.value.activeDevice
                if (active != null) {
                    if (active.isPlaying) {
                        val dur = uiStateFlow.value.durationMs.coerceAtLeast(1L)
                        _liveProgressMs.value = (_liveProgressMs.value + 500L).coerceAtMost(dur)
                    }
                    delay(500L)
                } else {
                    val controller = mediaController
                    if (controller != null) {
                        val isPlaying = controller.isPlaying
                        val currentPos = controller.currentPosition
                        val duration = if (controller.duration > 0) controller.duration else uiStateFlow.value.durationMs

                        if (isPlaying || currentPos > 0L) {
                            _liveProgressMs.value = currentPos
                        }
                        val stateNow = uiStateFlow.value
                        if (stateNow.isPlaying != isPlaying || stateNow.durationMs != duration) {
                            uiStateFlow.update {
                                it.copy(
                                    isPlaying = isPlaying,
                                    durationMs = duration
                                )
                            }
                        }

                        if (isPlaying && stateNow.currentTrack != null && stateNow.activeDevice == null) {
                            broadcastCurrentLocalState(
                                isPlaying = true,
                                currentTrack = stateNow.currentTrack,
                                positionMs = currentPos,
                                durationMs = duration,
                                queue = stateNow.queue,
                                force = false
                            )
                        }
                        delay(1000L)
                    } else {
                        delay(500L)
                    }
                }
            }
        }
    }

    private fun readSystemVolumeState(): Pair<Float, Boolean> {
        return try {
            val am = sessionManager.context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
                ?: return 1.0f to false
            val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
            val ratio = curVol.toFloat() / maxVol.toFloat()
            val isMuted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                am.isStreamMute(android.media.AudioManager.STREAM_MUSIC) || curVol == 0
            } else {
                curVol == 0
            }
            ratio to isMuted
        } catch (_: Exception) {
            1.0f to false
        }
    }

    private fun broadcastCurrentLocalState(
        isPlaying: Boolean,
        currentTrack: TrackDto?,
        positionMs: Long,
        durationMs: Long,
        queue: List<TrackDto>,
        force: Boolean = false
    ) {
        val state = uiStateFlow.value
        val (vol, muted) = readSystemVolumeState()
        remoteController.broadcastLocalState(
            isPlaying = isPlaying,
            currentTrack = currentTrack,
            positionMs = positionMs,
            durationMs = durationMs,
            queue = queue,
            isShuffle = state.isShuffleEnabled,
            repeatMode = state.repeatMode.name.lowercase(),
            volume = vol,
            isMuted = muted,
            force = force
        )
    }

    fun release() {
        progressJob?.cancel()
        preloadJob?.cancel()
        mediaController?.removeListener(playerListener)
        mediaController = null
    }
}
