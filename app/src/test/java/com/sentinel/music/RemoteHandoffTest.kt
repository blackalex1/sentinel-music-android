package com.sentinel.music

import com.sentinel.music.data.model.PartyInfoDto
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.RemoteLimiterDto
import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.model.safeBoolean
import com.sentinel.music.data.model.safeInt
import com.sentinel.music.data.model.safeLong
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.repository.LyricsRepository
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.modules.RemoteModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteHandoffTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createEnv(initialState: MainUiState = MainUiState()): HandoffEnv {
        val ctx = FakeContext()
        val prefs = FakeSharedPreferences()
        val securePrefs = FakeSharedPreferences()
        val sessionManager = SessionManager(ctx, prefs, securePrefs).apply {
            saveSession("https://music.example.org:8443", "tok_test", "alex", true)
        }
        val api = FakeMusicApiService()
        val offlineManager = OfflineManager(ctx, sessionManager.serverUrl)
        val lyricsRepository = LyricsRepository(ctx, api, offlineManager)
        val equalizerManager = EqualizerManager.createForTest(ctx, FakeSharedPreferences())
        val remoteController = RemoteController(sessionManager, api, testDispatcher)
        val uiStateFlow = MutableStateFlow(initialState)
        val preparedCalls = mutableListOf<PreparedPlaybackCall>()
        val scope = TestScope(testDispatcher)
        val remoteModule = RemoteModule(
            scope = scope,
            sessionManager = sessionManager,
            remoteController = remoteController,
            equalizerManager = equalizerManager,
            lyricsRepository = lyricsRepository,
            uiStateFlow = uiStateFlow,
            getMediaController = { null },
            onPrepareLocalPlayback = { tr, q, pos, autoPlay ->
                preparedCalls.add(PreparedPlaybackCall(tr, q, pos, autoPlay))
            }
        )
        return HandoffEnv(api, uiStateFlow, remoteController, remoteModule, preparedCalls, scope)
    }

    private data class PreparedPlaybackCall(
        val track: TrackDto,
        val queue: List<TrackDto>?,
        val posMs: Long,
        val autoPlay: Boolean
    )

    private data class HandoffEnv(
        val api: FakeMusicApiService,
        val stateFlow: MutableStateFlow<MainUiState>,
        val remoteController: RemoteController,
        val remoteModule: RemoteModule,
        val preparedCalls: MutableList<PreparedPlaybackCall>,
        val scope: TestScope
    )

    @Test
    fun `priority 1 local playing overrides even playing target speaker with autoPlay true`() = runTest(testDispatcher) {
        val phoneTrack = TrackDto(id = 10, title = "Phone Song", artist = "Phone Artist", duration = 200.0, isLiked = true)
        val upcomingTrack = TrackDto(id = 11, title = "Next Phone Song", artist = "Artist B", duration = 180.0)
        val speakerTrack = TrackDto(id = 20, title = "Speaker Old Song", artist = "Speaker Artist", duration = 220.0)

        val env = createEnv(
            MainUiState(
                currentTrack = phoneTrack,
                queue = listOf(upcomingTrack),
                isPlaying = true,
                currentProgressMs = 45_000L,
                isPcPlaybackHandoffEnabled = true
            )
        )
        val speaker = RemoteDeviceDto(
            id = "station_1",
            name = "Станция Макс",
            type = "station",
            isPlaying = true,
            currentTrack = speakerTrack,
            positionMs = 12_000L
        )

        env.remoteModule.selectPlaybackDevice(speaker)
        env.scope.advanceUntilIdle()
        advanceUntilIdle()

        assertEquals(speaker.id, env.stateFlow.value.activeDevice?.id)
        assertEquals(10, env.stateFlow.value.currentTrack?.id)
        assertTrue(env.stateFlow.value.isPlaying)
        assertEquals(45_000L, env.stateFlow.value.currentProgressMs)

        val cmd = env.api.recordedRemoteCommands.lastOrNull()
        assertEquals("PREPARE_TRACK", cmd?.command)
        assertEquals("station_1", cmd?.targetDeviceId)
        assertEquals(true, cmd?.payload?.get("auto_play"))
        assertEquals(45_000L, cmd?.payload?.get("position_ms"))
    }

    @Test
    fun `priority 2 local paused adopts paused target speaker track without transfer`() = runTest(testDispatcher) {
        val phonePausedTrack = TrackDto(id = 10, title = "Old Paused", artist = "Phone", duration = 150.0)
        val speakerPausedTrack = TrackDto(id = 55, title = "Speaker Paused Track", artist = "Cool Band", duration = 210.0, isLiked = true)
        val speakerNextTrack = TrackDto(id = 56, title = "Speaker Next", artist = "Cool Band", duration = 190.0)

        val env = createEnv(
            MainUiState(
                currentTrack = phonePausedTrack,
                isPlaying = false,
                currentProgressMs = 5_000L,
                isPcPlaybackHandoffEnabled = true
            )
        )
        val speaker = RemoteDeviceDto(
            id = "station_2",
            name = "Станция Мини",
            type = "station",
            isPlaying = false,
            currentTrack = speakerPausedTrack,
            positionMs = 73_000L,
            durationMs = 210_000L,
            queue = listOf(speakerPausedTrack, speakerNextTrack)
        )

        env.remoteModule.selectPlaybackDevice(speaker)
        env.scope.advanceUntilIdle()
        advanceUntilIdle()

        // Должны переключиться на трек колонки БЕЗ вызова transferPlaybackToDevice
        assertTrue(env.api.recordedRemoteCommands.isEmpty())
        assertEquals(55, env.stateFlow.value.currentTrack?.id)
        assertFalse(env.stateFlow.value.isPlaying)
        assertEquals(73_000L, env.stateFlow.value.currentProgressMs)
        assertTrue(env.stateFlow.value.isLiked)
        assertEquals(listOf(56), env.stateFlow.value.queue.map { it.id })
    }

    @Test
    fun `priority 3 both idle prepares transfer with autoPlay false when handoff enabled`() = runTest(testDispatcher) {
        val localTrack = TrackDto(id = 77, title = "Selected Track", artist = "Artist", duration = 240.0)
        val env = createEnv(
            MainUiState(
                currentTrack = localTrack,
                isPlaying = false,
                currentProgressMs = 15_000L,
                isPcPlaybackHandoffEnabled = true
            )
        )
        val idlePc = RemoteDeviceDto(
            id = "desktop_1",
            name = "Home PC",
            type = "desktop",
            isPlaying = false,
            currentTrack = null
        )

        env.remoteModule.selectPlaybackDevice(idlePc)
        env.scope.advanceUntilIdle()
        advanceUntilIdle()

        val cmd = env.api.recordedRemoteCommands.lastOrNull()
        assertEquals("PREPARE_TRACK", cmd?.command)
        assertEquals(false, cmd?.payload?.get("auto_play"))
        assertFalse(env.stateFlow.value.isPlaying)
        assertEquals(77, env.stateFlow.value.currentTrack?.id)
    }

    @Test
    fun `priority 4 returning to phone pauses remote device and loads track onto local player`() = runTest(testDispatcher) {
        val speakerTrack = TrackDto(id = 88, title = "Station Track", artist = "Band", duration = 180.0)
        val speakerNext = TrackDto(id = 89, title = "Station Next", artist = "Band", duration = 200.0)
        val activeSpeaker = RemoteDeviceDto(
            id = "station_max",
            name = "Яндекс Станция",
            type = "station",
            isPlaying = true,
            currentTrack = speakerTrack,
            positionMs = 92_000L,
            durationMs = 180_000L,
            queue = listOf(speakerTrack, speakerNext)
        )

        val env = createEnv(
            MainUiState(
                activeDevice = activeSpeaker,
                currentTrack = speakerTrack,
                isPlaying = true,
                currentProgressMs = 92_000L
            )
        )
        env.remoteController.selectDevice(activeSpeaker)

        env.remoteModule.selectPlaybackDevice(null)
        env.scope.advanceUntilIdle()
        advanceUntilIdle()

        assertNull(env.stateFlow.value.activeDevice)
        assertEquals("PAUSE", env.api.recordedRemoteCommands.firstOrNull()?.command)
        assertEquals("station_max", env.api.recordedRemoteCommands.firstOrNull()?.targetDeviceId)
        assertEquals(1, env.preparedCalls.size)
        val prepared = env.preparedCalls.first()
        assertEquals(88, prepared.track.id)
        assertEquals(92_000L, prepared.posMs)
        assertFalse(prepared.autoPlay)
        assertEquals(listOf(89), prepared.queue?.map { it.id })
    }

    @Test
    fun `extractUpcomingQueue drops active track cleanly without duplication`() {
        val t1 = TrackDto(id = 1, title = "A", artist = "X")
        val t2 = TrackDto(id = 2, title = "B", artist = "X")
        val t3 = TrackDto(id = 3, title = "C", artist = "X")

        val upcoming = RemoteModule.extractUpcomingQueue(t2, listOf(t1, t2, t3))
        assertEquals(listOf(3), upcoming.map { it.id })

        val upcomingFromHead = RemoteModule.extractUpcomingQueue(t1, listOf(t1, t2, t3))
        assertEquals(listOf(2, 3), upcomingFromHead.map { it.id })
    }

    @Test
    fun `SentinelGson parses string and object limiter and fills defaults for RemoteDeviceDto with nulls`() {
        val limStr = SentinelGson.gson.fromJson(""""night"""", RemoteLimiterDto::class.java)
        assertEquals("night", limStr.mode)
        assertTrue(limStr.isLoudness)

        val limObj = SentinelGson.gson.fromJson("""{"mode":"BALANCED","is_loudness":false}""", RemoteLimiterDto::class.java)
        assertEquals("balanced", limObj.mode)
        assertFalse(limObj.isLoudness)

        val devJson = """
            {
                "id": "pc_1",
                "name": "Main PC",
                "volume": 3.5,
                "repeat_mode": null,
                "is_shuffle": null,
                "queue": null,
                "limiter": "balanced"
            }
        """.trimIndent()
        val dev = SentinelGson.gson.fromJson(devJson, RemoteDeviceDto::class.java)
        assertEquals("pc_1", dev.id)
        assertEquals(1.0f, dev.volume, 0.001f)
        assertEquals("off", dev.safeRepeatMode)
        assertFalse(dev.safeIsShuffle)
        assertTrue(dev.safeQueue.isEmpty())
        assertEquals("balanced", dev.limiter?.mode)
    }

    @Test
    fun `RemoteController protects optimistic selection during grace window and clears party on party_closed`() = runTest(testDispatcher) {
        val env = createEnv()
        var nowMs = 10_000L
        env.remoteController.timeProvider = { nowMs }

        var lastCmd: String? = null
        var safePosNull: Long? = 999L
        var safeAutoNull: Boolean? = true
        env.remoteController.onCommandReceived = { cmd, payload ->
            lastCmd = cmd
            safePosNull = payload?.safeLong("position_ms")
            safeAutoNull = payload?.safeBoolean("auto_play")
            assertNull(payload?.safeInt("track_id"))
        }

        env.remoteController.handleIncomingMessage(
            """{"type":"command","command":"SEEK","payload":{"position_ms":null,"auto_play":null,"track_id":null}}"""
        )
        advanceUntilIdle()
        assertEquals("SEEK", lastCmd)
        assertNull(safePosNull)
        assertNull(safeAutoNull)

        // Party sync & party_closed
        env.remoteController.handleIncomingMessage(
            """{"type":"party_sync","party":{"party_id":"p1","name":"Friday","host_device_id":"pc_1","is_playing":true}}"""
        )
        assertEquals("p1", env.remoteController.partyInfo.value?.partyId)
        env.remoteController.handleIncomingMessage("""{"type":"party_closed"}""")
        assertNull(env.remoteController.partyInfo.value)

        // Optimistic device selection stays protected within 2500ms grace window
        val targetPc = RemoteDeviceDto(id = "pc_1", name = "PC", type = "desktop")
        env.remoteController.selectDevice(targetPc)
        nowMs = 11_000L
        env.remoteController.handleIncomingMessage("""{"type":"devices_update","devices":[]}""")
        assertEquals("pc_1", env.remoteController.selectedDevice.value?.id)

        // After grace window expires, genuine disappear clears selection
        nowMs = 14_000L
        env.remoteController.handleIncomingMessage("""{"type":"devices_update","devices":[]}""")
        assertNull(env.remoteController.selectedDevice.value)
    }
}
