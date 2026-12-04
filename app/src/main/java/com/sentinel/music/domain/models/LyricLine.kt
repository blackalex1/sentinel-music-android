package com.sentinel.music.domain.models

import androidx.compose.runtime.Immutable

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val id: String = java.util.UUID.randomUUID().toString()
)
