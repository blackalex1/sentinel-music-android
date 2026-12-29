package com.sentinel.music.data.model

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

/**
 * Единая конфигурация Gson с отказоустойчивыми десериализаторами для TrackDto,
 * LyricsResponse, PlaylistDto и PlaylistDetailsDto.
 */
object SentinelGson {
    val gson: Gson by lazy {
        GsonBuilder()
            .registerTypeAdapter(TrackDto::class.java, TrackDtoDeserializer())
            .registerTypeAdapter(LyricsResponse::class.java, LyricsResponseDeserializer())
            .registerTypeAdapter(PlaylistDto::class.java, PlaylistDtoDeserializer())
            .registerTypeAdapter(PlaylistDetailsDto::class.java, PlaylistDetailsDtoDeserializer())
            .registerTypeAdapter(SmartPlaylistDto::class.java, SmartPlaylistDtoDeserializer())
            .registerTypeAdapter(RemoteLimiterDto::class.java, RemoteLimiterDtoDeserializer())
            .registerTypeAdapter(RemoteEqualizerDto::class.java, RemoteEqualizerDtoDeserializer())
            .registerTypeAdapter(RemoteDeviceDto::class.java, RemoteDeviceDtoDeserializer())
            .registerTypeAdapter(RemotePlaybackSessionDto::class.java, RemotePlaybackSessionDtoDeserializer())
            .registerTypeAdapter(PartyMemberDto::class.java, PartyMemberDtoDeserializer())
            .registerTypeAdapter(PartyInfoDto::class.java, PartyInfoDtoDeserializer())
            .create()
    }
}

internal fun JsonObject.getNonNull(vararg keys: String): JsonElement? {
    for (k in keys) {
        val el = get(k)
        if (el != null && !el.isJsonNull) return el
    }
    return null
}

internal fun JsonObject.safeJsonArray(vararg keys: String): com.google.gson.JsonArray? {
    val el = getNonNull(*keys) ?: return null
    return if (el.isJsonArray) el.asJsonArray else null
}

internal fun JsonObject.safeTrackList(
    context: JsonDeserializationContext,
    vararg keys: String
): List<TrackDto> {
    val arr = safeJsonArray(*keys) ?: return emptyList()
    return arr.mapNotNull { el ->
        runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
    }
}

internal fun JsonObject.safeString(vararg keys: String): String? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) el.asString else null
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.safeInt(vararg keys: String): Int? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) {
            val prim = el.asJsonPrimitive
            when {
                prim.isNumber -> prim.asInt
                prim.isString -> prim.asString.toIntOrNull()
                else -> null
            }
        } else null
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.safeLong(vararg keys: String): Long? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) {
            val prim = el.asJsonPrimitive
            when {
                prim.isNumber -> prim.asLong
                prim.isString -> prim.asString.toLongOrNull()
                else -> null
            }
        } else null
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.safeFloat(vararg keys: String): Float? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) {
            val prim = el.asJsonPrimitive
            when {
                prim.isNumber -> prim.asFloat
                prim.isString -> prim.asString.toFloatOrNull()
                else -> null
            }
        } else null
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.safeDouble(vararg keys: String): Double? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) {
            val prim = el.asJsonPrimitive
            when {
                prim.isNumber -> prim.asDouble
                prim.isString -> prim.asString.toDoubleOrNull()
                else -> null
            }
        } else null
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.safeBoolean(vararg keys: String): Boolean? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) {
            val prim = el.asJsonPrimitive
            when {
                prim.isBoolean -> prim.asBoolean
                prim.isNumber -> prim.asInt != 0
                prim.isString -> prim.asString.equals("true", ignoreCase = true) || prim.asString == "1"
                else -> null
            }
        } else null
    } catch (_: Exception) {
        null
    }
}

