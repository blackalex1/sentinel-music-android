package com.sentinel.music.data.model

import com.google.gson.annotations.SerializedName

data class LyricItemDto(
    @SerializedName("time_ms") val timeMs: Long = 0L,
    val text: String = ""
)

data class LyricsResponse(
    val synced: Boolean = false,
    val lines: List<LyricItemDto> = emptyList(),
    val raw: String? = null
) {
    val safeLines: List<LyricItemDto> get() = lines
    val safeRaw: String get() = raw ?: ""
}
