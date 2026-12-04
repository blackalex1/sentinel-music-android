package com.sentinel.music.data.model

import com.google.gson.annotations.SerializedName

data class PlaylistDto(
    val id: Int,
    val title: String,
    val description: String? = null,
    @SerializedName("track_count") val trackCount: Int = 0
) {
    val safeTitle: String get() = title.takeIf { it.isNotBlank() } ?: "Без названия"
}

data class PlaylistDetailsDto(
    val id: Int,
    val title: String,
    val description: String? = null,
    val tracks: List<TrackDto> = emptyList()
) {
    val safeTitle: String get() = title.takeIf { it.isNotBlank() } ?: "Без названия"
    val safeTracks: List<TrackDto> get() = tracks
}

data class SmartPlaylistDto(
    val id: String,
    val title: String,
    val description: String? = null,
    @SerializedName("track_count") val trackCount: Int = 0,
    val tracks: List<TrackDto> = emptyList()
) {
    val safeTitle: String get() = title.takeIf { it.isNotBlank() } ?: "Умный плейлист"
}

data class PlaybackEventRequest(
    @SerializedName("track_id") val trackId: Int,
    @SerializedName("listened_duration") val listenedDuration: Double = 0.0,
    val completed: Boolean = false,
    val skipped: Boolean = false
)

data class CreatePlaylistRequest(
    val title: String,
    val description: String? = null
)

data class UpdatePlaylistRequest(
    val title: String? = null,
    val description: String? = null
)

data class AddTrackToPlaylistRequest(
    @SerializedName("track_id") val trackId: Int
)

data class StreamOptionDto(
    val id: String,
    val name: String,
    val description: String? = null
)
