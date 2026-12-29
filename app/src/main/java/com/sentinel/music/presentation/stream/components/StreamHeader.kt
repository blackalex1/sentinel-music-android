package com.sentinel.music.presentation.stream.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.presentation.components.media.TrackCover
import com.sentinel.music.ui.theme.SentinelTheme
import kotlin.math.roundToInt

@Composable
fun StreamHeader(
    currentTrack: TrackDto?,
    accentColor: Color,
    serverUrl: String,
    token: String,
    onNextStreamTrack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "StreamCoverDrag"
    )
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 50.dp.toPx() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth()
    ) {
        // Бейдж статуса потока
        Surface(
            color = c.primaryTint,
            shape = CircleShape,
            border = BorderStroke(1.dp, c.borderHighlight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.ElectricBolt,
                    contentDescription = null,
                    tint = c.primarySoft,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "ПОТОК АКТИВЕН",
                    color = c.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Обложка с мягким ореолом свечения
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .pointerInput(currentTrack?.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragOffset = 0f },
                        onDragEnd = {
                            if (dragOffset < -swipeThreshold) {
                                onNextStreamTrack?.invoke()
                            }
                            dragOffset = 0f
                        },
                        onDragCancel = { dragOffset = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragOffset = (dragOffset + dragAmount).coerceIn(-250f, 250f)
                        }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .size(185.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.4f),
                                Color.Transparent
                            )
                        )
                    )
            )

            TrackCover(
                trackId = currentTrack?.id,
                serverUrl = serverUrl,
                token = token,
                size = 165.dp,
                shapeRadius = 22.dp,
                customCoverUrl = currentTrack?.coverUrl
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = currentTrack?.title ?: "Запуск Потока...",
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Text(
            text = currentTrack?.artist ?: "Sentinel AI Music",
            fontSize = 13.sp,
            color = c.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp)
        )

        if (currentTrack?.safeAudioFormat?.equals("flac", ignoreCase = true) == true) {
            Surface(
                color = c.accentGreen,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.padding(top = 5.dp)
            ) {
                Text(
                    text = "FLAC LOSSLESS",
                    color = c.textOnAccent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}
