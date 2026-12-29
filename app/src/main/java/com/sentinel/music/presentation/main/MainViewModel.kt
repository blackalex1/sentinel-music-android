package com.sentinel.music.presentation.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.model.getNonNull
import com.sentinel.music.data.model.safeBoolean
import com.sentinel.music.data.model.safeDouble
import com.sentinel.music.data.model.safeFloat
import com.sentinel.music.data.model.safeInt
import com.sentinel.music.data.model.safeJsonArray
import com.sentinel.music.data.model.safeLong
import com.sentinel.music.data.model.safeString
import com.google.gson.JsonObject
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.AudioCacheManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.presentation.main.modules.DownloadStorageModule
import com.sentinel.music.presentation.main.modules.DspModule
import com.sentinel.music.presentation.main.modules.LibraryLoaderModule
import com.sentinel.music.presentation.main.modules.PlaybackModule
import com.sentinel.music.presentation.main.modules.ReactionsModule
import com.sentinel.music.presentation.main.modules.RemoteModule
import com.sentinel.music.presentation.main.modules.SearchModule
import com.sentinel.music.presentation.main.modules.StreamModule
import com.sentinel.music.presentation.navigation.MainTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Главная ViewModel экрана приложения.
 * Разделена на специализированные модули:
 * - [PlaybackModule] — воспроизведение, очереди, таймлайн, MediaController
 * - [ReactionsModule] — реакции, лайки/дизлайки
 * - [SearchModule] — локальный и глобальный поиск, загрузка кандидатов, замена трека
 * - [DownloadStorageModule] — скачивание треков, оффлайн режим, кеш
 * - [DspModule] — эквалайзер, нормализация громкости EBU R128, лимитер
 * - [RemoteModule] — Sentinel Connect, управление ПК и синхронизация системной шторки
 * - [StreamModule] — потоковое радио "Моя волна", настроения
 * - [LibraryLoaderModule] — загрузка библиотеки треков с сервера
 */
