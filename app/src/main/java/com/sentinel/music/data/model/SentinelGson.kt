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
            .create()
    }
}

private fun JsonObject.getNonNull(vararg keys: String): JsonElement? {
    for (k in keys) {
        val el = get(k)
        if (el != null && !el.isJsonNull) return el
    }
    return null
}

private fun JsonObject.safeString(vararg keys: String): String? {
    val el = getNonNull(*keys) ?: return null
    return try {
        if (el.isJsonPrimitive) el.asString else null
    } catch (_: Exception) {
        null
    }
}

private fun JsonObject.safeInt(vararg keys: String): Int? {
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

private fun JsonObject.safeLong(vararg keys: String): Long? {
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

private fun JsonObject.safeFloat(vararg keys: String): Float? {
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

private fun JsonObject.safeDouble(vararg keys: String): Double? {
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

private fun JsonObject.safeBoolean(vararg keys: String): Boolean? {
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
        val tracksEl = obj.getNonNull("tracks")
        val tracks = if (tracksEl != null && tracksEl.isJsonArray) {
            tracksEl.asJsonArray.mapNotNull { el ->
                runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
            }
        } else emptyList()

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
        val tracksEl = obj.getNonNull("tracks")
        val tracks = if (tracksEl != null && tracksEl.isJsonArray) {
            tracksEl.asJsonArray.mapNotNull { el ->
                runCatching { context.deserialize<TrackDto>(el, TrackDto::class.java) }.getOrNull()
            }
        } else emptyList()

        return SmartPlaylistDto(
            id = obj.safeString("id") ?: "",
            title = obj.safeString("title") ?: "",
            description = obj.safeString("description"),
            trackCount = obj.safeInt("track_count") ?: tracks.size,
            tracks = tracks
        )
    }
}
