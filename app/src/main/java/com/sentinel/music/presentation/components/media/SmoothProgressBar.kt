package com.sentinel.music.presentation.components.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Composable
fun SmoothProgressBar(
    baseProgressMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    progressMsFlow: StateFlow<Long>? = null
) {
    val liveProgressMs = if (progressMsFlow != null) {
        progressMsFlow.collectAsState().value
    } else {
        baseProgressMs
    }

    var smoothMs by remember { mutableLongStateOf(liveProgressMs) }
    val latestLiveMs by rememberUpdatedState(liveProgressMs)

    LaunchedEffect(liveProgressMs, isPlaying) {
        if (!isPlaying || kotlin.math.abs(smoothMs - liveProgressMs) > 450L) {
            smoothMs = liveProgressMs
        }
    }

    LaunchedEffect(isPlaying, durationMs) {
        if (!isPlaying || durationMs <= 0L) return@LaunchedEffect
        var lastTick = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(100)
            val now = android.os.SystemClock.elapsedRealtime()
            val dt = (now - lastTick).coerceAtLeast(0L)
            lastTick = now
            val target = latestLiveMs
            smoothMs = if (kotlin.math.abs(smoothMs - target) > 600L) {
                target
            } else {
                (smoothMs + dt).coerceAtMost(durationMs)
            }
        }
    }

    val progressRatio = if (durationMs > 0L) {
        (smoothMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val activeProgress = if (isDragging) dragProgress else progressRatio

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .pointerInput(durationMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isDragging = true
                        dragProgress = (down.position.x / size.width).coerceIn(0f, 1f)

                        val pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) break
                            change.consume()
                            dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                        }

                        isDragging = false
                        onSeek((dragProgress * durationMs).toLong())
                    }
                }
        ) {
            val themeColors = com.sentinel.music.ui.theme.SentinelTheme.colors
            val primaryColor = themeColors.primary
            val trackColor = themeColors.bgWell

            Canvas(modifier = Modifier.fillMaxSize()) {
                val barHeight = 4.dp.toPx()
                val yOffset = (size.height - barHeight) / 2

                // Флаг фоновой полосы
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, yOffset),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )

                // Заполненная часть
                val activeWidth = size.width * activeProgress
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(0f, yOffset),
                    size = Size(activeWidth, barHeight),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )

                // Круглый ползунок
                drawCircle(
                    color = themeColors.textPrimary,
                    radius = if (isDragging) 8.dp.toPx() else 5.dp.toPx(),
                    center = Offset(activeWidth, size.height / 2)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val currentSec = ((activeProgress * durationMs) / 1000).toLong()
            val totalSec = (durationMs / 1000)
            val timeColor = com.sentinel.music.ui.theme.SentinelTheme.colors.textMuted
            Text(formatTime(currentSec), style = MaterialTheme.typography.bodySmall, color = timeColor)
            Text(formatTime(totalSec), style = MaterialTheme.typography.bodySmall, color = timeColor)
        }
    }
}

private fun formatTime(seconds: Long): String {
    val safeSec = seconds.coerceAtLeast(0L)
    val m = safeSec / 60
    val s = safeSec % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}
