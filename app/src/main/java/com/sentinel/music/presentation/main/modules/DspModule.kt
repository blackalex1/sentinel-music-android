package com.sentinel.music.presentation.main.modules

import androidx.media3.session.MediaController
import com.sentinel.music.data.model.safeBoolean
import com.sentinel.music.data.model.safeFloat
import com.sentinel.music.data.model.safeInt
import com.sentinel.music.data.model.safeJsonArray
import com.sentinel.music.data.model.safeString
import com.sentinel.music.data.remote.RemoteController
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.EqualizerManager
import com.sentinel.music.presentation.main.MainUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.pow

/**
 * Модуль обработки звука (DSP, эквалайзер, EBU R128 нормализация громкости, лимитер)
 */
class DspModule(
    private val sessionManager: SessionManager,
    private val equalizerManager: EqualizerManager,
    private val remoteController: RemoteController,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val getMediaController: () -> MediaController?
) {
    fun setLoudnessNormalization(enabled: Boolean) {
        sessionManager.isLoudnessNormalizationEnabled = enabled
        uiStateFlow.update { it.copy(isLoudnessNormalizationEnabled = enabled) }
        applyVolumeGain(uiStateFlow.value.currentTrack?.gainDb)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setLimiter(loudnessEnabled = enabled)
        }
    }

    fun setLoudnessTarget(targetLufs: Float) {
        sessionManager.loudnessTargetLufs = targetLufs
        uiStateFlow.update { it.copy(loudnessTargetLufs = targetLufs) }
        applyVolumeGain(uiStateFlow.value.currentTrack?.gainDb)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setLimiter(targetLufs = targetLufs)
        }
    }

    fun setLimiterMode(mode: String) {
        equalizerManager.setLimiterMode(mode)
        uiStateFlow.update { it.copy(currentLimiterMode = equalizerManager.state.value.limiterMode) }
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setLimiter(mode = equalizerManager.state.value.limiterMode)
        }
    }

    val isLimiterHardwareSupported: Boolean
        get() = equalizerManager.isLimiterHardwareSupported

    /**
     * Применяет входящую remote-команду SET_EQUALIZER (без циклической отправки обратно на сервер).
     */
    fun applyInboundEqualizer(payload: com.google.gson.JsonObject?) {
        if (payload == null) return
        if (payload.safeBoolean("reset") == true) {
            equalizerManager.resetToFlat()
            return
        }
        payload.safeBoolean("enabled")?.let { enabled ->
            equalizerManager.setEnabled(enabled)
        }
        val preset = payload.safeString("preset")
        if (!preset.isNullOrBlank()) {
            equalizerManager.setPreset(preset)
        }
        val bandIdx = payload.safeInt("band_index")
        val levelDb = payload.safeFloat("level_db")
        if (bandIdx != null && levelDb != null) {
            equalizerManager.setBandLevel(bandIdx, levelDb)
        }
        val bandsArr = payload.safeJsonArray("bands")
        if (bandsArr != null) {
            for (i in 0 until bandsArr.size()) {
                val el = bandsArr[i]
                if (!el.isJsonNull && el.isJsonPrimitive) {
                    val lvl = runCatching { el.asFloat }.getOrNull() ?: continue
                    equalizerManager.setBandLevel(i, lvl)
                }
            }
        }
        val bassBoost = payload.safeInt("bass_boost")
        if (bassBoost != null) {
            equalizerManager.setBassBoost(bassBoost)
        }
    }

    /**
     * Применяет входящую remote-команду SET_LIMITER к локальному аудио-движку.
     */
    fun applyInboundLimiter(payload: com.google.gson.JsonObject?) {
        if (payload == null) return
        val mode = payload.safeString("mode")
        val loudnessEnabled = payload.safeBoolean("loudness_enabled")
        val targetLufs = payload.safeFloat("target_lufs")

        if (loudnessEnabled != null) {
            sessionManager.isLoudnessNormalizationEnabled = loudnessEnabled
            uiStateFlow.update { it.copy(isLoudnessNormalizationEnabled = loudnessEnabled) }
        }
        if (targetLufs != null) {
            sessionManager.loudnessTargetLufs = targetLufs
            uiStateFlow.update { it.copy(loudnessTargetLufs = targetLufs) }
        }
        if (!mode.isNullOrBlank()) {
            equalizerManager.setLimiterMode(mode)
            uiStateFlow.update { it.copy(currentLimiterMode = equalizerManager.state.value.limiterMode) }
        }
        applyVolumeGain(uiStateFlow.value.currentTrack?.gainDb)
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        equalizerManager.setEnabled(enabled)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setEqualizer(enabled = enabled)
        }
    }

    fun setEqualizerBandLevel(bandIndex: Int, levelDb: Float) {
        equalizerManager.setBandLevel(bandIndex, levelDb)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setEqualizer(bandIndex = bandIndex, levelDb = levelDb)
        }
    }

    fun setEqualizerPreset(presetName: String) {
        equalizerManager.setPreset(presetName)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setEqualizer(preset = presetName)
        }
    }

    fun resetEqualizer() {
        equalizerManager.resetToFlat()
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setEqualizer(reset = true)
        }
    }

    fun setBassBoost(strengthPercent: Int) {
        equalizerManager.setBassBoost(strengthPercent)
        if (uiStateFlow.value.activeDevice != null) {
            remoteController.setEqualizer(bassBoost = strengthPercent)
        }
    }

    fun setVirtualizer(strengthPercent: Int) {
        equalizerManager.setVirtualizer(strengthPercent)
    }

    fun applyVolumeGain(gainDb: Double?) {
        try {
            val state = uiStateFlow.value
            val volume = calculateNormalizedVolume(
                gainDb = gainDb,
                isEnabled = state.isLoudnessNormalizationEnabled,
                targetLufs = state.loudnessTargetLufs
            )
            getMediaController()?.volume = volume
        } catch (_: Exception) {
            // Безопасный фоллбэк: избегаем крэшей если MediaController еще не подключен
        }
    }

    companion object {
        fun calculateNormalizedVolume(
            gainDb: Double?,
            isEnabled: Boolean = true,
            targetLufs: Float = -14.0f
        ): Float {
            if (!isEnabled || gainDb == null) return 1.0f
            val offsetDb = (targetLufs - (-14.0f)).toDouble()
            val effectiveGain = gainDb + offsetDb
            return 10.0.pow(effectiveGain / 20.0).toFloat().coerceIn(0.05f, 1.0f)
        }
    }
}
