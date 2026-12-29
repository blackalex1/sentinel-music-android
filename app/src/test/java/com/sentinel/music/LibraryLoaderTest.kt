package com.sentinel.music

import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.TrackSortOrder
import com.sentinel.music.presentation.main.modules.DspModule
import com.sentinel.music.presentation.main.modules.LibraryLoaderModule
import com.sentinel.music.presentation.main.modules.PlaybackModule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryLoaderTest {

    @Test
    fun `loadInitialData reuses recent tracks and precomputes moodCounts on default RECENT sort`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val allServerTracks = (1..75).map { id ->
            TrackDto(
                id = id,
                title = "Track $id",
                artist = "Artist $id",
                duration = 180.0,
                bpm = if (id <= 20) 130f else 85f,
                valence = if (id > 20) 0.35f else 0.7f,
                danceability = if (id <= 20) 0.8f else 0.5f,
                loudnessLufs = if (id <= 20) -6.0f else -11.0f,
                energy = if (id <= 20) 0.9f else 0.5f
            )
        }
        val recentCalls = mutableListOf<Pair<Int, Int>>()

        val api = object : FakeMusicApiService() {
            override suspend fun getTracksCount(mood: String?): Map<String, Int> = mapOf("count" to 75)

            override suspend fun getTracks(limit: Int, offset: Int, sort: String): List<TrackDto> {
                if (offset > 0) return emptyList()
                return listOf(allServerTracks.first()) + allServerTracks
            }

            override suspend fun getRecentTracks(limit: Int, offset: Int): List<TrackDto> {
                recentCalls.add(limit to offset)
                return emptyList()
            }
        }

        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences())
        val offline = OfflineManager(ctx, "https://localhost:8000")
        val lyrics = LyricsRepository(ctx, api, offline)
        val uiState = MutableStateFlow(MainUiState(trackSortOrder = TrackSortOrder.RECENT))
        val loader = LibraryLoaderModule(this, api, sm, lyrics, uiState, ioDispatcher = dispatcher)

        loader.loadInitialData()
        advanceUntilIdle()

        assertEquals(75, uiState.value.tracks.size)
        assertEquals(75, uiState.value.recentTracks.size)
        assertFalse(uiState.value.hasMoreRecents)
        assertTrue(recentCalls.isEmpty())
        assertEquals(20, uiState.value.moodCounts.energy)
        assertEquals(55, uiState.value.moodCounts.chill)
        assertEquals(20, uiState.value.moodCounts.happy)
        assertEquals(55, uiState.value.moodCounts.sad)
    }

    @Test
    fun `loadInitialData and loadMoreRecentTracks paginate 50 items per page when non-RECENT sort active`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val allServerTracks = (1..75).map { id ->
            TrackDto(id = id, title = "Track $id", artist = "Artist $id", duration = 180.0)
        }
        val recentCalls = mutableListOf<Pair<Int, Int>>()

        val api = object : FakeMusicApiService() {
            override suspend fun getTracksCount(mood: String?): Map<String, Int> = mapOf("count" to 75)

            override suspend fun getTracks(limit: Int, offset: Int, sort: String): List<TrackDto> {
                if (offset > 0) return emptyList()
                return listOf(allServerTracks.first()) + allServerTracks
            }

            override suspend fun getRecentTracks(limit: Int, offset: Int): List<TrackDto> {
                recentCalls.add(limit to offset)
                val end = (offset + limit).coerceAtMost(allServerTracks.size)
                if (offset >= allServerTracks.size) return emptyList()
                val page = allServerTracks.subList(offset, end)
                return if (offset == 50) listOf(allServerTracks[49]) + page else page
            }
        }

        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences())
        val offline = OfflineManager(ctx, "https://localhost:8000")
        val lyrics = LyricsRepository(ctx, api, offline)
        val uiState = MutableStateFlow(MainUiState(trackSortOrder = TrackSortOrder.TITLE))
        val loader = LibraryLoaderModule(this, api, sm, lyrics, uiState, ioDispatcher = dispatcher)

        loader.loadInitialData()
        advanceUntilIdle()

        assertEquals(75, uiState.value.tracks.size)
        assertEquals(50, uiState.value.recentTracks.size)
        assertTrue(uiState.value.hasMoreRecents)
        assertFalse(uiState.value.isLoadingMoreRecents)
        assertEquals(listOf(50 to 0), recentCalls)

        loader.loadMoreRecentTracks()
        advanceUntilIdle()

        assertEquals(75, uiState.value.recentTracks.size)
        assertEquals((1..75).toList(), uiState.value.recentTracks.map { it.id })
        assertFalse(uiState.value.hasMoreRecents)
        assertFalse(uiState.value.isLoadingMoreRecents)
        assertEquals(listOf(50 to 0, 50 to 50), recentCalls)

        loader.loadMoreRecentTracks()
        advanceUntilIdle()
        assertEquals(2, recentCalls.size)
    }

    @Test
    fun `progress polling updates liveProgressMs without emitting new MainUiState copies`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences()).apply {
            saveSession("https://music.example.org:8443", "tok", "alex", true)
        }
        val api = FakeMusicApiService()
        val offline = OfflineManager(ctx, sm.serverUrl)
        val lyrics = LyricsRepository(ctx, api, offline)
        val rc = RemoteController(sm, api, dispatcher)
        val eq = EqualizerManager.createForTest(ctx, FakeSharedPreferences())
        val track = TrackDto(id = 10, title = "Song", artist = "Art", duration = 200.0)
        val initial = MainUiState(
            activeDevice = RemoteDeviceDto(id = "pc_1", name = "PC", type = "desktop", isPlaying = true, currentTrack = track),
            currentTrack = track,
            isPlaying = true,
            currentProgressMs = 1_000L,
            durationMs = 200_000L
        )
        val uiState = MutableStateFlow(initial)
        val dsp = DspModule(sm, eq, rc, uiState) { null }
        val playback = PlaybackModule(
            scope = backgroundScope,
            api = api,
            sessionManager = sm,
            offlineManager = offline,
            lyricsRepository = lyrics,
            remoteController = rc,
            dspModule = dsp,
            uiStateFlow = uiState,
            onSyncRemoteState = {},
            onStreamNext = { _, _ -> }
        )

        playback.updateLiveProgress(1_000L)
        val stateBefore = uiState.value

        playback.startProgressPolling()
        advanceTimeBy(1_600L)
        runCurrent()

        assertTrue(playback.liveProgressMs.value > 1_000L)
        // MainUiState не должен пересоздаваться на тиках прогресса (чтобы списки не перекомпозились)
        assertSame(stateBefore, uiState.value)
        playback.release()
    }
}
