package com.sentinel.music

import com.sentinel.music.data.model.RemoteEqualizerDto
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.repository.OfflineManager
import com.sentinel.music.domain.usecase.ObserveMediaProgressUseCase
import com.sentinel.music.player.AudioCacheManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.presentation.main.modules.DspModule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DspAudioAndEqTest {

    @Test
    fun `EqualizerManager isolates remote equalizer override without overwriting local prefs`() {
        val ctx = FakeContext()
        val prefs = FakeSharedPreferences()
        val eqManager = EqualizerManager.createForTest(ctx, prefs)

        // Задаем локальные настройки телефона
        eqManager.setEnabled(true)
        eqManager.setPreset("Рок")
        eqManager.setBassBoost(40)
        val localState = eqManager.state.value
        assertEquals("Рок", localState.currentPreset)
        assertEquals(400, localState.bassBoostStrength)

        // Подключаемся к удаленному устройству и меняем его EQ
        eqManager.applyRemoteEqualizer(
            RemoteEqualizerDto(
                isEnabled = false,
                currentPreset = "Поп",
                bandLevels = listOf(-1f, 2f, 4f, 2f, -1f),
                bassBoostPercent = 10,
                currentLimiterMode = "hard"
            )
        )
        assertEquals("Поп", eqManager.state.value.currentPreset)
        assertFalse(eqManager.state.value.isEnabled)
        eqManager.setBandLevel(2, 6.0f)

        // После возврата на телефон локальные настройки не испорчены
        eqManager.clearRemoteEqualizer()
        val restored = eqManager.state.value
        assertTrue(restored.isEnabled)
        assertEquals("Рок", restored.currentPreset)
        assertEquals(400, restored.bassBoostStrength)
        assertEquals(4.5f, restored.bands[0].currentLevelDb, 0.01f)
    }

    @Test
    fun `AudioCacheManager buildCacheKeyString strips query token and stays stable across rotations`() {
        val key1 = AudioCacheManager.buildCacheKeyString("https://music.example.org:8443/api/stream/42?token=abc123")
        val key2 = AudioCacheManager.buildCacheKeyString("https://music.example.org:8443/api/stream/42")
        val key3 = AudioCacheManager.buildCacheKeyString("https://music.example.org:8443/api/stream/42?token=xyz999")
        assertEquals("sentinel_stream_42", key1)
        assertEquals(key1, key2)
        assertEquals(key2, key3)

        val previewKey = AudioCacheManager.buildCacheKeyString(
            "https://music.example.org/api/tracks/candidates/preview?candidate_id=cand_9&token=secret"
        )
        assertFalse(previewKey.contains("token="))
        assertTrue(previewKey.contains("candidate_id=cand_9"))
    }

    @Test
    fun `DspModule normalize volume stays bounded and obeys target LUFS`() {
        val bypassed = DspModule.calculateNormalizedVolume(gainDb = -6.0, isEnabled = false, targetLufs = -14.0f)
        assertEquals(1.0f, bypassed, 0.001f)

        val attenuated = DspModule.calculateNormalizedVolume(gainDb = -6.0, isEnabled = true, targetLufs = -14.0f)
        assertTrue(attenuated in 0.49f..0.51f)

        val clampedFloor = DspModule.calculateNormalizedVolume(gainDb = -40.0, isEnabled = true, targetLufs = -23.0f)
        assertEquals(0.05f, clampedFloor, 0.001f)
    }

    @Test
    fun `ObserveMediaProgressUseCase computes exact ratios and handles paused or zero duration`() = runTest {
        val useCase = ObserveMediaProgressUseCase()
        assertEquals(0f, useCase(1000L, 0L, true).first(), 0.001f)
        assertEquals(0.5f, useCase(50_000L, 100_000L, false).first(), 0.001f)
        assertEquals(1.0f, useCase(120_000L, 100_000L, false).first(), 0.001f)

        val samples = useCase(10_000L, 100_000L, true).take(2).toList()
        assertEquals(2, samples.size)
        assertTrue(samples[0] >= 0.1f && samples[1] >= samples[0])
    }

    @Test
    fun `OfflineManager deleteTrack removes json lyrics file and ignores tmp files`() {
        val ctx = FakeContext()
        val audioDir = File(ctx.filesDir, "offline_tracks").apply { mkdirs() }
        val lyricsDir = File(ctx.filesDir, "offline_lyrics").apply { mkdirs() }

        File(audioDir, "101.flac").writeBytes(byteArrayOf(1, 2, 3))
        File(audioDir, "102.mp3.tmp").writeBytes(byteArrayOf(4, 5))
        File(lyricsDir, "101.json").writeText("""{"synced":false,"lines":[]}""")

        val om = OfflineManager(ctx, "https://music.example.org:8443")
        assertTrue(om.isTrackDownloaded(101, "flac"))
        // Незавершенный .tmp файл не считается скачанным треком
        assertFalse(om.isTrackDownloaded(102, "mp3"))

        om.deleteTrack(101, "flac")
        assertFalse(File(audioDir, "101.flac").exists())
        assertFalse(File(lyricsDir, "101.json").exists())
        assertFalse(om.isTrackDownloaded(101, "flac"))
    }

    @Test
    fun `EqualizerManager preserves balanced night hard soft and off limiter modes`() {
        val ctx = FakeContext()
        val prefs = FakeSharedPreferences()
        val eqManager = EqualizerManager.createForTest(ctx, prefs)

        for (mode in listOf("off", "soft", "balanced", "hard", "night")) {
            eqManager.setLimiterMode(mode.uppercase())
            assertEquals(mode, eqManager.state.value.limiterMode)
        }
        eqManager.setLimiterMode("invalid_mode")
        assertEquals("soft", eqManager.state.value.limiterMode)
    }
}