private class TrackDtoDeserializer : JsonDeserializer<TrackDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): TrackDto {
        if (!json.isJsonObject) {
            return TrackDto(id = -1, title = "", artist = "", isPreview = true)
        }
        val obj = json.asJsonObject
        val rawIdEl = obj.getNonNull("id")
        val rawIdStr = if (rawIdEl != null && rawIdEl.isJsonPrimitive && rawIdEl.asJsonPrimitive.isString) {
            rawIdEl.asString
        } else null
        val parsedNumId = obj.safeInt("id")
        val explicitCandidateId = obj.safeString("candidate_id", "candidateId")

        val resolvedId: Int
        val resolvedCandidateId: String?
        val inferredPreview: Boolean

        if (parsedNumId != null) {
            resolvedId = parsedNumId
            resolvedCandidateId = explicitCandidateId
            inferredPreview = parsedNumId <= 0 && !explicitCandidateId.isNullOrBlank()
        } else if (!rawIdStr.isNullOrBlank()) {
            resolvedId = stablePreviewId(rawIdStr)
            resolvedCandidateId = explicitCandidateId ?: rawIdStr
            inferredPreview = true
        } else {
            resolvedId = if (!explicitCandidateId.isNullOrBlank()) stablePreviewId(explicitCandidateId) else -1
            resolvedCandidateId = explicitCandidateId
            inferredPreview = !explicitCandidateId.isNullOrBlank()
        }

        val isPreview = obj.safeBoolean("is_preview", "isPreview") ?: inferredPreview

        return TrackDto(
            id = resolvedId,
            title = obj.safeString("title") ?: "",
            artist = obj.safeString("artist") ?: "",
            album = obj.safeString("album"),
            duration = obj.safeDouble("duration") ?: 0.0,
            audioFormat = obj.safeString("audio_format", "format") ?: "mp3",
            bitrate = obj.safeInt("bitrate"),
            fileSize = obj.safeLong("file_size"),
            bpm = obj.safeFloat("bpm"),
            energy = obj.safeFloat("energy"),
            valence = obj.safeFloat("valence"),
            danceability = obj.safeFloat("danceability"),
            loudnessLufs = obj.safeFloat("loudness_lufs"),
            gainDb = obj.safeDouble("gain_db"),
            isLiked = obj.safeBoolean("is_liked") ?: false,
            isDisliked = obj.safeBoolean("is_disliked") ?: false,
            isPreview = isPreview,
            candidateId = resolvedCandidateId,
            coverUrl = obj.safeString("cover_url", "coverUrl", "cover", "artwork")
        )
    }
}

private class LyricsResponseDeserializer : JsonDeserializer<LyricsResponse> {
    private val lineListType = object : TypeToken<List<LyricItemDto>>() {}.type

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): LyricsResponse {
        if (!json.isJsonObject) {
            return LyricsResponse(synced = false, lines = emptyList(), raw = "")
        }
        val obj = json.asJsonObject
        val synced = obj.safeBoolean("synced") ?: false
        val raw = obj.safeString("raw") ?: ""
        val linesEl = obj.getNonNull("lines")
        val lines = if (linesEl != null && linesEl.isJsonArray) {
            linesEl.asJsonArray.mapNotNull { itemEl ->
                if (!itemEl.isJsonObject) return@mapNotNull null
                val itemObj = itemEl.asJsonObject
                val timeMs = itemObj.safeLong("time_ms", "timeMs") ?: 0L
                val text = itemObj.safeString("text") ?: ""
                LyricItemDto(timeMs = timeMs, text = text)
            }
        } else emptyList()

        return LyricsResponse(
            synced = synced,
            lines = lines,
            raw = raw
        )
    }
}

private class PlaylistDtoDeserializer : JsonDeserializer<PlaylistDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): PlaylistDto {
        if (!json.isJsonObject) {
            return PlaylistDto(id = 0, title = "", description = null, trackCount = 0)
        }
        val obj = json.asJsonObject
        return PlaylistDto(
            id = obj.safeInt("id") ?: 0,
            title = obj.safeString("title") ?: "",
            description = obj.safeString("description"),
            trackCount = obj.safeInt("track_count") ?: 0
        )
    }
}

