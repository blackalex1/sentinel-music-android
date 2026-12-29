package com.sentinel.music

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.sentinel.music.data.api.AddTrackToPlaylistRequest
import com.sentinel.music.data.api.AuthRequest
import com.sentinel.music.data.api.AuthResponse
import com.sentinel.music.data.api.AuthStatusResponse
import com.sentinel.music.data.api.CreatePlaylistRequest
import com.sentinel.music.data.api.LyricsResponse
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.api.PlaylistDetailsDto
import com.sentinel.music.data.api.PlaylistDto
import com.sentinel.music.data.api.ReactionResponse
import com.sentinel.music.data.api.TrackDto
import com.sentinel.music.data.api.UpdatePlaylistRequest
import com.sentinel.music.data.model.PartyActionRequest
import com.sentinel.music.data.model.PartyStatusDto
import com.sentinel.music.data.model.PlaybackEventRequest
import com.sentinel.music.data.model.RemoteCommandRequest
import com.sentinel.music.data.model.RemoteDevicesResponse
import com.sentinel.music.data.model.RemoteStatusResponse
import com.sentinel.music.data.model.SmartPlaylistDto
import com.sentinel.music.data.model.UserProfileDto
import okhttp3.MultipartBody
import java.io.File

class FakeSharedPreferences : SharedPreferences {
    private val store = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = store.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? =
        (store[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (store[key] as? MutableSet<String>) ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (store[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (store[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (store[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (store[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = store.containsKey(key)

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
            if (clearAll) store.clear()
            removals.forEach { store.remove(it) }
            pending.forEach { (k, v) -> if (v == null) store.remove(k) else store[k] = v }
        }
    }
}

class FakeContext(private val tempFilesDir: File = File(System.getProperty("java.io.tmpdir"), "sentinel_test_${System.nanoTime()}")) : ContextWrapper(null) {
    private val prefsMap = mutableMapOf<String, FakeSharedPreferences>()
    init {
        if (!tempFilesDir.exists()) tempFilesDir.mkdirs()
    }
    override fun getApplicationContext() = this
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        prefsMap.getOrPut(name ?: "default") { FakeSharedPreferences() }
    override fun getFilesDir(): File = File(tempFilesDir, "files").apply { if (!exists()) mkdirs() }
    override fun getCacheDir(): File = File(tempFilesDir, "cache").apply { if (!exists()) mkdirs() }
}

open class FakeMusicApiService : MusicApiService {
    val recordedRemoteCommands = mutableListOf<RemoteCommandRequest>()
    val recordedPlaybackEvents = mutableListOf<PlaybackEventRequest>()
    val recordedPlaylistRenames = mutableListOf<Pair<Int, UpdatePlaylistRequest>>()
    val storedPlaylists = mutableListOf<PlaylistDto>()
    var playlistRenameError: Exception? = null
    var lyricsToReturn: LyricsResponse = LyricsResponse(synced = false, lines = emptyList(), raw = "")

    override suspend fun getAuthStatus(): AuthStatusResponse = AuthStatusResponse(initialized = true)
    override suspend fun getMe(): UserProfileDto = UserProfileDto(id = 1, username = "admin", isAdmin = true)
    override suspend fun getMeWithToken(authorization: String): UserProfileDto = getMe()
    override suspend fun login(req: AuthRequest): AuthResponse = AuthResponse("ok", "tok", req.username, true)
    override suspend fun register(req: AuthRequest): AuthResponse = AuthResponse("ok", "tok", req.username, false)
    override suspend fun logout(): Map<String, Any?> = mapOf("status" to "logged_out")
    override suspend fun getTracksCount(mood: String?): Map<String, Int> = mapOf("count" to 0)
    override suspend fun getTracks(limit: Int, offset: Int, sort: String): List<TrackDto> = emptyList()
    override suspend fun getRecentTracks(limit: Int, offset: Int): List<TrackDto> = emptyList()
    override suspend fun searchTracks(query: String, limit: Int, offset: Int): List<TrackDto> = emptyList()
    override suspend fun getShuffledTracks(limit: Int, mood: String?, excludeIds: String?): List<TrackDto> = emptyList()
    override suspend fun getTrack(id: Int): TrackDto = TrackDto(id = id, title = "Track $id", artist = "Artist")
    override suspend fun deleteTrack(id: Int, deleteFile: Boolean): Map<String, Any?> = emptyMap()
    override suspend fun getLyrics(id: Int): LyricsResponse = lyricsToReturn
    override suspend fun setReaction(id: Int, isLike: Boolean): ReactionResponse =
        ReactionResponse("ok", isLike, !isLike)
    override suspend fun getNextStreamTrack(
        currentTrackId: Int?,
        mood: String?,
        discoveryRatio: Float?,
        moodEnergy: Float?,
        recentIds: String?,
        consecutiveArtist: String?,
        consecutiveCount: Int,
        skippedArtists: String?,
        tzOffsetMinutes: Int
    ): TrackDto = TrackDto(id = 999, title = "Stream Track", artist = "Stream Artist")

    override suspend fun logPlaybackEvent(req: PlaybackEventRequest): Map<String, Any?> {
        recordedPlaybackEvents.add(req)
        return mapOf("status" to "recorded")
    }
    override suspend fun getSmartForgottenFavorites(): SmartPlaylistDto = SmartPlaylistDto("smart_1", "Забытые")
    override suspend fun getSmartHeavyRotation(): SmartPlaylistDto = SmartPlaylistDto("smart_2", "Heavy")
    override suspend fun refreshTrackCover(trackId: Int): Map<String, Any?> = emptyMap()
    override suspend fun refreshTrackLyrics(trackId: Int): Map<String, Any?> = emptyMap()
    override suspend fun getDuplicates(query: String?): Map<String, Any?> = emptyMap()
    override suspend fun deleteDuplicateTracks(req: Map<String, Any?>): Map<String, Any?> = emptyMap()
    override suspend fun uploadTrack(file: MultipartBody.Part): Map<String, Any?> = emptyMap()
    override suspend fun getPartyStatus(): PartyStatusDto = PartyStatusDto(active = false)
    override suspend fun createParty(req: PartyActionRequest): PartyStatusDto = PartyStatusDto(active = true)
    override suspend fun joinParty(req: PartyActionRequest): PartyStatusDto = PartyStatusDto(active = true)
    override suspend fun leaveParty(req: PartyActionRequest): Map<String, Any?> = emptyMap()
    override suspend fun getPlaylists(): List<PlaylistDto> = storedPlaylists.toList()
    override suspend fun createPlaylist(req: CreatePlaylistRequest): Map<String, Any> = emptyMap()
    override suspend fun getPlaylistDetails(id: Int): PlaylistDetailsDto = PlaylistDetailsDto(id = id, title = "PL")
    override suspend fun updatePlaylist(id: Int, req: UpdatePlaylistRequest): Map<String, Any?> {
        playlistRenameError?.let { throw it }
        recordedPlaylistRenames.add(id to req)
        val idx = storedPlaylists.indexOfFirst { it.id == id }
        val nextTitle = req.title ?: storedPlaylists.getOrNull(idx)?.title ?: "PL"
        if (idx >= 0) {
            storedPlaylists[idx] = storedPlaylists[idx].copy(title = nextTitle)
        }
        return mapOf("status" to "updated", "id" to id, "playlist_id" to id, "title" to nextTitle)
    }
    override suspend fun addTrackToPlaylist(playlistId: Int, req: AddTrackToPlaylistRequest): Map<String, Any> = emptyMap()
    override suspend fun removeTrackFromPlaylist(playlistId: Int, trackId: Int): Map<String, Any> = emptyMap()
    override suspend fun deletePlaylist(id: Int): Map<String, Any> = emptyMap()
    override suspend fun getTrackCandidates(trackId: Int, limit: Int): Map<String, Any?> = emptyMap()
    override suspend fun replaceTrack(trackId: Int, req: Map<String, Any?>): Map<String, Any?> = emptyMap()
    override suspend fun searchNewCandidates(query: String, limit: Int): Map<String, Any?> = emptyMap()
    override suspend fun downloadCandidate(req: Map<String, Any?>): Map<String, Any?> = emptyMap()
    override suspend fun getWatcherStatus(): Map<String, Any?> = emptyMap()
    override suspend fun getRemoteDevices(): RemoteDevicesResponse = RemoteDevicesResponse(emptyList())
    override suspend fun getRemoteStatus(deviceId: String?): RemoteStatusResponse = RemoteStatusResponse()
    override suspend fun sendRemoteCommand(req: RemoteCommandRequest): Map<String, Any?> {
        recordedRemoteCommands.add(req)
        return mapOf("status" to "sent")
    }
}