class MainViewModel(
    private val api: MusicApiService,
    private val sessionManager: SessionManager,
    val offlineManager: OfflineManager,
    val lyricsRepository: LyricsRepository,
    val remoteController: RemoteController = RemoteController(sessionManager, api)
) : ViewModel() {

    private val equalizerManager = EqualizerManager.getInstance(sessionManager.context)

    private val _uiState = MutableStateFlow(
        MainUiState(
            isDownloadMode = offlineManager.isDownloadModeEnabled,
            downloadOnlyOnWifi = offlineManager.downloadOnlyOnWifi,
            preloadNextTrack = offlineManager.preloadNextTrack,
            maxStreamCacheSizeMb = AudioCacheManager.getMaxCacheSizeMb(sessionManager.context),
            downloadedTrackIds = offlineManager.downloadedTrackIds.value,
            downloadingTrackIds = offlineManager.downloadingTrackIds.value,
            isLoudnessNormalizationEnabled = sessionManager.isLoudnessNormalizationEnabled,
            loudnessTargetLufs = sessionManager.loudnessTargetLufs,
            currentLimiterMode = equalizerManager.state.value.limiterMode,
            isPcPlaybackHandoffEnabled = sessionManager.isPcPlaybackHandoffEnabled,
            currentUsername = sessionManager.username ?: "",
            isCurrentUserAdmin = sessionManager.isAdmin
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // 1. DSP модуль (нормализация, эквалайзер, лимитер)
    val dspModule: DspModule = DspModule(
        sessionManager = sessionManager,
        equalizerManager = equalizerManager,
        remoteController = remoteController,
        uiStateFlow = _uiState,
        getMediaController = { playbackModule.mediaController }
    )

    // 2. Модуль загрузки и управления хранилищем
    val downloadStorageModule: DownloadStorageModule = DownloadStorageModule(
        scope = viewModelScope,
        sessionManager = sessionManager,
        offlineManager = offlineManager,
        lyricsRepository = lyricsRepository,
        uiStateFlow = _uiState
    )

    // 3. Модуль удаленного воспроизведения (Sentinel Connect)
    val remoteModule: RemoteModule = RemoteModule(
        scope = viewModelScope,
        sessionManager = sessionManager,
        remoteController = remoteController,
        equalizerManager = equalizerManager,
        lyricsRepository = lyricsRepository,
        uiStateFlow = _uiState,
        getMediaController = { playbackModule.mediaController },
        onPrepareLocalPlayback = { track, queue, pos, autoPlay ->
            playbackModule.prepareLocalPlayback(track, queue, pos, autoPlay)
        }
    )

    // 4. Модуль воспроизведения и очередей
    val playbackModule: PlaybackModule = PlaybackModule(
        scope = viewModelScope,
        api = api,
        sessionManager = sessionManager,
        offlineManager = offlineManager,
        lyricsRepository = lyricsRepository,
        remoteController = remoteController,
        dspModule = dspModule,
        uiStateFlow = _uiState,
        onSyncRemoteState = { remoteModule.syncRemoteStateToService(it) },
        onStreamNext = { mood, ratio -> streamModule.startStream(mood, ratio) },
        onRecordTrackPlayed = { track -> streamModule.recordTrackPlayed(track) },
        onRecordSkippedArtist = { artist -> streamModule.recordSkippedArtist(artist) }
    )

    // 5. Модуль реакций (лайки / дизлайки)
    val reactionsModule: ReactionsModule = ReactionsModule(
        scope = viewModelScope,
        api = api,
        uiStateFlow = _uiState,
        getMediaController = { playbackModule.mediaController },
        onPlayNext = { playbackModule.playNext() },
        onSyncRemoteState = { remoteModule.syncRemoteStateToService() }
    )

    // 6. Модуль поиска
    val searchModule: SearchModule = SearchModule(
        scope = viewModelScope,
        api = api,
        sessionManager = sessionManager,
        offlineManager = offlineManager,
        lyricsRepository = lyricsRepository,
        uiStateFlow = _uiState,
        onPlayTrack = { tr, upcoming, fromStream -> playbackModule.playTrack(tr, upcoming, fromStream) },
        onRefreshStorageStats = { downloadStorageModule.refreshStorageStats() }
    )

    // 7. Модуль "Моя волна" и настроений
    val streamModule: StreamModule = StreamModule(
        scope = viewModelScope,
        api = api,
        uiStateFlow = _uiState,
        onPlayTrack = { tr, upcoming, fromStream -> playbackModule.playTrack(tr, upcoming, fromStream) }
    )

    // 8. Загрузчик библиотеки треков
    val libraryLoaderModule: LibraryLoaderModule = LibraryLoaderModule(
        scope = viewModelScope,
        api = api,
        sessionManager = sessionManager,
        lyricsRepository = lyricsRepository,
        uiStateFlow = _uiState
    )

    // 9. Модуль плейлистов
    val playlistsModule: com.sentinel.music.presentation.main.modules.PlaylistsModule =
        com.sentinel.music.presentation.main.modules.PlaylistsModule(
            scope = viewModelScope,
            api = api,
            uiStateFlow = _uiState
        )

    init {
        libraryLoaderModule.loadInitialData()
        playbackModule.startProgressPolling()
        remoteController.start()
        remoteController.onCommandReceived = { cmd, payload ->
            handleInboundRemoteCommand(cmd, payload)
        }

        viewModelScope.launch {
            remoteController.devices.collect { devs ->
                _uiState.update { it.copy(availableDevices = devs) }
            }
        }

        viewModelScope.launch {
            remoteController.unexpectedDisconnect.collect { droppedDev ->
                val currentActive = _uiState.value.activeDevice
                if (currentActive != null && currentActive.id != droppedDev.id) {
                    return@collect
                }
                val sourceDev = currentActive ?: droppedDev
                val lastTrack = sourceDev.currentTrack
                val lastPos = sourceDev.positionMs
                val rawLastQueue = sourceDev.safeQueue
                val lastQueue = if (lastTrack != null) {
                    RemoteModule.extractUpcomingQueue(lastTrack, rawLastQueue)
                        .ifEmpty { _uiState.value.queue.filterNot { it.id == lastTrack.id } }
                } else emptyList()
                _uiState.update { it.copy(activeDevice = null, isPlaying = false) }
                equalizerManager.clearRemoteEqualizer()
                remoteModule.syncRemoteStateToService(null)
                if (_uiState.value.isPcPlaybackHandoffEnabled && lastTrack != null) {
                    playbackModule.prepareLocalPlayback(
                        track = lastTrack,
                        upcomingList = lastQueue,
                        startPositionMs = lastPos,
                        autoPlay = false // На паузе, ждет нажатия кнопки Play пользователем
                    )
                }
            }
        }

        viewModelScope.launch {
            syncInitialRemoteState()
        }

        viewModelScope.launch {
            remoteController.selectedDevice.collect { dev ->
                _uiState.update { it.copy(activeDevice = dev) }
                if (dev != null) {
                    dev.equalizer?.let { eq ->
                        equalizerManager.applyRemoteEqualizer(eq)
                    }
                    if (dev.limiter != null) {
                        _uiState.update {
                            it.copy(
                                isLoudnessNormalizationEnabled = dev.limiter.isLoudness,
                                currentLimiterMode = dev.limiter.mode
                            )
                        }
                    } else if (dev.equalizer?.currentLimiterMode != null) {
                        _uiState.update {
                            it.copy(currentLimiterMode = dev.equalizer.currentLimiterMode)
                        }
                    }

                    if (dev.currentTrack != null) {
                        val trackChanged = _uiState.value.currentTrack?.id != dev.currentTrack.id
                        val dur = if (dev.durationMs > 0) dev.durationMs else (dev.currentTrack.duration * 1000).toLong().coerceAtLeast(1L)
                        val upcomingQueue = if (dev.queue != null) {
                            RemoteModule.extractUpcomingQueue(dev.currentTrack, dev.safeQueue)
                        } else {
                            _uiState.value.queue
                        }
                        val finalPos = if (trackChanged || dev.isPlaying || dev.positionMs > 0L) dev.positionMs else _uiState.value.currentProgressMs
                        playbackModule.updateLiveProgress(finalPos)
                        _uiState.update {
                            it.copy(
                                currentTrack = dev.currentTrack,
                                isPlaying = dev.isPlaying,
                                currentProgressMs = finalPos,
                                durationMs = dur,
                                queue = upcomingQueue,
                                isLiked = dev.currentTrack.isLiked,
                                isDisliked = dev.currentTrack.isDisliked,
                                isShuffleEnabled = dev.safeIsShuffle,
                                repeatMode = when (dev.safeRepeatMode) {
                                    "one" -> PlaybackRepeatMode.ONE
                                    "all" -> PlaybackRepeatMode.ALL
                                    else -> PlaybackRepeatMode.OFF
                                },
                                lyrics = if (trackChanged) emptyList() else it.lyrics
                            )
                        }
                        val gson = SentinelGson.gson
                        sessionManager.saveLastPlaybackSession(
                            trackJson = gson.toJson(dev.currentTrack),
                            positionMs = finalPos,
                            queueJson = if (upcomingQueue.isNotEmpty()) gson.toJson(upcomingQueue) else sessionManager.lastQueueJson
                        )
                        if (trackChanged && !dev.currentTrack.isPreview && dev.currentTrack.id > 0) {
                            viewModelScope.launch {
                                val lyrics = lyricsRepository.getLyrics(dev.currentTrack.id)
                                if (_uiState.value.currentTrack?.id == dev.currentTrack.id) {
                                    _uiState.update { it.copy(lyrics = lyrics) }
                                }
                            }
                        }
                    }
                    remoteModule.syncRemoteStateToService(dev)
                } else {
                    equalizerManager.clearRemoteEqualizer()
                    remoteModule.syncRemoteStateToService(null)
                }
            }
        }

        viewModelScope.launch {
            equalizerManager.state.collect { eqState ->
                _uiState.update { it.copy(equalizerState = eqState) }
            }
        }

        viewModelScope.launch {
            offlineManager.downloadedTrackIds.collect { ids ->
                _uiState.update { it.copy(downloadedTrackIds = ids) }
            }
        }

        viewModelScope.launch {
            offlineManager.downloadingTrackIds.collect { ids ->
                _uiState.update { it.copy(downloadingTrackIds = ids) }
            }
        }

        viewModelScope.launch {
            remoteController.partyInfo.collect { party ->
                _uiState.update { it.copy(partyInfo = party) }
                val myId = sessionManager.deviceId
                val isGuest = party != null &&
                    party.hostDeviceId != myId &&
                    party.safeMembers.any { it.deviceId == myId }
                if (isGuest && _uiState.value.activeDevice == null && party.currentTrack != null) {
                    val curTrack = _uiState.value.currentTrack
                    if (curTrack?.id != party.currentTrack.id) {
                        playbackModule.prepareLocalPlayback(
                            track = party.currentTrack,
                            upcomingList = emptyList(),
                            startPositionMs = party.computedPositionMs,
                            autoPlay = party.isPlaying
                        )
                    } else {
                        if (_uiState.value.isPlaying != party.isPlaying) {
                            if (party.isPlaying) playbackModule.play() else playbackModule.pause()
                        }
                        val localPos = playbackModule.mediaController?.currentPosition ?: _uiState.value.currentProgressMs
                        if (kotlin.math.abs(localPos - party.computedPositionMs) > 2500L) {
                            playbackModule.seekTo(party.computedPositionMs)
                        }
                    }
                }
            }
        }

        downloadStorageModule.refreshStorageStats()
        refreshPartyStatus()
    }

    // --- Навигация и фильтры ---
    fun setTab(tab: MainTab) = _uiState.update { it.copy(selectedTab = tab) }
    fun setFilter(filter: TrackFilterMode) = _uiState.update { it.copy(trackFilter = filter) }

    // --- Воспроизведение ---
    val liveProgressMs: kotlinx.coroutines.flow.StateFlow<Long> get() = playbackModule.liveProgressMs
    fun bindController(controller: MediaController?) = playbackModule.bindController(controller)
    fun playTrack(track: TrackDto, upcomingList: List<TrackDto>? = null, isFromStream: Boolean = false) =
        playbackModule.playTrack(track, upcomingList, isFromStream)
    fun playTrackNext(track: TrackDto) = playbackModule.playTrackNext(track)
    fun playCandidatePreview(candidate: Map<String, Any?>) =
        playbackModule.playCandidatePreview(candidate)
    fun play() = playbackModule.play()
    fun pause() = playbackModule.pause()
    fun playPause() = playbackModule.playPause()
    fun playNext(customMood: String? = null, customRatio: Float? = null) =
        playbackModule.playNext(customMood, customRatio)
    fun playPrev() = playbackModule.playPrev()
    fun seekTo(positionMs: Long) = playbackModule.seekTo(positionMs)
    fun toggleRepeatMode() = playbackModule.toggleRepeatMode()
    fun toggleShuffleMode() = playbackModule.toggleShuffleMode()
    fun removeFromQueue(index: Int) = playbackModule.removeFromQueue(index)
    fun clearQueue() = playbackModule.clearQueue()

    // --- Реакции ---
    fun updateTrackReaction(trackId: Int, isLiked: Boolean, isDisliked: Boolean) =
        reactionsModule.updateTrackReaction(trackId, isLiked, isDisliked)
    fun toggleLike(targetTrack: TrackDto? = null) = reactionsModule.toggleLike(targetTrack)
    fun toggleDislike(targetTrack: TrackDto? = null) = reactionsModule.toggleDislike(targetTrack)

    // --- Поиск ---
    fun setSearchTab(tab: SearchTab) = searchModule.setSearchTab(tab)
    fun setSearchQuery(query: String) = searchModule.setSearchQuery(query)
    fun clearSearch() = searchModule.clearSearch()
    fun downloadNewCandidate(candidate: Map<String, Any?>, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        searchModule.downloadNewCandidate(candidate, onComplete)
    fun updateReplacedTrack(updatedTrack: TrackDto) = searchModule.updateReplacedTrack(updatedTrack)

    // --- Стриминг и настроения ---
    fun startStream(customMood: String? = null, customRatio: Float? = null) =
        streamModule.startStream(customMood, customRatio)
    fun stopStream() = streamModule.stopStream()
    fun setMood(mood: String) = streamModule.setMood(mood)
    fun playMoodMix(moodKey: String) = streamModule.playMoodMix(moodKey)
    fun selectMoodInLibrary(moodKey: String) = streamModule.selectMoodInLibrary(moodKey)
    fun setDiscoveryRatio(ratio: Float) = streamModule.setDiscoveryRatio(ratio)

    // --- Оффлайн и загрузки ---
    fun toggleDownloadMode() = downloadStorageModule.toggleDownloadMode()
    fun downloadTrack(track: TrackDto, onComplete: ((Boolean) -> Unit)? = null) =
        downloadStorageModule.downloadTrack(track, onComplete)
    fun downloadTracksBatch(tracks: List<TrackDto>) =
        downloadStorageModule.downloadTracksBatch(tracks)
    fun deleteDownloadedTrack(track: TrackDto) = downloadStorageModule.deleteDownloadedTrack(track)
    fun deleteTrackFromServer(
        track: TrackDto,
        deleteFile: Boolean = true,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    api.deleteTrack(track.id, deleteFile = deleteFile)
                }
                _uiState.update { current ->
                    current.copy(
                        tracks = current.tracks.filterNot { it.id == track.id },
                        recentTracks = current.recentTracks.filterNot { it.id == track.id },
                        searchResults = current.searchResults.filterNot { it.id == track.id },
                        queue = current.queue.filterNot { it.id == track.id }
                    )
                }
                offlineManager.deleteTrack(track.id, track.safeAudioFormat)
                AudioCacheManager.invalidateTrack(sessionManager.context, track.id)
                if (_uiState.value.currentTrack?.id == track.id) {
                    if (_uiState.value.queue.isNotEmpty()) {
                        playNext()
                    } else {
                        pause()
                        _uiState.update { it.copy(currentTrack = null) }
                    }
                }
                onComplete(true, "Трек «${track.title}» удален с сервера")
            } catch (e: retrofit2.HttpException) {
                val msg = if (e.code() == 403) {
                    "Ошибка 403: требуются права администратора для удаления с сервера"
                } else {
                    "Ошибка ${e.code()}: не удалось удалить трек"
                }
                onComplete(false, msg)
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Сбой при удалении трека")
            }
        }
    }
    fun startFullDownload(onlyLiked: Boolean = false) = downloadStorageModule.startFullDownload(onlyLiked)
    fun cancelFullDownload() = downloadStorageModule.cancelFullDownload()
    fun setDownloadOnlyOnWifi(enabled: Boolean) = downloadStorageModule.setDownloadOnlyOnWifi(enabled)
    fun setPreloadNextTrack(enabled: Boolean) = downloadStorageModule.setPreloadNextTrack(enabled)
    fun setStreamCacheSizeMb(sizeMb: Int) = downloadStorageModule.setStreamCacheSizeMb(sizeMb)
    fun clearOfflineCache() = downloadStorageModule.clearOfflineCache()
    fun clearStreamCache() = downloadStorageModule.clearStreamCache()
    fun refreshStorageStats() = downloadStorageModule.refreshStorageStats()

    // --- Обработка звука (DSP / EQ / Limiter) ---
    fun setLoudnessNormalization(enabled: Boolean) = dspModule.setLoudnessNormalization(enabled)
    fun setLoudnessTarget(targetLufs: Float) = dspModule.setLoudnessTarget(targetLufs)
    fun setLimiterMode(mode: String) = dspModule.setLimiterMode(mode)
    fun setEqualizerEnabled(enabled: Boolean) = dspModule.setEqualizerEnabled(enabled)
    fun setEqualizerBandLevel(bandIndex: Int, levelDb: Float) = dspModule.setEqualizerBandLevel(bandIndex, levelDb)
    fun setEqualizerPreset(presetName: String) = dspModule.setEqualizerPreset(presetName)
    fun resetEqualizer() = dspModule.resetEqualizer()
    fun setBassBoost(strengthPercent: Int) = dspModule.setBassBoost(strengthPercent)
    fun setVirtualizer(strengthPercent: Int) = dspModule.setVirtualizer(strengthPercent)

    // --- Удаленное воспроизведение и выбор устройств ---
    fun openDevicesDialog() = remoteModule.openDevicesDialog()
    fun closeDevicesDialog() = remoteModule.closeDevicesDialog()
    fun selectPlaybackDevice(device: RemoteDeviceDto?) = remoteModule.selectPlaybackDevice(device)

    // --- Плейлисты ---
    fun loadPlaylists() = playlistsModule.loadPlaylists()
    fun openPlaylist(playlistId: Int) = playlistsModule.openPlaylist(playlistId)
    fun openSmartPlaylist(smart: com.sentinel.music.data.model.SmartPlaylistDto) = playlistsModule.openSmartPlaylist(smart)
    fun closePlaylistDetails() = playlistsModule.closePlaylistDetails()
    fun createPlaylist(title: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        playlistsModule.createPlaylist(title, onComplete)
    fun renamePlaylist(playlistId: Int, newTitle: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        playlistsModule.renamePlaylist(playlistId, newTitle, onComplete)
    fun removeTrackFromPlaylist(playlistId: Int, trackId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        playlistsModule.removeTrackFromPlaylist(playlistId, trackId, onComplete)
    fun deletePlaylist(playlistId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        playlistsModule.deletePlaylist(playlistId, onComplete)

    // --- Party Mode ---
    fun refreshPartyStatus() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.getPartyStatus() }
            }.onSuccess { res ->
                val party = if (res.active) res.party else null
                remoteController.updatePartyInfo(party)
                _uiState.update { it.copy(partyInfo = party) }
            }
        }
    }

    fun createParty(name: String? = null, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    api.createParty(com.sentinel.music.data.model.PartyActionRequest(sessionManager.deviceId, name))
                }
                remoteController.updatePartyInfo(res.party)
                _uiState.update { it.copy(partyInfo = res.party) }
                onComplete(true, "Сессия Party Mode создана")
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Не удалось создать Party Mode")
            }
        }
    }

    fun joinParty(onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    api.joinParty(com.sentinel.music.data.model.PartyActionRequest(sessionManager.deviceId))
                }
                remoteController.updatePartyInfo(res.party)
                _uiState.update { it.copy(partyInfo = res.party) }
                val party = res.party
                if (party?.currentTrack != null && _uiState.value.activeDevice == null) {
                    playbackModule.prepareLocalPlayback(
                        track = party.currentTrack,
                        upcomingList = emptyList(),
                        startPositionMs = party.computedPositionMs,
                        autoPlay = party.isPlaying
                    )
                }
                onComplete(true, "Вы присоединились к Party Mode")
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Активная сессия Party Mode не найдена")
            }
        }
    }

    fun leaveParty(onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    api.leaveParty(com.sentinel.music.data.model.PartyActionRequest(sessionManager.deviceId))
                }
                remoteController.updatePartyInfo(null)
                _uiState.update { it.copy(partyInfo = null) }
                onComplete(true, "Вы вышли из Party Mode")
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Ошибка выхода из Party Mode")
            }
        }
    }

    // --- Сортировка, обновление метаданных и администрирование ---
    fun setSortOrder(order: TrackSortOrder) = libraryLoaderModule.setSortOrder(order)
    fun refreshTrackMetadata(trackId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        libraryLoaderModule.refreshTrackMetadata(trackId, onComplete)

    fun fetchDuplicates(onResult: (List<Map<String, Any?>>, String?) -> Unit) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api.getDuplicates() }
                @Suppress("UNCHECKED_CAST")
                val groups = res["groups"] as? List<Map<String, Any?>> ?: emptyList()
                onResult(groups, null)
            } catch (e: Exception) {
                onResult(emptyList(), e.localizedMessage ?: "Не удалось загрузить дубликаты")
            }
        }
    }

    fun deleteDuplicateTrackIds(trackIds: List<Int>, onComplete: (Boolean, String?) -> Unit) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    api.deleteDuplicateTracks(mapOf("track_ids" to trackIds, "delete_files" to true))
                    trackIds.forEach { dupId ->
                        offlineManager.deleteTrack(dupId)
                        AudioCacheManager.invalidateTrack(sessionManager.context, dupId)
                    }
                }
                downloadStorageModule.refreshStorageStats()
                libraryLoaderModule.loadInitialData()
                onComplete(true, "Дубликаты удалены (${trackIds.size})")
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Ошибка удаления дубликатов")
            }
        }
    }

    fun uploadTrackUri(uri: android.net.Uri, onComplete: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            try {
                val (ok, msg) = withContext(Dispatchers.IO) {
                    val cr = sessionManager.context.contentResolver
                    val mime = cr.getType(uri) ?: "audio/*"
                    var fileName = "track_upload.mp3"
                    var fileSize = -1L
                    cr.query(
                        uri,
                        arrayOf(
                            android.provider.OpenableColumns.DISPLAY_NAME,
                            android.provider.OpenableColumns.SIZE
                        ),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            fileName = c.getString(0) ?: fileName
                            if (!c.isNull(1)) {
                                fileSize = c.getLong(1)
                            }
                        }
                    }
                    // Проверяем доступность чтения файла до начала HTTP-запроса
                    val probeStream = cr.openInputStream(uri)
                        ?: throw java.io.IOException("Не удалось прочитать файл")
                    probeStream.close()

                    val mediaType = mime.toMediaTypeOrNull()
                    val streamingBody = object : okhttp3.RequestBody() {
                        override fun contentType() = mediaType
                        override fun contentLength(): Long = fileSize
                        override fun writeTo(sink: okio.BufferedSink) {
                            val input = cr.openInputStream(uri)
                                ?: throw java.io.IOException("Не удалось открыть поток файла для загрузки")
                            input.use { stream ->
                                val buf = ByteArray(32768)
                                var read: Int
                                while (stream.read(buf).also { read = it } != -1) {
                                    sink.write(buf, 0, read)
                                }
                            }
                        }
                    }
                    val part = MultipartBody.Part.createFormData("files", fileName, streamingBody)
                    val res = api.uploadTrack(part)
                    val failedList = res["failed"] as? List<*>
                    val uploadedCount = (res["total_uploaded"] as? Number)?.toInt()
                    val serverMsg = res["message"] as? String
                    if ((uploadedCount != null && uploadedCount == 0) ||
                        (!failedList.isNullOrEmpty() && (uploadedCount ?: 0) == 0)
                    ) {
                        false to (serverMsg ?: "Сервер отклонил загрузку «$fileName»")
                    } else {
                        true to (serverMsg ?: "Файл «$fileName» отправлен на сервер")
                    }
                }
                if (ok) {
                    libraryLoaderModule.loadInitialData()
                }
                onComplete(ok, msg)
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Ошибка загрузки файла")
            }
        }
    }

    fun applyRemotePlaybackUiState(isPlaying: Boolean? = null, toggle: Boolean = false) {
        val active = _uiState.value.activeDevice ?: return
        val nextPlaying = if (toggle) !_uiState.value.isPlaying else (isPlaying ?: _uiState.value.isPlaying)
        val updatedDev = active.copy(isPlaying = nextPlaying)
        _uiState.update { it.copy(isPlaying = nextPlaying, activeDevice = updatedDev) }
    }

    fun applyRemoteSeekUiState(positionMs: Long) {
        val active = _uiState.value.activeDevice ?: return
        val updatedDev = active.copy(positionMs = positionMs)
        playbackModule.updateLiveProgress(positionMs)
        _uiState.update { it.copy(currentProgressMs = positionMs, activeDevice = updatedDev) }
    }
    fun setPcPlaybackHandoffEnabled(enabled: Boolean) {
        sessionManager.isPcPlaybackHandoffEnabled = enabled
        _uiState.update { it.copy(isPcPlaybackHandoffEnabled = enabled) }
    }

    // --- Загрузка данных медиатеки ---
    fun loadInitialData() = libraryLoaderModule.loadInitialData()
    fun loadMoreRecentTracks() = libraryLoaderModule.loadMoreRecentTracks()
    fun retryConnection() = retryConnectionAfterCertTrust(null)
    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private suspend fun syncInitialRemoteState() {
        val status = remoteController.checkRemoteStatus()
        val gson = SentinelGson.gson
        val myId = sessionManager.deviceId
        if (status != null) {
            val onlineOthers = status.safeOnlineDevices.filter { it.id != myId }
            val playingDevice = onlineOthers.firstOrNull { it.isPlaying && it.currentTrack != null }
            val pc = status.pcDevice?.takeIf { it.id != myId }
                ?: onlineOthers.firstOrNull { it.type.lowercase() in listOf("desktop", "pc", "web") }
                ?: onlineOthers.firstOrNull()
            val autoConnectDevice = playingDevice
                ?: pc?.takeIf { status.isPcOnline && it.isPlaying && it.currentTrack != null }

            _uiState.update {
                it.copy(
                    hasPc = status.hasPc || onlineOthers.isNotEmpty(),
                    isPcOnline = status.isPcOnline || onlineOthers.any { d -> d.type.lowercase() in listOf("desktop", "pc", "web") }
                )
            }
            if (autoConnectDevice != null) {
                val isLocalPlaying = playbackModule.mediaController?.isPlaying == true
                if (!isLocalPlaying) {
                    remoteModule.selectPlaybackDevice(autoConnectDevice)
                }
            } else if (_uiState.value.isPcPlaybackHandoffEnabled && !status.isPcOnline && _uiState.value.currentTrack == null) {
                // ПК выключен, и на телефоне плеер пуст — восстанавливаем последнюю сессию ПК (трек, позицию, очередь)
                val session = status.lastPlaybackSession
                val savedTrack = sessionManager.lastTrackJson?.let {
                    try { gson.fromJson(it, TrackDto::class.java) } catch (_: Exception) { null }
                }
                val trackToRestore = session?.currentTrack ?: savedTrack
                val posToRestore = session?.positionMs ?: sessionManager.lastPositionMs
                val queueToRestore = session?.safeQueue?.takeIf { it.isNotEmpty() } ?: run {
                    val qType = object : com.google.gson.reflect.TypeToken<List<TrackDto>>() {}.type
                    sessionManager.lastQueueJson?.let {
                        try { gson.fromJson<List<TrackDto>>(it, qType) } catch (_: Exception) { null }
                    }
                }
                if (trackToRestore != null) {
                    playbackModule.prepareLocalPlayback(
                        track = trackToRestore,
                        upcomingList = queueToRestore,
                        startPositionMs = posToRestore,
                        autoPlay = false
                    )
                }
            }
        } else if (_uiState.value.isPcPlaybackHandoffEnabled && _uiState.value.currentTrack == null) {
            val savedTrack = sessionManager.lastTrackJson?.let {
                try { gson.fromJson(it, TrackDto::class.java) } catch (_: Exception) { null }
            }
            val qType = object : com.google.gson.reflect.TypeToken<List<TrackDto>>() {}.type
            val savedQueue: List<TrackDto>? = sessionManager.lastQueueJson?.let {
                try { gson.fromJson(it, qType) } catch (_: Exception) { null }
            }
            if (savedTrack != null) {
                playbackModule.prepareLocalPlayback(
                    track = savedTrack,
                    upcomingList = savedQueue,
                    startPositionMs = sessionManager.lastPositionMs,
                    autoPlay = false
                )
            }
        }
    }

    fun retryConnectionAfterCertTrust(host: String? = null) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                NetworkClient.onCertPinUpdated(host)
            }
            remoteController.reconnectNow()
            libraryLoaderModule.loadInitialData()
            playbackModule.recoverPlaybackAfterCertTrust()
            syncInitialRemoteState()
            refreshPartyStatus()
            downloadStorageModule.refreshStorageStats()
            if (_uiState.value.selectedTab == MainTab.PLAYLISTS || _uiState.value.playlists.isEmpty()) {
                playlistsModule.loadPlaylists()
            }
        }
    }

    companion object {
        fun calculateNormalizedVolume(
            gainDb: Double?,
            isEnabled: Boolean = true,
            targetLufs: Float = -14.0f
        ): Float = DspModule.calculateNormalizedVolume(gainDb, isEnabled, targetLufs)
    }

    private fun handleInboundRemoteCommand(cmd: String, payload: JsonObject?) {
        val upperCmd = cmd.uppercase()
        android.util.Log.i("MainViewModel", "Выполнение входящей команды управления: $upperCmd")
        when (upperCmd) {
            "TOGGLE_PLAY" -> {
                playbackModule.playPause()
            }
            "PLAY" -> {
                playbackModule.play()
            }
            "PAUSE" -> {
                playbackModule.pause()
            }
            "NEXT" -> {
                playbackModule.playNext()
            }
            "PREV" -> {
                playbackModule.playPrev()
            }
            "SEEK" -> {
                val posMs = payload?.safeLong("position_ms")
                    ?: payload?.safeDouble("position_seconds")?.times(1000)?.toLong()
                if (posMs != null) {
                    playbackModule.seekTo(posMs)
                }
            }
            "SET_VOLUME" -> {
                val vol = payload?.safeFloat("volume")
                if (vol != null) {
                    val clamped = vol.coerceIn(0f, 1f)
                    runCatching {
                        val am = sessionManager.context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
                        if (am != null) {
                            val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                            val targetVol = kotlin.math.round(clamped * maxVol).toInt().coerceIn(0, maxVol)
                            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, targetVol, 0)
                        }
                    }
                }
            }
            "MUTE", "SET_MUTE" -> {
                val muted = payload?.safeBoolean("is_muted", "muted") ?: !_uiState.value.isMuted
                playbackModule.setMuted(muted)
            }
            "SHUFFLE" -> {
                val explicit = payload?.safeBoolean("is_shuffle")
                if (explicit != null) {
                    playbackModule.setShuffleEnabled(explicit, sendToRemote = false)
                } else {
                    playbackModule.toggleShuffleMode()
                }
            }
            "REPEAT" -> {
                val modeStr = payload?.safeString("repeat_mode")?.lowercase()
                if (modeStr != null) {
                    val mode = when (modeStr) {
                        "one" -> PlaybackRepeatMode.ONE
                        "all" -> PlaybackRepeatMode.ALL
                        else -> PlaybackRepeatMode.OFF
                    }
                    playbackModule.setRepeatModeDirect(mode, sendToRemote = false)
                } else {
                    playbackModule.toggleRepeatMode()
                }
            }
            "SET_QUEUE" -> {
                val queueJson = payload?.safeJsonArray("queue")
                val trackId = payload?.safeInt("track_id")
                if (queueJson != null) {
                    val gson = SentinelGson.gson
                    val qList = queueJson.mapNotNull { el ->
                        runCatching { gson.fromJson(el, TrackDto::class.java) }.getOrNull()
                    }
                    playbackModule.applyInboundQueue(qList, trackId)
                }
            }
            "SET_EQUALIZER" -> {
                dspModule.applyInboundEqualizer(payload)
            }
            "SET_LIMITER" -> {
                dspModule.applyInboundLimiter(payload)
            }
            "START_FLOW" -> {
                val mood = payload?.safeString("mood") ?: "default"
                val ratio = payload?.safeFloat("discovery_ratio") ?: 0.2f
                if (_uiState.value.activeDevice != null) {
                    _uiState.update { it.copy(activeDevice = null) }
                    remoteController.selectDevice(null)
                }
                streamModule.startStream(customMood = mood, customRatio = ratio)
            }
            "PLAY_TRACK", "PREPARE_TRACK", "TRANSFER_PLAYBACK" -> {
                val trackJson = payload?.getNonNull("track")
                val autoPlay = payload?.safeBoolean("auto_play") ?: (upperCmd == "PLAY_TRACK")
                val posMs = payload?.safeLong("position_ms")
                    ?: payload?.safeDouble("position_seconds")?.times(1000)?.toLong()
                    ?: 0L
                val queueJson = payload?.safeJsonArray("queue")
                val gson = SentinelGson.gson
                val queue = queueJson?.mapNotNull { el ->
                    runCatching { gson.fromJson(el, TrackDto::class.java) }.getOrNull()
                }

                if (trackJson != null) {
                    try {
                        val track = gson.fromJson(trackJson, TrackDto::class.java)
                        if (track != null) {
                            if (_uiState.value.activeDevice != null) {
                                _uiState.update { it.copy(activeDevice = null) }
                                remoteController.selectDevice(null)
                            }
                            playbackModule.prepareLocalPlayback(
                                track = track,
                                upcomingList = queue?.let { RemoteModule.extractUpcomingQueue(track, it) },
                                startPositionMs = posMs,
                                autoPlay = autoPlay
                            )
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("MainViewModel", "Ошибка разбора трека для удаленного воспроизведения: ${e.message}")
                    }
                }
            }
            "SET_REACTION" -> {
                val trackId = payload?.safeInt("track_id")
                val isLiked = payload?.safeBoolean("is_liked") ?: false
                val isDisliked = payload?.safeBoolean("is_disliked") ?: false
                if (trackId != null) {
                    reactionsModule.updateTrackReaction(trackId, isLiked, isDisliked)
                }
            }
        }
    }

    private var appUpdateCheckJob: kotlinx.coroutines.Job? = null
    private var appUpdateDownloadJob: kotlinx.coroutines.Job? = null

    fun checkForAppUpdates(force: Boolean = false) {
        val currentState = _uiState.value.appUpdate
        if (currentState.isChecking) return
        val now = System.currentTimeMillis()
        val cooldownMs = 15L * 60L * 1000L
        if (!force && currentState.hasChecked && (now - currentState.lastCheckedAtMs) < cooldownMs) {
            return
        }

        val appContext = sessionManager.context.applicationContext
        val currentVersion = runCatching {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.6"

        appUpdateCheckJob?.cancel()
        appUpdateCheckJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    appUpdate = it.appUpdate.copy(
                        isChecking = true,
                        checkMessage = "Проверка обновлений на GitHub..."
                    )
                )
            }
            try {
                val (code, body) = withContext(Dispatchers.IO) {
                    com.sentinel.music.data.update.AppUpdateHelper.fetchPinnedText(
                        url = com.sentinel.music.data.update.AppUpdateHelper.GITHUB_LATEST_RELEASE_URL,
                        headers = mapOf("Accept" to "application/vnd.github.v3+json")
                    )
                }
                if (code in 200..299) {
                    val release = com.sentinel.music.data.update.AppUpdateHelper.parseGithubReleaseJson(body)
                    if (com.sentinel.music.data.update.AppUpdateHelper.isNewerAppVersion(release.version, currentVersion)) {
                        var resolvedSha256 = release.expectedSha256
                        if (resolvedSha256 == null && release.sha256AssetUrl != null) {
                            resolvedSha256 = withContext(Dispatchers.IO) {
                                runCatching {
                                    val (shaCode, shaBody) = com.sentinel.music.data.update.AppUpdateHelper.fetchPinnedText(
                                        url = release.sha256AssetUrl
                                    )
                                    if (shaCode in 200..299) {
                                        com.sentinel.music.data.update.AppUpdateHelper.parseSha256FromText(
                                            shaBody,
                                            release.apkFileName
                                        )
                                    } else null
                                }.getOrNull()
                            }
                        }

                        val blockedReason = when {
                            release.apkUrl == null -> "В релизе v${release.version} не найден доверенный APK на GitHub"
                            resolvedSha256 == null -> "В релизе v${release.version} отсутствует контрольная сумма SHA-256 — установка APK заблокирована"
                            else -> null
                        }

                        _uiState.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    isChecking = false,
                                    hasChecked = true,
                                    lastCheckedAtMs = System.currentTimeMillis(),
                                    availableVersion = release.version,
                                    downloadUrl = if (resolvedSha256 != null) release.apkUrl else null,
                                    releasePageUrl = release.htmlUrl,
                                    expectedSha256 = resolvedSha256,
                                    checkMessage = "Доступно обновление: v${release.version}!",
                                    downloadStatusText = blockedReason
                                )
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    isChecking = false,
                                    hasChecked = true,
                                    lastCheckedAtMs = System.currentTimeMillis(),
                                    availableVersion = null,
                                    downloadUrl = null,
                                    releasePageUrl = release.htmlUrl,
                                    expectedSha256 = null,
                                    checkMessage = "У вас установлена актуальная версия (v$currentVersion)",
                                    downloadStatusText = null
                                )
                            )
                        }
                    }
                } else if (code == 404) {
                    _uiState.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                isChecking = false,
                                hasChecked = true,
                                lastCheckedAtMs = System.currentTimeMillis(),
                                availableVersion = null,
                                downloadUrl = null,
                                expectedSha256 = null,
                                checkMessage = "Релизов пока нет. У вас актуальная версия."
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                isChecking = false,
                                hasChecked = true,
                                lastCheckedAtMs = System.currentTimeMillis(),
                                checkMessage = "Не удалось проверить обновления (HTTP $code)"
                            )
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            isChecking = false,
                            hasChecked = true,
                            lastCheckedAtMs = System.currentTimeMillis(),
                            checkMessage = "Не удалось связаться с GitHub: ${e.message ?: "ошибка сети"}"
                        )
                    )
                }
            }
        }
    }

    fun startInAppUpdate(launcherContext: android.content.Context) {
        val updateState = _uiState.value.appUpdate
        if (updateState.isDownloading) return

        val apkUrl = updateState.downloadUrl
        val version = updateState.availableVersion
        val expectedSha256 = com.sentinel.music.data.update.AppUpdateHelper.normalizeSha256Hex(updateState.expectedSha256)
        if (apkUrl.isNullOrBlank() || version.isNullOrBlank() || expectedSha256 == null) {
            _uiState.update {
                it.copy(
                    appUpdate = it.appUpdate.copy(
                        downloadStatusText = "Отсутствует проверенный APK или контрольная сумма SHA-256 — установка отклонена"
                    )
                )
            }
            return
        }

        val appContext = sessionManager.context.applicationContext
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            if (!appContext.packageManager.canRequestPackageInstalls()) {
                val permIntent = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:${appContext.packageName}")
                ).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                launcherContext.startActivity(permIntent)
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            downloadStatusText = "Разрешите установку из источника и повторите"
                        )
                    )
                }
                return
            }
        }

        appUpdateDownloadJob?.cancel()
        appUpdateDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    appUpdate = it.appUpdate.copy(
                        isDownloading = true,
                        downloadProgress = 0f,
                        downloadStatusText = "Подключение к GitHub..."
                    )
                )
            }
            var targetFile: java.io.File? = null
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    val updateDir = java.io.File(appContext.cacheDir, "updates")
                    if (!updateDir.exists()) updateDir.mkdirs()
                    updateDir.listFiles()?.forEach { old -> old.delete() }
                    val destFile = java.io.File(updateDir, "Sentinel-Music-v$version.apk")
                    targetFile = destFile

                    val conn = com.sentinel.music.data.update.AppUpdateHelper.openPinnedGithubConnection(apkUrl)
                    try {
                        val responseCode = conn.responseCode
                        if (responseCode !in 200..299) {
                            throw java.io.IOException("HTTP $responseCode")
                        }
                        val totalLength = conn.contentLengthLong
                        conn.inputStream.use { input ->
                            destFile.outputStream().use { output ->
                                val buffer = ByteArray(32768)
                                var bytesRead: Int
                                var totalBytesRead = 0L
                                var lastUiPercent = -1
                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) {
                                        throw kotlinx.coroutines.CancellationException()
                                    }
                                    output.write(buffer, 0, bytesRead)
                                    totalBytesRead += bytesRead
                                    if (totalLength > 0) {
                                        val prog = (totalBytesRead.toFloat() / totalLength.toFloat()).coerceIn(0f, 1f)
                                        val pct = (prog * 100f).toInt()
                                        if (pct != lastUiPercent) {
                                            lastUiPercent = pct
                                            val mbRead = totalBytesRead / (1024f * 1024f)
                                            val mbTotal = totalLength / (1024f * 1024f)
                                            val msg = String.format(
                                                java.util.Locale.US,
                                                "Загрузка: %.1f МБ / %.1f МБ (%d%%)",
                                                mbRead,
                                                mbTotal,
                                                pct
                                            )
                                            _uiState.update {
                                                it.copy(
                                                    appUpdate = it.appUpdate.copy(
                                                        downloadProgress = prog,
                                                        downloadStatusText = msg
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    destFile
                }

                val verifyError = withContext(Dispatchers.IO) {
                    com.sentinel.music.data.update.AppUpdateHelper.verifyApkFileAndSignatures(
                        context = appContext,
                        apkFile = apkFile,
                        expectedSha256 = expectedSha256
                    )
                }
                if (verifyError != null) {
                    withContext(Dispatchers.IO) { apkFile.delete() }
                    _uiState.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                isDownloading = false,
                                downloadStatusText = verifyError
                            )
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            downloadProgress = 1f,
                            downloadStatusText = "Запуск установщика..."
                        )
                    )
                }
                kotlinx.coroutines.delay(200)

                val apkUri = androidx.core.content.FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                launcherContext.startActivity(installIntent)
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            isDownloading = false,
                            downloadStatusText = "Установщик запущен"
                        )
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                targetFile?.delete()
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            isDownloading = false,
                            downloadStatusText = "Загрузка обновления отменена"
                        )
                    )
                }
                throw e
            } catch (e: Exception) {
                targetFile?.delete()
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            isDownloading = false,
                            downloadStatusText = "Ошибка загрузки: ${e.message}"
                        )
                    )
                }
            }
        }
    }

    override fun onCleared() {
        remoteController.stop()
        playbackModule.release()
        searchModule.cancelAll()
        downloadStorageModule.cancelAll()
        super.onCleared()
    }
}