private class PlaylistDetailsDtoDeserializer : JsonDeserializer<PlaylistDetailsDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): PlaylistDetailsDto {
        if (!json.isJsonObject) {
            return PlaylistDetailsDto(id = 0, title = "", description = null, tracks = emptyList())
        }
        val obj = json.asJsonObject
        val tracks = obj.safeTrackList(context, "tracks")

        return PlaylistDetailsDto(
            id = obj.safeInt("id") ?: 0,
            title = obj.safeString("title") ?: "",
            description = obj.safeString("description"),
            tracks = tracks
        )
    }
}

private class SmartPlaylistDtoDeserializer : JsonDeserializer<SmartPlaylistDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): SmartPlaylistDto {
        if (!json.isJsonObject) {
            return SmartPlaylistDto(id = "", title = "", description = null, trackCount = 0, tracks = emptyList())
        }
        val obj = json.asJsonObject
        val tracks = obj.safeTrackList(context, "tracks")

        return SmartPlaylistDto(
            id = obj.safeString("id") ?: "",
            title = obj.safeString("title") ?: "",
            description = obj.safeString("description"),
            trackCount = obj.safeInt("track_count") ?: tracks.size,
            tracks = tracks
        )
    }
}

private class RemoteLimiterDtoDeserializer : JsonDeserializer<RemoteLimiterDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): RemoteLimiterDto {
        if (json.isJsonPrimitive && json.asJsonPrimitive.isString) {
            val mode = json.asString.trim().lowercase().ifBlank { "soft" }
            return RemoteLimiterDto(mode = mode, isLoudness = true)
        }
        if (!json.isJsonObject) {
            return RemoteLimiterDto()
        }
        val obj = json.asJsonObject
        return RemoteLimiterDto(
            mode = obj.safeString("mode", "limiter_mode")?.lowercase()?.ifBlank { "soft" } ?: "soft",
            isLoudness = obj.safeBoolean("is_loudness", "isLoudness", "loudness", "loudness_enabled") ?: true
        )
    }
}

private class RemoteEqualizerDtoDeserializer : JsonDeserializer<RemoteEqualizerDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): RemoteEqualizerDto {
        if (!json.isJsonObject) {
            return RemoteEqualizerDto()
        }
        val obj = json.asJsonObject
        val bands = obj.safeJsonArray("bandLevels", "band_levels", "bands")?.mapNotNull { el ->
            runCatching {
                if (el.isJsonPrimitive) {
                    val prim = el.asJsonPrimitive
                    when {
                        prim.isNumber -> prim.asFloat
                        prim.isString -> prim.asString.toFloatOrNull()
                        else -> null
                    }
                } else null
            }.getOrNull()
        }
        return RemoteEqualizerDto(
            isEnabled = obj.safeBoolean("isEnabled", "is_enabled", "enabled") ?: false,
            currentPreset = obj.safeString("currentPreset", "current_preset", "preset") ?: "Обычный (Flat)",
            bandLevels = bands,
            bassBoostPercent = obj.safeInt("bassBoostPercent", "bass_boost", "bassBoost") ?: 0,
            currentLimiterMode = obj.safeString("currentLimiterMode", "current_limiter_mode", "limiter_mode") ?: "soft"
        )
    }
}

