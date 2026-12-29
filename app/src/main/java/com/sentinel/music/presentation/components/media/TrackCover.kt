package com.sentinel.music.presentation.components.media

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import coil.memory.MemoryCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import kotlin.math.abs

private val COVER_SHAPE_8 = RoundedCornerShape(8.dp)
private val COVER_SHAPE_10 = RoundedCornerShape(10.dp)

/**
 * При true (быстрый флинг по списку) TrackCover пропускает сетевые и дисковые запросы
 * для ещё не закешированных обложек, но мгновенно отображает обложки из MemoryCache.
 */
val LocalDeferUncachedCovers = compositionLocalOf { false }

/**
 * Централизованная инвалидация кеша обложек Coil (MemoryCache + DiskCache + ревизия URL)
 * после принудительного обновления метаданных или замены версии трека на сервере.
 */
object TrackCoverCache {
    private val _revisions = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val revisions: StateFlow<Map<Int, Int>> = _revisions.asStateFlow()

    @OptIn(ExperimentalCoilApi::class)
    fun invalidateTrack(context: android.content.Context, trackId: Int, serverUrl: String) {
        if (trackId <= 0) return
        val clean = serverUrl.trim().removeSuffix("/")
        if (clean.isNotBlank()) {
            val urls = listOf(
                "$clean/api/covers/$trackId",
                "$clean/api/covers/$trackId?size=160"
            )
            runCatching {
                val loader = Coil.imageLoader(context.applicationContext)
                urls.forEach { u ->
                    loader.memoryCache?.remove(MemoryCache.Key(u))
                    loader.diskCache?.remove(u)
                }
            }
        }
        _revisions.update { cur -> cur + (trackId to ((cur[trackId] ?: 0) + 1)) }
    }
}

/**
 * Отслеживает быстрый флинг в LazyColumn с нулевыми аллокациями в snapshotFlow.
 */
@Composable
fun rememberIsFastScrolling(listState: LazyListState): State<Boolean> {
    val isFastScrolling = remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        var prevIndex = listState.firstVisibleItemIndex
        var prevTimeMs = SystemClock.uptimeMillis()
        var lastFastMs = 0L
        snapshotFlow {
            (listState.firstVisibleItemIndex.toLong() shl 1) or
                (if (listState.isScrollInProgress) 1L else 0L)
        }.collect { packed ->
            val index = (packed ushr 1).toInt()
            val inProgress = (packed and 1L) != 0L
            val now = SystemClock.uptimeMillis()

            if (!inProgress) {
                if (isFastScrolling.value) {
                    isFastScrolling.value = false
                }
                prevIndex = index
                prevTimeMs = now
                return@collect
            }

            val itemDelta = abs(index - prevIndex)
            val dt = (now - prevTimeMs).coerceAtLeast(1L)
            val speedItemsPerSec = (itemDelta * 1000f) / dt
            if (itemDelta >= 2 || speedItemsPerSec >= 18f) {
                if (!isFastScrolling.value) {
                    isFastScrolling.value = true
                }
                lastFastMs = now
            } else if (isFastScrolling.value && now - lastFastMs > 140L) {
                isFastScrolling.value = false
            }

            if (itemDelta > 0) {
                prevIndex = index
                prevTimeMs = now
            }
        }
    }
    return isFastScrolling
}

@Composable
fun TrackCover(
    trackId: Int?,
    serverUrl: String,
    token: String = "",
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    shapeRadius: Dp = 8.dp,
    contentScale: ContentScale = ContentScale.Crop,
    customCoverUrl: String? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val deferUncached = LocalDeferUncachedCovers.current
    val coverRevisions by TrackCoverCache.revisions.collectAsState()
    val rev = if (trackId != null && trackId > 0) coverRevisions[trackId] ?: 0 else 0

    val coverUrl = remember(trackId, serverUrl, size, customCoverUrl, rev) {
        if (!customCoverUrl.isNullOrBlank()) {
            customCoverUrl
        } else if (trackId == null || trackId <= 0 || serverUrl.isBlank()) {
            null
        } else {
            val clean = serverUrl.trim().removeSuffix("/")
            val base = "$clean/api/covers/$trackId"
            val sized = if (size <= 96.dp) "$base?size=160" else base
            if (rev > 0) {
                "$sized${if ('?' in sized) '&' else '?'}rev=$rev"
            } else {
                sized
            }
        }
    }

    val pxSize = remember(density, size) {
        with(density) { size.roundToPx() }
    }

    val shape = remember(shapeRadius) {
        when (shapeRadius) {
            8.dp -> COVER_SHAPE_8
            10.dp -> COVER_SHAPE_10
            else -> RoundedCornerShape(shapeRadius)
        }
    }

    val themeColors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val placeholderPainter = androidx.compose.runtime.remember(themeColors.coverBg) { ColorPainter(themeColors.coverBg) }

    if (coverUrl == null) {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(themeColors.coverBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = themeColors.textDim,
                modifier = Modifier.size(size * 0.45f)
            )
        }
        return
    }

    // Если строка уже запрашивалась с полной политикой, при последующем старте скролла
    // не сбрасываем её запрос; дозагружаем только элементы, появившиеся во время флинга.
    var wasDeferred by remember(coverUrl, pxSize) { mutableStateOf(deferUncached) }
    if (!deferUncached && wasDeferred) {
        wasDeferred = false
    }
    val effectiveDefer = deferUncached && wasDeferred

    val imageRequest = remember(coverUrl, pxSize, effectiveDefer) {
        val builder = ImageRequest.Builder(context)
            .data(coverUrl)
            .crossfade(false)
            .size(pxSize, pxSize)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .memoryCacheKey(coverUrl)
            .diskCacheKey(coverUrl)
        if (effectiveDefer) {
            builder
                .diskCachePolicy(CachePolicy.DISABLED)
                .networkCachePolicy(CachePolicy.DISABLED)
        }
        builder.build()
    }

    AsyncImage(
        model = imageRequest,
        contentDescription = "Обложка трека",
        placeholder = placeholderPainter,
        error = placeholderPainter,
        fallback = placeholderPainter,
        contentScale = contentScale,
        modifier = modifier
            .size(size)
            .clip(shape)
    )
}
