package com.sentinel.music.presentation.main.modules

import android.os.Bundle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.player.MusicService
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.PlaybackRepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Модуль интеграции с ПК и колонками (Sentinel Connect) и синхронизации с системной шторкой MusicService
 */
class RemoteModule(
    private val scope: CoroutineScope,
    private val sessionManager: SessionManager,
    private val remoteController: RemoteController,
    private val equalizerManager: EqualizerManager,
    private val lyricsRepository: LyricsRepository,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val getMediaController: () -> MediaController?,
    private val onPrepareLocalPlayback: (TrackDto, List<TrackDto>?, Long, Boolean) -> Unit
) {
    companion object {
        /**
         * Извлекает список последующих треков после [currentTrack] без дублирования текущего трека в начале очереди.
         */
        fun extractUpcomingQueue(currentTrack: TrackDto, rawQueue: List<TrackDto>): List<TrackDto> {
            if (rawQueue.isEmpty()) return emptyList()
            val idx = rawQueue.indexOfFirst {
                if (currentTrack.id > 0) it.id == currentTrack.id
                else !currentTrack.candidateId.isNullOrBlank() && it.candidateId == currentTrack.candidateId
            }
            return if (idx in 0 until rawQueue.lastIndex) {
                rawQueue.subList(idx + 1, rawQueue.size)
            } else {
                rawQueue.filterNot {
                    if (currentTrack.id > 0) it.id == currentTrack.id
                    else it.id == currentTrack.id || (!currentTrack.candidateId.isNullOrBlank() && it.candidateId == currentTrack.candidateId)
                }
            }
        }
    }

    fun openDevicesDialog() {
        remoteController.refreshDevicesHttp()
        uiStateFlow.update { it.copy(isDevicesDialogOpen = true) }
    }

    fun closeDevicesDialog() {
        uiStateFlow.update { it.copy(isDevicesDialogOpen = false) }
    }

    fun selectPlaybackDevice(device: RemoteDeviceDto?) {
        val current = uiStateFlow.value
        val controller = getMediaController()

        if (device == null) {
            // Приоритет 4: Возврат воспроизведения на этот телефон
            val remoteDev = current.activeDevice
            if (remoteDev != null) {
                remoteController.pause()
            }
            val remoteTrack = remoteDev?.currentTrack
            val remotePos = remoteDev?.positionMs ?: 0L
            val remoteQueue = if (remoteTrack != null) {
                extractUpcomingQueue(remoteTrack, remoteDev.safeQueue)
                    .ifEmpty { current.queue.filterNot { it.id == remoteTrack.id } }
            } else {
                emptyList()
            }

            remoteController.selectDevice(null)
            uiStateFlow.update { it.copy(activeDevice = null, isDevicesDialogOpen = false) }
            syncRemoteStateToService(null)

            if (remoteTrack != null) {
                onPrepareLocalPlayback(remoteTrack, remoteQueue, remotePos, false)
            } else {
                val localController = getMediaController()
                if (localController != null && localController.currentMediaItem != null) {
                    val localId = localController.currentMediaItem?.mediaId?.toIntOrNull()
                    val matchedTrack = localId?.let { id ->
                        current.tracks.find { it.id == id }
                            ?: current.recentTracks.find { it.id == id }
                            ?: current.currentTrack?.takeIf { it.id == id }
                    } ?: current.currentTrack
                    uiStateFlow.update {
                        it.copy(
                            currentTrack = matchedTrack,
                            isPlaying = localController.isPlaying,
                            currentProgressMs = localController.currentPosition,
                            durationMs = if (localController.duration > 0) localController.duration else it.durationMs,
                            isLiked = matchedTrack?.isLiked ?: it.isLiked,
                            isDisliked = matchedTrack?.isDisliked ?: it.isDisliked
                        )
                    }
                } else {
                    uiStateFlow.update { it.copy(isPlaying = false) }
                }
            }
            equalizerManager.clearRemoteEqualizer()
            return
        }

        val localTrack = current.currentTrack
        val localPos = if (
            localTrack != null &&
            controller != null &&
            controller.currentMediaItem?.mediaId?.toIntOrNull() == localTrack.id &&
            controller.currentPosition > 0L
        ) {
            controller.currentPosition
        } else {
            current.currentProgressMs
        }
        val localQueue = current.queue
        val isLocalPlaying = current.activeDevice == null &&
            (current.isPlaying || controller?.isPlaying == true) &&
            localTrack != null

        // Останавливаем только локальный ExoPlayer на телефоне без отправки PAUSE на новое или прежнее удалённое устройство
        controller?.sendCustomCommand(
            SessionCommand(MusicService.ACTION_PAUSE_LOCAL, Bundle.EMPTY),
            Bundle.EMPTY
        )

        // Синхронизируем эквалайзер и лимитер с выбранного устройства
        device.equalizer?.let { eq ->
            equalizerManager.applyRemoteEqualizer(eq)
        }
        if (device.limiter != null) {
            uiStateFlow.update {
                it.copy(
                    isLoudnessNormalizationEnabled = device.limiter.isLoudness,
                    currentLimiterMode = device.limiter.mode
                )
            }
        } else if (device.equalizer?.currentLimiterMode != null) {
            uiStateFlow.update {
                it.copy(currentLimiterMode = device.equalizer.currentLimiterMode)
            }
        }

        if (isLocalPlaying) {
            // Приоритет 1: На телефоне играет музыка -> передаём её на целевое устройство с автозапуском
            val playingTrack = checkNotNull(localTrack)
            val fullQueue = listOf(playingTrack) + localQueue.filterNot { it.id == playingTrack.id }
            val dur = (playingTrack.duration * 1000).toLong().coerceAtLeast(1L)
            val updatedDev = device.copy(
                currentTrack = playingTrack,
                positionMs = localPos,
                durationMs = dur,
                isPlaying = true,
                queue = fullQueue
            )
            remoteController.selectDevice(updatedDev)
            remoteController.transferPlaybackToDevice(
                targetDeviceId = device.id,
                track = playingTrack,
                queue = fullQueue,
                positionMs = localPos,
                autoPlay = true
            )
            uiStateFlow.update {
                it.copy(
                    activeDevice = updatedDev,
                    isDevicesDialogOpen = false,
                    currentTrack = playingTrack,
                    isPlaying = true,
                    currentProgressMs = localPos,
                    durationMs = dur,
                    queue = localQueue,
                    isLiked = playingTrack.isLiked,
                    isDisliked = playingTrack.isDisliked
                )
            }
            syncRemoteStateToService(updatedDev)
        } else if (device.currentTrack != null) {
            // Приоритет 2: На телефоне музыка не играет, а на целевом устройстве есть трек (играет или на паузе)
            // Подстраиваемся под целевое устройство без перезаписи его очереди
            val targetTrack = device.currentTrack
            val dur = if (device.durationMs > 0) device.durationMs else (targetTrack.duration * 1000).toLong().coerceAtLeast(1L)
            val upcomingQueue = extractUpcomingQueue(targetTrack, device.safeQueue)
            remoteController.selectDevice(device)
            uiStateFlow.update {
                it.copy(
                    activeDevice = device,
                    isDevicesDialogOpen = false,
                    currentTrack = targetTrack,
                    isPlaying = device.isPlaying,
                    currentProgressMs = device.positionMs,
                    durationMs = dur,
                    queue = upcomingQueue,
                    isLiked = targetTrack.isLiked,
                    isDisliked = targetTrack.isDisliked,
                    isShuffleEnabled = device.safeIsShuffle,
                    repeatMode = when (device.safeRepeatMode) {
                        "one" -> PlaybackRepeatMode.ONE
                        "all" -> PlaybackRepeatMode.ALL
                        else -> PlaybackRepeatMode.OFF
                    },
                    lyrics = emptyList()
                )
            }
            if (!targetTrack.isPreview && targetTrack.id > 0) {
                scope.launch {
                    val fetchedLyrics = lyricsRepository.getLyrics(targetTrack.id)
                    if (uiStateFlow.value.currentTrack?.id == targetTrack.id) {
                        uiStateFlow.update { it.copy(lyrics = fetchedLyrics) }
                    }
                }
            }
            syncRemoteStateToService(device)
        } else if (localTrack != null && current.isPcPlaybackHandoffEnabled) {
            // Приоритет 3: На обоих устройствах пауза/простой, на целевом нет трека, на телефоне выбран трек -> готовим передачу (autoPlay = false)
            val fullQueue = listOf(localTrack) + localQueue.filterNot { it.id == localTrack.id }
            val dur = (localTrack.duration * 1000).toLong().coerceAtLeast(1L)
            val updatedDev = device.copy(
                currentTrack = localTrack,
                positionMs = localPos,
                durationMs = dur,
                isPlaying = false,
                queue = fullQueue
            )
            remoteController.selectDevice(updatedDev)
            remoteController.transferPlaybackToDevice(
                targetDeviceId = device.id,
                track = localTrack,
                queue = fullQueue,
                positionMs = localPos,
                autoPlay = false
            )
            uiStateFlow.update {
                it.copy(
                    activeDevice = updatedDev,
                    isDevicesDialogOpen = false,
                    currentTrack = localTrack,
                    isPlaying = false,
                    currentProgressMs = localPos,
                    durationMs = dur,
                    queue = localQueue,
                    isLiked = localTrack.isLiked,
                    isDisliked = localTrack.isDisliked
                )
            }
            syncRemoteStateToService(updatedDev)
        } else {
            // Оба устройства без активного воспроизведения и handoff не требуется -> привязываемся к пустому устройству
            remoteController.selectDevice(device)
            uiStateFlow.update {
                it.copy(
                    activeDevice = device,
                    isDevicesDialogOpen = false,
                    currentTrack = null,
                    isPlaying = false,
                    currentProgressMs = 0L,
                    durationMs = 1L,
                    queue = emptyList(),
                    isLiked = false,
                    isDisliked = false,
                    lyrics = emptyList()
                )
            }
            syncRemoteStateToService(device)
        }
    }

    fun syncRemoteStateToService(overrideDev: RemoteDeviceDto? = null) {
        val controller = getMediaController() ?: return
        val dev = overrideDev ?: uiStateFlow.value.activeDevice
        if (dev != null && dev.currentTrack != null) {
            val track = dev.currentTrack
            val coverUrl = track.getCoverUrl(
                baseUrl = sessionManager.serverUrl,
                token = sessionManager.token ?: ""
            )
            val dur = if (dev.durationMs > 0) dev.durationMs else (track.duration * 1000).toLong().coerceAtLeast(1L)
            val devName = dev.name.ifBlank { "Удаленное устройство" }

            val args = Bundle().apply {
                putInt("TRACK_ID", track.id)
                putString("TITLE", track.safeTitle)
                putString("ARTIST", track.safeArtist)
                putString("ALBUM", track.album ?: "Sentinel Music")
                putString("COVER_URL", coverUrl)
                putBoolean("IS_PLAYING", dev.isPlaying)
                putBoolean("IS_LIKED", track.isLiked)
                putBoolean("IS_DISLIKED", track.isDisliked)
                putLong("POSITION_MS", dev.positionMs)
                putLong("DURATION_MS", dur)
                putString("DEVICE_ID", dev.id)
                putString("DEVICE_NAME", devName)
                putString("REPEAT_MODE", dev.safeRepeatMode)
                putBoolean("IS_SHUFFLE", dev.safeIsShuffle)
            }
            controller.sendCustomCommand(
                SessionCommand(MusicService.ACTION_SYNC_REMOTE_STATE, Bundle.EMPTY),
                args
            )
        } else {
            controller.sendCustomCommand(
                SessionCommand(MusicService.ACTION_CLEAR_REMOTE_STATE, Bundle.EMPTY),
                Bundle.EMPTY
            )
        }
    }
}