private class RemoteDeviceDtoDeserializer : JsonDeserializer<RemoteDeviceDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): RemoteDeviceDto {
        if (!json.isJsonObject) {
            return RemoteDeviceDto(id = "", name = "")
        }
        val obj = json.asJsonObject
        val currentTrack = obj.getNonNull("current_track")?.let { el ->
            runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
        }
        val equalizer = obj.getNonNull("equalizer")?.let { el ->
            runCatching { context.deserialize<RemoteEqualizerDto>(el, RemoteEqualizerDto::class.java) }.getOrNull()
        }
        val limiter = obj.getNonNull("limiter")?.let { el ->
            runCatching { context.deserialize<RemoteLimiterDto>(el, RemoteLimiterDto::class.java) }.getOrNull()
        }
        return RemoteDeviceDto(
            id = obj.safeString("id") ?: "",
            name = obj.safeString("name") ?: "Устройство",
            type = obj.safeString("type") ?: "player",
            canPlay = obj.safeBoolean("can_play") ?: true,
            isPlaying = obj.safeBoolean("is_playing") ?: false,
            currentTrack = currentTrack,
            positionMs = (obj.safeLong("position_ms") ?: 0L).coerceAtLeast(0L),
            durationMs = (obj.safeLong("duration_ms") ?: 0L).coerceAtLeast(0L),
            volume = (obj.safeFloat("volume") ?: 1.0f).coerceIn(0f, 1f),
            isMuted = obj.safeBoolean("is_muted", "muted") ?: false,
            repeatMode = obj.safeString("repeat_mode")?.lowercase() ?: "off",
            isShuffle = obj.safeBoolean("is_shuffle") ?: false,
            lastSeen = obj.safeDouble("last_seen") ?: 0.0,
            equalizer = equalizer,
            limiter = limiter,
            queue = obj.safeTrackList(context, "queue")
        )
    }
}

private class RemotePlaybackSessionDtoDeserializer : JsonDeserializer<RemotePlaybackSessionDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): RemotePlaybackSessionDto {
        if (!json.isJsonObject) {
            return RemotePlaybackSessionDto()
        }
        val obj = json.asJsonObject
        val currentTrack = obj.getNonNull("current_track")?.let { el ->
            runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
        }
        return RemotePlaybackSessionDto(
            currentTrack = currentTrack,
            positionMs = (obj.safeLong("position_ms") ?: 0L).coerceAtLeast(0L),
            durationMs = (obj.safeLong("duration_ms") ?: 0L).coerceAtLeast(0L),
            queue = obj.safeTrackList(context, "queue"),
            deviceName = obj.safeString("device_name") ?: "",
            savedAt = obj.safeDouble("saved_at") ?: 0.0
        )
    }
}

private class PartyMemberDtoDeserializer : JsonDeserializer<PartyMemberDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): PartyMemberDto {
        if (!json.isJsonObject) {
            return PartyMemberDto()
        }
        val obj = json.asJsonObject
        return PartyMemberDto(
            deviceId = obj.safeString("device_id") ?: "",
            name = obj.safeString("name") ?: "",
            isHost = obj.safeBoolean("is_host") ?: false
        )
    }
}

private class PartyInfoDtoDeserializer : JsonDeserializer<PartyInfoDto> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext
    ): PartyInfoDto {
        if (!json.isJsonObject) {
            return PartyInfoDto()
        }
        val obj = json.asJsonObject
        val currentTrack = obj.getNonNull("current_track")?.let { el ->
            runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
        }
        val membersArr = obj.safeJsonArray("members")
        val members = membersArr?.mapNotNull { el ->
            runCatching { context.deserialize<PartyMemberDto>(el, PartyMemberDto::class.java) }.getOrNull()
        } ?: emptyList()

        return PartyInfoDto(
            partyId = obj.safeString("party_id") ?: "",
            name = obj.safeString("name") ?: "Party Mode",
            hostDeviceId = obj.safeString("host_device_id") ?: "",
            isPlaying = obj.safeBoolean("is_playing") ?: false,
            currentTrack = currentTrack,
            anchorPositionMs = (obj.safeLong("anchor_position_ms") ?: 0L).coerceAtLeast(0L),
            computedPositionMs = (obj.safeLong("computed_position_ms") ?: 0L).coerceAtLeast(0L),
            members = members
        )
    }
}
