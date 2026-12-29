@file:Suppress("DEPRECATION")

package com.sentinel.music.player

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.sentinel.music.data.model.RemoteEqualizerDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

@Immutable
data class EqBand(
    val index: Int,
    val centerFreqHz: Int,
    val minLevelDb: Float = -12.0f,
    val maxLevelDb: Float = 12.0f,
    val currentLevelDb: Float = 0.0f
)

@Immutable
data class EqualizerState(
    val isEnabled: Boolean = false,
    val bands: List<EqBand> = emptyList(),
    val currentPreset: String = "Обычный (Flat)",
    val bassBoostStrength: Int = 0, // 0..1000 (0%..100%)
    val virtualizerStrength: Int = 0, // 0..1000 (0%..100%)
    val limiterMode: String = "soft"
)

@Suppress("DEPRECATION")
class EqualizerManager internal constructor(
    context: Context,
    customPrefs: SharedPreferences? = null
) {

    private val appContext = context.applicationContext ?: context
    private val prefs: SharedPreferences = customPrefs ?:
        appContext.getSharedPreferences("sentinel_music_equalizer", Context.MODE_PRIVATE)

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var currentAudioSessionId: Int = 0

    @Volatile
    private var isRemoteOverrideActive: Boolean = false
    private var remoteOverrideState: EqualizerState? = null

    private val defaultBands = listOf(
        EqBand(0, 60, -12f, 12f, 0f),
        EqBand(1, 230, -12f, 12f, 0f),
        EqBand(2, 910, -12f, 12f, 0f),
        EqBand(3, 3600, -12f, 12f, 0f),
        EqBand(4, 14000, -12f, 12f, 0f)
    )

    private val _state = MutableStateFlow(loadLocalStateFromPrefs())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    val isLimiterHardwareSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    companion object {
        private const val TAG = "EqualizerManager"
        private const val KEY_ENABLED = "eq_enabled"
        private const val KEY_PRESET = "eq_preset"
        private const val KEY_BASS_BOOST = "eq_bass_boost"
        private const val KEY_VIRTUALIZER = "eq_virtualizer"
        private const val KEY_LIMITER_MODE = "eq_limiter_mode"
        private const val KEY_BAND_PREFIX = "eq_band_"

        val PRESET_VALUES = mapOf(
            "Обычный (Flat)" to listOf(0f, 0f, 0f, 0f, 0f),
            "Рок" to listOf(4.5f, 2.0f, -1.0f, 2.5f, 4.5f),
            "Поп" to listOf(-1.0f, 2.0f, 4.0f, 2.0f, -1.0f),
            "Джаз" to listOf(3.5f, 2.0f, 0.0f, 2.0f, 3.5f),
            "Хип-Хоп" to listOf(5.5f, 3.0f, 0.0f, 1.5f, 3.5f),
            "Электроника" to listOf(4.5f, 2.0f, 0.0f, 3.0f, 4.5f),
            "Классика" to listOf(3.5f, 2.5f, 0.0f, 2.0f, 3.5f),
            "Усиление вокала" to listOf(-2.0f, 1.0f, 4.0f, 2.0f, -1.0f),
            "Глубокий бас" to listOf(6.0f, 4.0f, 1.5f, 0.0f, 0.0f)
        )

        @Volatile
        private var instance: EqualizerManager? = null

        fun getInstance(context: Context): EqualizerManager {
            return instance ?: synchronized(this) {
                instance ?: EqualizerManager(context).also { instance = it }
            }
        }

        internal fun createForTest(context: Context, customPrefs: SharedPreferences): EqualizerManager {
            return EqualizerManager(context, customPrefs)
        }
    }

    private fun loadLocalStateFromPrefs(existingBands: List<EqBand> = defaultBands): EqualizerState {
        val savedPreset = prefs.getString(KEY_PRESET, "Обычный (Flat)") ?: "Обычный (Flat)"
        val bands = existingBands.map { band ->
            val saved = prefs.getFloat("$KEY_BAND_PREFIX${band.index}", 0f)
                .coerceIn(band.minLevelDb, band.maxLevelDb)
            band.copy(currentLevelDb = saved)
        }
        return EqualizerState(
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            bands = bands,
            currentPreset = savedPreset,
            bassBoostStrength = prefs.getInt(KEY_BASS_BOOST, 0).coerceIn(0, 1000),
            virtualizerStrength = prefs.getInt(KEY_VIRTUALIZER, 0).coerceIn(0, 1000),
            limiterMode = prefs.getString(KEY_LIMITER_MODE, "soft") ?: "soft"
        )
    }

    @Synchronized
    fun attachAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == currentAudioSessionId) return
        currentAudioSessionId = audioSessionId

        releaseEffects()

        // Каждый аппаратный DSP-эффект инициализируется независимо, чтобы сбой одного не блокировал остальные
        runCatching {
            val eq = Equalizer(0, audioSessionId).apply {
                enabled = _state.value.isEnabled && !isRemoteOverrideActive
            }
            equalizer = eq
            updateBandsFromHardware(eq)
        }.onFailure { e ->
            Log.w(TAG, "Equalizer hardware init error: ${e.message}")
            equalizer = null
        }

        runCatching {
            bassBoost = BassBoost(0, audioSessionId).apply {
                if (strengthSupported) {
                    setStrength(_state.value.bassBoostStrength.toShort())
                    enabled = _state.value.isEnabled && !isRemoteOverrideActive && _state.value.bassBoostStrength > 0
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "BassBoost hardware init error: ${e.message}")
            bassBoost = null
        }

        runCatching {
            virtualizer = Virtualizer(0, audioSessionId).apply {
                if (strengthSupported) {
                    setStrength(_state.value.virtualizerStrength.toShort())
                    enabled = _state.value.isEnabled && !isRemoteOverrideActive && _state.value.virtualizerStrength > 0
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Virtualizer hardware init error: ${e.message}")
            virtualizer = null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    false, 0,
                    false, 0,
                    false, 0,
                    true
                ).build()
                dynamicsProcessing = DynamicsProcessing(0, audioSessionId, cfg).apply {
                    enabled = !isRemoteOverrideActive && _state.value.limiterMode != "off"
                }
            }.onFailure { e ->
                Log.w(TAG, "DynamicsProcessing limiter init error: ${e.message}")
                dynamicsProcessing = null
            }
        }

        applyAllToHardware()
        Log.d(TAG, "AudioFX attached to session $audioSessionId")
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        if (!isRemoteOverrideActive) {
            prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
        _state.update { it.copy(isEnabled = enabled) }
        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        runCatching { equalizer?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled && _state.value.bassBoostStrength > 0 }
        runCatching { virtualizer?.enabled = enabled && _state.value.virtualizerStrength > 0 }
    }

    @Synchronized
    fun setBandLevel(bandIndex: Int, levelDb: Float) {
        val currentBands = _state.value.bands.toMutableList()
        val listIdx = currentBands.indexOfFirst { it.index == bandIndex }
        if (listIdx == -1) return
        val band = currentBands[listIdx]
        val clamped = levelDb.coerceIn(band.minLevelDb, band.maxLevelDb)

        currentBands[listIdx] = band.copy(currentLevelDb = clamped)
        if (!isRemoteOverrideActive) {
            prefs.edit()
                .putFloat("$KEY_BAND_PREFIX$bandIndex", clamped)
                .putString(KEY_PRESET, "Пользовательский")
                .apply()
        }

        _state.update {
            it.copy(
                bands = currentBands,
                currentPreset = "Пользовательский"
            )
        }

        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        runCatching {
            val millibels = (clamped * 100).roundToInt().toShort()
            equalizer?.setBandLevel(bandIndex.toShort(), millibels)
        }.onFailure { e ->
            Log.w(TAG, "Failed to set band level: ${e.message}")
        }
    }

    @Synchronized
    fun setPreset(presetName: String) {
        val presetValues = PRESET_VALUES[presetName] ?: return
        val currentBands = _state.value.bands.toMutableList()
        val editor = if (!isRemoteOverrideActive) prefs.edit() else null

        for (i in currentBands.indices) {
            val level = presetValues.getOrElse(i) { 0f }
            val band = currentBands[i]
            val clamped = level.coerceIn(band.minLevelDb, band.maxLevelDb)
            currentBands[i] = band.copy(currentLevelDb = clamped)
            editor?.putFloat("$KEY_BAND_PREFIX${band.index}", clamped)
        }

        editor?.putString(KEY_PRESET, presetName)?.apply()
        _state.update {
            it.copy(
                bands = currentBands,
                currentPreset = presetName
            )
        }

        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        applyBandsToHardware(currentBands)
    }

    @Synchronized
    fun resetToFlat() {
        setPreset("Обычный (Flat)")
        setBassBoost(0)
        setVirtualizer(0)
    }

    @Synchronized
    fun setBassBoost(strengthPercent: Int) {
        val clamped = strengthPercent.coerceIn(0, 100)
        val strength = (clamped * 10).coerceIn(0, 1000)

        if (!isRemoteOverrideActive) {
            prefs.edit().putInt(KEY_BASS_BOOST, strength).apply()
        }
        _state.update { it.copy(bassBoostStrength = strength) }

        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        runCatching {
            bassBoost?.let {
                if (it.strengthSupported) {
                    it.setStrength(strength.toShort())
                    it.enabled = _state.value.isEnabled && strength > 0
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to set BassBoost: ${e.message}")
        }
    }

    @Synchronized
    fun setVirtualizer(strengthPercent: Int) {
        val clamped = strengthPercent.coerceIn(0, 100)
        val strength = (clamped * 10).coerceIn(0, 1000)

        if (!isRemoteOverrideActive) {
            prefs.edit().putInt(KEY_VIRTUALIZER, strength).apply()
        }
        _state.update { it.copy(virtualizerStrength = strength) }

        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        runCatching {
            virtualizer?.let {
                if (it.strengthSupported) {
                    it.setStrength(strength.toShort())
                    it.enabled = _state.value.isEnabled && strength > 0
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to set Virtualizer: ${e.message}")
        }
    }

    @Synchronized
    fun setLimiterMode(mode: String) {
        val normalized = mode.lowercase()
            .takeIf { it in listOf("off", "soft", "balanced", "hard", "night") } ?: "soft"
        if (!isRemoteOverrideActive) {
            prefs.edit().putString(KEY_LIMITER_MODE, normalized).apply()
        }
        _state.update { it.copy(limiterMode = normalized) }

        if (isRemoteOverrideActive) {
            remoteOverrideState = _state.value
            return
        }

        applyLimiterToHardware(normalized)
    }

    /**
     * Применяет настройки эквалайзера удаленного устройства только в памяти/UI,
     * не перезаписывая сохранённые локальные настройки телефона в SharedPreferences.
     */
    @Synchronized
    fun applyRemoteEqualizer(remoteEq: RemoteEqualizerDto) {
        isRemoteOverrideActive = true
        val baseBands = _state.value.bands.ifEmpty { defaultBands }.toMutableList()
        val levels = remoteEq.safeBandLevels
        if (levels.isNotEmpty()) {
            for (i in baseBands.indices) {
                val lvl = levels.getOrElse(i) { 0f }
                val b = baseBands[i]
                baseBands[i] = b.copy(currentLevelDb = lvl.coerceIn(b.minLevelDb, b.maxLevelDb))
            }
        }
        val bbStrength = (remoteEq.bassBoostPercent * 10).coerceIn(0, 1000)
        val remoteState = EqualizerState(
            isEnabled = remoteEq.isEnabled,
            bands = baseBands,
            currentPreset = remoteEq.safePreset,
            bassBoostStrength = bbStrength,
            virtualizerStrength = _state.value.virtualizerStrength,
            limiterMode = remoteEq.currentLimiterMode?.lowercase() ?: _state.value.limiterMode
        )
        remoteOverrideState = remoteState
        _state.value = remoteState
    }

    /**
     * Сбрасывает временное remote-переопределение и восстанавливает локальные настройки эквалайзера телефона.
     */
    @Synchronized
    fun clearRemoteEqualizer() {
        if (!isRemoteOverrideActive) return
        isRemoteOverrideActive = false
        remoteOverrideState = null
        val currentBandShape = _state.value.bands.ifEmpty { defaultBands }
        val localState = loadLocalStateFromPrefs(currentBandShape)
        _state.value = localState
        applyAllToHardware()
    }

    private fun updateBandsFromHardware(eq: Equalizer) {
        try {
            val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            val minDb = range[0].toFloat() / 100f
            val maxDb = range[1].toFloat() / 100f

            val hardwareBands = mutableListOf<EqBand>()
            for (i in 0 until numBands) {
                val centerHz = eq.getCenterFreq(i.toShort()) / 1000
                val savedLevel = prefs.getFloat("$KEY_BAND_PREFIX$i", 0f)
                hardwareBands.add(
                    EqBand(
                        index = i,
                        centerFreqHz = centerHz,
                        minLevelDb = minDb,
                        maxLevelDb = maxDb,
                        currentLevelDb = savedLevel.coerceIn(minDb, maxDb)
                    )
                )
            }
            if (hardwareBands.isNotEmpty() && !isRemoteOverrideActive) {
                _state.update { it.copy(bands = hardwareBands) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error querying hardware bands: ${e.message}")
        }
    }

    private fun applyAllToHardware() {
        if (isRemoteOverrideActive) return
        val st = _state.value
        runCatching {
            equalizer?.enabled = st.isEnabled
            applyBandsToHardware(st.bands)
        }
        runCatching {
            bassBoost?.let {
                if (it.strengthSupported) {
                    it.setStrength(st.bassBoostStrength.toShort())
                    it.enabled = st.isEnabled && st.bassBoostStrength > 0
                }
            }
        }
        runCatching {
            virtualizer?.let {
                if (it.strengthSupported) {
                    it.setStrength(st.virtualizerStrength.toShort())
                    it.enabled = st.isEnabled && st.virtualizerStrength > 0
                }
            }
        }
        applyLimiterToHardware(st.limiterMode)
    }

    private fun applyBandsToHardware(bands: List<EqBand>) {
        runCatching {
            val eq = equalizer ?: return
            for (band in bands) {
                val millibels = (band.currentLevelDb * 100).roundToInt().toShort()
                eq.setBandLevel(band.index.toShort(), millibels)
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed applying bands: ${e.message}")
        }
    }

    private fun applyLimiterToHardware(mode: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val dp = dynamicsProcessing ?: return
        runCatching {
            when (mode) {
                "off" -> {
                    val offLimiter = DynamicsProcessing.Limiter(true, false, 0, 5f, 80f, 4f, -2f, 0f)
                    dp.setLimiterAllChannelsTo(offLimiter)
                    dp.enabled = false
                }
                "balanced" -> {
                    val balancedLimiter = DynamicsProcessing.Limiter(true, true, 0, 3f, 60f, 6f, -1.5f, 0.5f)
                    dp.setLimiterAllChannelsTo(balancedLimiter)
                    dp.enabled = true
                }
                "hard" -> {
                    val hardLimiter = DynamicsProcessing.Limiter(true, true, 0, 1f, 40f, 10f, -0.5f, 0f)
                    dp.setLimiterAllChannelsTo(hardLimiter)
                    dp.enabled = true
                }
                "night" -> {
                    val nightLimiter = DynamicsProcessing.Limiter(true, true, 0, 2f, 120f, 8f, -8.0f, 2.0f)
                    dp.setLimiterAllChannelsTo(nightLimiter)
                    dp.enabled = true
                }
                else -> {
                    val softLimiter = DynamicsProcessing.Limiter(true, true, 0, 5f, 80f, 4f, -2.0f, 0f)
                    dp.setLimiterAllChannelsTo(softLimiter)
                    dp.enabled = true
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed applying DynamicsProcessing limiter ($mode): ${e.message}")
        }
    }

    @Synchronized
    fun release() {
        releaseEffects()
        currentAudioSessionId = 0
    }

    private fun releaseEffects() {
        runCatching { equalizer?.release() }
        equalizer = null

        runCatching { bassBoost?.release() }
        bassBoost = null

        runCatching { virtualizer?.release() }
        virtualizer = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dynamicsProcessing?.release() }
            dynamicsProcessing = null
        }
    }
}
