package com.sentinel.music.presentation.main.modules

import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.SearchTab
import com.sentinel.music.presentation.main.TrackFilterMode
import com.sentinel.music.presentation.navigation.MainTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.TimeZone

/**
 * Модуль потокового радио "Моя волна", выбора настроений, умных миксов и контекста сессии.
 */
class StreamModule(
    private val scope: CoroutineScope,
    private val api: MusicApiService,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val onPlayTrack: (TrackDto, List<TrackDto>?, Boolean) -> Unit
) {
    private val recentIds = ArrayDeque<Int>(32)
    private val skippedArtists = ArrayDeque<String>(12)
    private var consecutiveArtist: String? = null
    private var consecutiveCount: Int = 0

    fun recordTrackPlayed(track: TrackDto) {
        if (track.id > 0 && !track.isPreview) {
            recentIds.remove(track.id)
            recentIds.addLast(track.id)
            while (recentIds.size > 30) {
                recentIds.removeFirst()
            }
        }
        val artistName = track.artist.trim()
        if (artistName.isNotEmpty()) {
            if (artistName.equals(consecutiveArtist, ignoreCase = true)) {
                consecutiveCount++
            } else {
                consecutiveArtist = artistName
                consecutiveCount = 1
            }
        }
    }

    fun recordSkippedArtist(artist: String?) {
        val clean = artist?.trim().orEmpty()
        if (clean.isEmpty()) return
        skippedArtists.removeAll { it.equals(clean, ignoreCase = true) }
        skippedArtists.addLast(clean)
        while (skippedArtists.size > 10) {
            skippedArtists.removeFirst()
        }
    }

    fun startStream(customMood: String? = null, customRatio: Float? = null) {
        val state = uiStateFlow.value
        val activeMood = (customMood ?: state.selectedMood).let {
            if (it in setOf("default", "energy", "chill", "happy", "sad")) it else "default"
        }
        val ratio = customRatio ?: state.selectedDiscoveryRatio
        uiStateFlow.update {
            it.copy(
                isStreamActive = true,
                selectedMood = activeMood,
                selectedDiscoveryRatio = ratio,
                queue = emptyList()
            )
        }
        val tzOffsetMin = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
        val recentParam = recentIds.joinToString(",").takeIf { it.isNotBlank() }
        val skippedParam = skippedArtists.joinToString(",").takeIf { it.isNotBlank() }

        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    api.getNextStreamTrack(
                        currentTrackId = state.currentTrack?.id?.takeIf { it > 0 },
                        mood = activeMood,
                        discoveryRatio = ratio,
                        recentIds = recentParam,
                        consecutiveArtist = consecutiveArtist,
                        consecutiveCount = consecutiveCount,
                        skippedArtists = skippedParam,
                        tzOffsetMinutes = tzOffsetMin
                    )
                }
                recordTrackPlayed(next)
                onPlayTrack(next, null, true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("StreamModule", "Ошибка загрузки трека волны: ${e.message}")
                uiStateFlow.update { cur ->
                    cur.copy(
                        isStreamActive = cur.currentTrack != null && cur.isStreamActive,
                        errorMessage = "Не удалось загрузить трек волны: ${e.localizedMessage ?: "ошибка сети"}"
                    )
                }
            }
        }
    }

    fun stopStream() {
        uiStateFlow.update { it.copy(isStreamActive = false) }
    }

    fun setMood(mood: String) {
        uiStateFlow.update { it.copy(selectedMood = mood) }
        if (uiStateFlow.value.isStreamActive) {
            startStream(customMood = mood)
        }
    }

    fun playMoodMix(moodKey: String) {
        val moodTracks = uiStateFlow.value.tracks.filter { it.matchesMood(moodKey) }.shuffled()
        if (moodTracks.isNotEmpty()) {
            onPlayTrack(moodTracks.first(), moodTracks.drop(1), false)
        } else {
            startStream(customMood = moodKey)
        }
    }

    fun selectMoodInLibrary(moodKey: String) {
        val filterMode = when (moodKey) {
            "energy" -> TrackFilterMode.MOOD_ENERGY
            "chill" -> TrackFilterMode.MOOD_CHILL
            "happy" -> TrackFilterMode.MOOD_HAPPY
            "sad" -> TrackFilterMode.MOOD_SAD
            else -> TrackFilterMode.ALL
        }
        uiStateFlow.update {
            it.copy(
                selectedTab = MainTab.TRACKS,
                trackFilter = filterMode,
                searchTab = SearchTab.LIBRARY
            )
        }
    }

    fun setDiscoveryRatio(ratio: Float) {
        uiStateFlow.update { it.copy(selectedDiscoveryRatio = ratio) }
        if (uiStateFlow.value.isStreamActive) {
            startStream(customRatio = ratio)
        }
    }
}
