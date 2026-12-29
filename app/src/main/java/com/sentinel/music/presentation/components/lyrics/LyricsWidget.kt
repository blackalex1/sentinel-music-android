package com.sentinel.music.presentation.components.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.domain.models.LyricLine
import com.sentinel.music.domain.usecase.SyncLyricsUseCase
import com.sentinel.music.presentation.components.media.LocalDeferUncachedCovers
import com.sentinel.music.presentation.components.media.TrackCoverCache
import com.sentinel.music.ui.theme.SentinelTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@Composable
fun LyricsWidget(
    lyrics: List<LyricLine>,
    currentProgressMs: Long,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    progressMsFlow: StateFlow<Long>? = null,
    onLineClick: (Long) -> Unit = {}
) {
    val syncUseCase = remember { SyncLyricsUseCase() }
    val listState = rememberLazyListState()
    val centerOffsetPx = with(LocalDensity.current) { -100.dp.roundToPx() }
    val effectiveProgressMs = if (progressMsFlow != null) {
        progressMsFlow.collectAsState().value
    } else {
        currentProgressMs
    }

    // Плавное локальное время
    var smoothTimeMs by remember { mutableLongStateOf(effectiveProgressMs) }

    LaunchedEffect(effectiveProgressMs, isPlaying) {
        if (Math.abs(smoothTimeMs - effectiveProgressMs) > 400 || !isPlaying) {
            smoothTimeMs = effectiveProgressMs
        }
        if (isPlaying) {
            val startReal = System.currentTimeMillis()
            val initialSmooth = smoothTimeMs
            while (true) {
                val elapsed = System.currentTimeMillis() - startReal
                smoothTimeMs = initialSmooth + elapsed
                delay(80)
            }
        }
    }

    // O(log N) поиск текущей строки
    val activeIndex by remember(lyrics) {
        derivedStateOf { syncUseCase(lyrics, smoothTimeMs) }
    }

    // Автоматическая плавная прокрутка к активной строке по центру экрана
    LaunchedEffect(activeIndex, centerOffsetPx) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(
                index = activeIndex,
                scrollOffset = centerOffsetPx
            )
        }
    }

    val c = SentinelTheme.colors
    if (lyrics.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Текст песни недоступен",
                style = MaterialTheme.typography.bodyLarge,
                color = c.textMuted
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentPadding = PaddingValues(vertical = 200.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(lyrics, key = { _, item -> item.id }) { index, line ->
            val isActive = index == activeIndex
            val scale by animateFloatAsState(
                targetValue = if (isActive) 1.12f else 0.90f,
                animationSpec = tween(durationMillis = 300),
                label = "scale"
            )
            val alpha by animateFloatAsState(
                targetValue = if (isActive) 1.0f else 0.45f,
                animationSpec = tween(durationMillis = 300),
                label = "alpha"
            )

            Text(
                text = line.text,
                fontSize = 20.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                color = if (isActive) c.textPrimary else c.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .clickable { onLineClick(line.timeMs) }
            )
        }
    }
}
