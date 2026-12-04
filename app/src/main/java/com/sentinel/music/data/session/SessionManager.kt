package com.sentinel.music.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.reflect.TypeToken
import com.sentinel.music.data.model.SentinelGson
import java.net.URI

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

    private val securePrefs: SharedPreferences = customSecurePrefs ?: createEncryptedPrefs(this.context)

    init {
        migrateLegacyTokenIfNeeded()
    }

    private fun createEncryptedPrefs(appCtx: Context): SharedPreferences {
        if (android.os.Build.VERSION.SDK_INT == 0) {
            return appCtx.getSharedPreferences("sentinel_music_secure_fallback", Context.MODE_PRIVATE)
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
        } catch (_: Exception) {
            // Безопасный фоллбэк только для сред без Android Keystore (например, тестовые эмуляторы)
            appCtx.getSharedPreferences("sentinel_music_secure_fallback", Context.MODE_PRIVATE)
        }
    }

    private fun migrateLegacyTokenIfNeeded() {
        val legacyToken = prefs.getString(KEY_TOKEN, null)
        if (!legacyToken.isNullOrBlank()) {
            if (securePrefs.getString(KEY_TOKEN, null).isNullOrBlank()) {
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
        get() = !token.isNullOrBlank()

    fun saveSession(serverUrl: String, token: String, username: String, isAdmin: Boolean) {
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
        val normalizedPin = sha256Hex.lowercase().replace(":", "").trim()
        if (normalizedPin.isBlank()) return
        val map = loadCertPinsMap().toMutableMap()
        map[hostPortKey(host, port)] = normalizedPin
        saveCertPinsMap(map)
    }

    fun getTrustedCertPin(host: String, port: Int): String? {
        val map = loadCertPinsMap()
        return map[hostPortKey(host, port)]
            ?: map["${host.trim().lowercase().removePrefix("[").substringBefore("]")}:-1"]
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
