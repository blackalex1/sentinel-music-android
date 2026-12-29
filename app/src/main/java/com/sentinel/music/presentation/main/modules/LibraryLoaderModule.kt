package com.sentinel.music.presentation.main.modules

import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.MoodCountsSummary
import com.sentinel.music.presentation.main.TrackSortOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Модуль начальной и пакетной загрузки треков медиатеки пользователя с сервера
 */
class LibraryLoaderModule(
    private val scope: CoroutineScope,
    private val api: MusicApiService,
    private val sessionManager: SessionManager,
    private val lyricsRepository: LyricsRepository,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    companion object {
        const val RECENT_PAGE_SIZE = 50

        fun computeMoodCounts(tracks: List<TrackDto>): MoodCountsSummary {
            var energy = 0
            var chill = 0
            var happy = 0
            var sad = 0
            for (i in 0 until tracks.size) {
                val track = tracks[i]
                if (track.matchesMood("energy")) energy++
                if (track.matchesMood("chill")) chill++
                if (track.matchesMood("happy")) happy++
                if (track.matchesMood("sad")) sad++
            }
            return MoodCountsSummary(
                energy = energy,
                chill = chill,
                happy = happy,
                sad = sad
            )
        }
    }

    fun loadInitialData() {
        val currentSort = uiStateFlow.value.trackSortOrder.apiParam
        val isRecentSort = currentSort == TrackSortOrder.RECENT.apiParam
        uiStateFlow.update { it.copy(errorMessage = null) }
        scope.launch {
            // 0. Синхронизируем актуальные данные профиля пользователя (username, isAdmin) с сервера
            try {
                val profile = withContext(ioDispatcher) { api.getMe() }
                sessionManager.username = profile.username
                sessionManager.isAdmin = profile.isAdmin
                uiStateFlow.update {
                    it.copy(
                        currentUsername = profile.username,
                        isCurrentUserAdmin = profile.isAdmin
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LibraryLoader", "Не удалось обновить профиль: ${e.message}")
            }

            // 1. Загружаем точное количество треков на сервере (/api/tracks/count)
            var serverTotal = 0
            try {
                val countRes = withContext(ioDispatcher) { api.getTracksCount() }
                serverTotal = countRes["count"] ?: 0
                if (serverTotal > 0) {
                    uiStateFlow.update { it.copy(totalServerTracksCount = serverTotal) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LibraryLoader", "Не удалось загрузить счетчик треков: ${e.message}")
            }

            // 2. Загружаем все треки медиатеки порциями по 5000 и считаем настроения вне главного потока
            var loadedAllTracks = false
            try {
                val batchSize = 5000
                var currentOffset = 0
                val loadedList = mutableListOf<TrackDto>()
                val seenTrackIds = HashSet<Int>()

                val (firstBatch, initialCounts, snapshotFirst) = withContext(ioDispatcher) {
                    val batch = api.getTracks(limit = batchSize, offset = currentOffset, sort = currentSort)
                    batch.forEach { if (seenTrackIds.add(it.id)) loadedList.add(it) }
                    val snap = loadedList.toList()
                    Triple(batch, computeMoodCounts(snap), snap)
                }
                loadedAllTracks = true
                val effectiveTotal = if (serverTotal > 0) serverTotal else snapshotFirst.size

                uiStateFlow.update {
                    it.copy(
                        tracks = snapshotFirst,
                        moodCounts = initialCounts,
                        recentTracks = if (isRecentSort) snapshotFirst else it.recentTracks,
                        hasMoreRecents = if (isRecentSort) false else it.hasMoreRecents,
                        isLoadingMoreRecents = if (isRecentSort) false else it.isLoadingMoreRecents,
                        isLoadingTracks = false,
                        totalServerTracksCount = effectiveTotal,
                        errorMessage = null
                    )
                }

                // Если треков на сервере больше 5000, догружаем оставшиеся в фоне
                while (firstBatch.size == batchSize && (serverTotal == 0 || loadedList.size < serverTotal)) {
                    currentOffset += batchSize
                    val (nextBatch, updatedCounts, snapshotNext) = withContext(ioDispatcher) {
                        val batch = api.getTracks(limit = batchSize, offset = currentOffset, sort = currentSort)
                        if (batch.isEmpty()) {
                            Triple(batch, computeMoodCounts(loadedList), loadedList.toList())
                        } else {
                            batch.forEach { if (seenTrackIds.add(it.id)) loadedList.add(it) }
                            val snap = loadedList.toList()
                            Triple(batch, computeMoodCounts(snap), snap)
                        }
                    }
                    if (nextBatch.isEmpty()) break
                    uiStateFlow.update {
                        it.copy(
                            tracks = snapshotNext,
                            moodCounts = updatedCounts,
                            recentTracks = if (isRecentSort) snapshotNext else it.recentTracks,
                            totalServerTracksCount = maxOf(serverTotal, snapshotNext.size)
                        )
                    }
                    if (nextBatch.size < batchSize) break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LibraryLoader", "Ошибка загрузки списка треков: ${e.message}")
                val formatted = com.sentinel.music.presentation.auth.formatConnectErrorMessage(
                    e = e,
                    targetUrl = sessionManager.serverUrl
                )
                uiStateFlow.update { it.copy(isLoadingTracks = false, errorMessage = formatted) }
            }

            // 3. Отдельный /api/tracks/recent нужен только при нестандартной сортировке на вкладке «Треки» или фоллбэке
            if (!isRecentSort || !loadedAllTracks) {
                try {
                    val recents = withContext(ioDispatcher) {
                        api.getRecentTracks(limit = RECENT_PAGE_SIZE, offset = 0)
                    }.distinctBy { it.id }
                    val knownTotal = maxOf(serverTotal, uiStateFlow.value.totalServerTracksCount)
                    val hasMore = recents.size >= RECENT_PAGE_SIZE && (knownTotal == 0 || recents.size < knownTotal)
                    uiStateFlow.update {
                        it.copy(
                            recentTracks = recents,
                            hasMoreRecents = hasMore,
                            isLoadingMoreRecents = false
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("LibraryLoader", "Не удалось загрузить недавние треки: ${e.message}")
                }
            }
        }
    }

    /**
     * Бесконечная постраничная дозагрузка недавних треков на Главной (по RECENT_PAGE_SIZE).
     */
    fun loadMoreRecentTracks() {
        val snapshot = uiStateFlow.value
        if (snapshot.isLoadingMoreRecents || !snapshot.hasMoreRecents || snapshot.isLoadingTracks) return

        val requestOffset = snapshot.recentTracks.size
        uiStateFlow.update { it.copy(isLoadingMoreRecents = true) }

        scope.launch {
            try {
                val nextPage = withContext(ioDispatcher) {
                    api.getRecentTracks(limit = RECENT_PAGE_SIZE, offset = requestOffset)
                }
                uiStateFlow.update { cur ->
                    val existingIds = cur.recentTracks.asSequence().map { it.id }.toHashSet()
                    val appended = nextPage.filter { existingIds.add(it.id) }
                    val merged = cur.recentTracks + appended
                    val moreAvailable = nextPage.size >= RECENT_PAGE_SIZE &&
                        (cur.totalServerTracksCount == 0 || merged.size < cur.totalServerTracksCount)
                    cur.copy(
                        recentTracks = merged,
                        isLoadingMoreRecents = false,
                        hasMoreRecents = moreAvailable
                    )
                }
            } catch (e: CancellationException) {
                uiStateFlow.update { it.copy(isLoadingMoreRecents = false) }
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LibraryLoader", "Ошибка дозагрузки недавних треков: ${e.message}")
                uiStateFlow.update { it.copy(isLoadingMoreRecents = false) }
            }
        }
    }

    fun setSortOrder(order: TrackSortOrder) {
        if (uiStateFlow.value.trackSortOrder == order) return
        uiStateFlow.update { it.copy(trackSortOrder = order) }
        loadInitialData()
    }

    fun refreshTrackMetadata(trackId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        if (trackId <= 0) return
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    runCatching { api.refreshTrackCover(trackId) }
                    runCatching { api.refreshTrackLyrics(trackId) }
                }
                lyricsRepository.invalidateTrack(trackId)
                com.sentinel.music.presentation.components.media.TrackCoverCache.invalidateTrack(
                    context = sessionManager.context,
                    trackId = trackId,
                    serverUrl = sessionManager.serverUrl
                )
                if (uiStateFlow.value.currentTrack?.id == trackId) {
                    val freshLyrics = lyricsRepository.getLyrics(trackId)
                    if (uiStateFlow.value.currentTrack?.id == trackId) {
                        uiStateFlow.update { it.copy(lyrics = freshLyrics) }
                    }
                }
                onComplete(true, "Обложка и текст трека обновлены")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Не удалось обновить метаданные")
            }
        }
    }
}
