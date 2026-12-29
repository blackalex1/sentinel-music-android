package com.sentinel.music.data.session

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.reflect.TypeToken
import com.sentinel.music.data.model.SentinelGson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

class SessionManager(
    context: Context,
    customPrefs: SharedPreferences? = null,
    customSecurePrefs: SharedPreferences? = null
) {
    val context: Context = context.applicationContext ?: context

    private val prefs: SharedPreferences = customPrefs ?: this.context.getSharedPreferences(
        "sentinel_music_session",
        Context.MODE_PRIVATE
    )

    var keystoreErrorMessage: String? = null
        private set

    var isSecureStorageAvailable: Boolean = true
        private set

    private val securePrefs: SharedPreferences = customSecurePrefs ?: createEncryptedPrefs(this.context)

    init {
        if (customSecurePrefs == null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            runCatching { this.context.deleteSharedPreferences("sentinel_music_secure_fallback") }
        }
        migrateLegacyTokenIfNeeded()
    }

    private fun createEncryptedPrefs(appCtx: Context): SharedPreferences {
        if (android.os.Build.VERSION.SDK_INT == 0) {
            return InMemoryFailClosedPrefs()
        }
        return try {
            val masterKey = MasterKey.Builder(appCtx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appCtx,
                "sentinel_music_secure_session",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Fail-closed: запрещаем запись токенов и TLS-пинов в открытый XML SharedPreferences
            Log.e("SessionManager", "Android Keystore недоступен, защищённое хранилище заблокировано: ${e.message}")
            isSecureStorageAvailable = false
            keystoreErrorMessage = "Ошибка защищённого хранилища (Android Keystore): ${e.message ?: "ключ недоступен"}. Войдите повторно."
            InMemoryFailClosedPrefs()
        }
    }

    private fun migrateLegacyTokenIfNeeded() {
        val legacyToken = prefs.getString(KEY_TOKEN, null)
        if (!legacyToken.isNullOrBlank()) {
            if (isSecureStorageAvailable && securePrefs.getString(KEY_TOKEN, null).isNullOrBlank()) {
                securePrefs.edit().putString(KEY_TOKEN, legacyToken).apply()
            }
            prefs.edit().remove(KEY_TOKEN).apply()
        }
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, "") ?: ""
        set(value) {
            val formatted = value.trim().removeSuffix("/")
            prefs.edit().putString(KEY_SERVER_URL, formatted).apply()
        }

    var token: String?
        get() = securePrefs.getString(KEY_TOKEN, null)
        set(value) {
            if (value == null) {
                securePrefs.edit().remove(KEY_TOKEN).apply()
            } else {
                securePrefs.edit().putString(KEY_TOKEN, value).apply()
            }
        }

    var username: String?
        get() = prefs.getString(KEY_USERNAME, null)
        set(value) = prefs.edit().putString(KEY_USERNAME, value).apply()

    var isAdmin: Boolean
        get() = prefs.getBoolean(KEY_IS_ADMIN, false)
        set(value) = prefs.edit().putBoolean(KEY_IS_ADMIN, value).apply()

    val isLoggedIn: Boolean
        get() = isSecureStorageAvailable && !token.isNullOrBlank()

    fun saveSession(serverUrl: String, token: String, username: String, isAdmin: Boolean) {
        check(isSecureStorageAvailable) {
            keystoreErrorMessage ?: "Защищённое хранилище Android Keystore недоступно"
        }
        val formattedUrl = serverUrl.trim().removeSuffix("/")
        securePrefs.edit()
            .putString(KEY_TOKEN, token)
            .apply()
        prefs.edit()
            .putString(KEY_SERVER_URL, formattedUrl)
            .remove(KEY_TOKEN)
            .putString(KEY_USERNAME, username)
            .putBoolean(KEY_IS_ADMIN, isAdmin)
            .apply()
    }

    fun logout() {
        securePrefs.edit()
            .remove(KEY_TOKEN)
            .apply()
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USERNAME)
            .remove(KEY_IS_ADMIN)
            .remove(KEY_LAST_TRACK_JSON)
            .remove(KEY_LAST_POSITION_MS)
            .remove(KEY_LAST_QUEUE_JSON)
            .remove(KEY_LAST_SAVED_AT)
            .apply()
    }

    private fun hostPortKey(host: String, port: Int): String {
        val normalizedHost = host.trim().lowercase().removePrefix("[").substringBefore("]")
        val resolvedPort = if (port > 0) port else 443
        return "$normalizedHost:$resolvedPort"
    }

    fun trustCertPin(host: String, port: Int, sha256Hex: String) {
        if (!isSecureStorageAvailable) return
        val normalizedPin = sha256Hex.lowercase().replace(":", "").trim()
        if (normalizedPin.isBlank()) return
        val map = loadCertPinsMap().toMutableMap()
        map[hostPortKey(host, port)] = normalizedPin
        saveCertPinsMap(map)
    }

    fun getTrustedCertPin(host: String, port: Int): String? {
        if (!isSecureStorageAvailable) return null
        val map = loadCertPinsMap()
        return map[hostPortKey(host, port)]
    }

    fun trustCertPinForUrl(url: String, sha256Hex: String) {
        val parsed = runCatching { URI.create(url.trim()) }.getOrNull() ?: return
        val host = parsed.host ?: return
        val port = if (parsed.port > 0) parsed.port else if (parsed.scheme.equals("https", true)) 443 else 80
        trustCertPin(host, port, sha256Hex)
    }

    fun getTrustedCertPinForUrl(url: String): String? {
        val parsed = runCatching { URI.create(url.trim()) }.getOrNull() ?: return null
        val host = parsed.host ?: return null
        val port = if (parsed.port > 0) parsed.port else if (parsed.scheme.equals("https", true)) 443 else 80
        return getTrustedCertPin(host, port)
    }

    private val certPinsType = object : TypeToken<Map<String, String>>() {}.type

    private fun loadCertPinsMap(): Map<String, String> {
        val raw = securePrefs.getString(KEY_TRUSTED_CERT_PINS, null) ?: return emptyMap()
        return runCatching {
            SentinelGson.gson.fromJson<Map<String, String>>(raw, certPinsType) ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun saveCertPinsMap(map: Map<String, String>) {
        val serialized = SentinelGson.gson.toJson(map)
        securePrefs.edit().putString(KEY_TRUSTED_CERT_PINS, serialized).apply()
    }

    var isLoudnessNormalizationEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOUDNESS_NORMALIZATION, true)
        set(value) = prefs.edit().putBoolean(KEY_LOUDNESS_NORMALIZATION, value).apply()

    var loudnessTargetLufs: Float
        get() = prefs.getFloat(KEY_LOUDNESS_TARGET_LUFS, -14.0f)
        set(value) = prefs.edit().putFloat(KEY_LOUDNESS_TARGET_LUFS, value).apply()

    val deviceId: String
        get() {
            var id = prefs.getString(KEY_DEVICE_ID, null)
            if (id.isNullOrBlank()) {
                id = "android_" + java.util.UUID.randomUUID().toString().substring(0, 8)
                prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            }
            return id
        }

    private val _uiThemeFlow = MutableStateFlow(prefs.getString(KEY_UI_THEME, "obsidian-glass") ?: "obsidian-glass")
    val uiThemeFlow: StateFlow<String> = _uiThemeFlow.asStateFlow()

    var uiThemeId: String
        get() = _uiThemeFlow.value
        set(value) {
            val clean = value.trim().ifBlank { "obsidian-glass" }
            prefs.edit().putString(KEY_UI_THEME, clean).apply()
            _uiThemeFlow.value = clean
        }

    var isPcPlaybackHandoffEnabled: Boolean
        get() = prefs.getBoolean(KEY_PC_PLAYBACK_HANDOFF, true)
        set(value) = prefs.edit().putBoolean(KEY_PC_PLAYBACK_HANDOFF, value).apply()

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_USERNAME = "auth_username"
        private const val KEY_IS_ADMIN = "is_admin"
        private const val KEY_TRUSTED_CERT_PINS = "trusted_cert_pins_json"
        private const val KEY_LOUDNESS_NORMALIZATION = "loudness_normalization"
        private const val KEY_LOUDNESS_TARGET_LUFS = "loudness_target_lufs"
        private const val KEY_DEVICE_ID = "remote_device_id"
        private const val KEY_UI_THEME = "ui_theme_id"
        private const val KEY_PC_PLAYBACK_HANDOFF = "pc_playback_handoff"
        private const val KEY_LAST_TRACK_JSON = "last_track_json"
        private const val KEY_LAST_POSITION_MS = "last_position_ms"
        private const val KEY_LAST_QUEUE_JSON = "last_queue_json"
        private const val KEY_LAST_SAVED_AT = "last_saved_at"
    }

    fun saveLastPlaybackSession(trackJson: String?, positionMs: Long, queueJson: String?) {
        prefs.edit()
            .putString(KEY_LAST_TRACK_JSON, trackJson)
            .putLong(KEY_LAST_POSITION_MS, positionMs)
            .putString(KEY_LAST_QUEUE_JSON, queueJson)
            .putLong(KEY_LAST_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    val lastTrackJson: String?
        get() = prefs.getString(KEY_LAST_TRACK_JSON, null)

    val lastPositionMs: Long
        get() = prefs.getLong(KEY_LAST_POSITION_MS, 0L)

    val lastQueueJson: String?
        get() = prefs.getString(KEY_LAST_QUEUE_JSON, null)
}

/**
 * Невсетевое оперативное хранилище при недоступности Android Keystore:
 * гарантирует отсутствие записи токенов и сертификатов на диск в открытом виде.
 */
private class InMemoryFailClosedPrefs : SharedPreferences {
    private val map = ConcurrentHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = map.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[key] as? MutableSet<String>) ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
    override fun edit(): SharedPreferences.Editor = EditorImpl()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    inner class EditorImpl : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = values
        }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) removals.add(key)
        }
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            if (clearAll) map.clear()
            removals.forEach { map.remove(it) }
            pending.forEach { (k, v) ->
                if (v == null) map.remove(k) else map[k] = v
            }
        }
    }
}
