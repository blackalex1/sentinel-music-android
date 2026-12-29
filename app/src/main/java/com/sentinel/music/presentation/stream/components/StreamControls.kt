package com.sentinel.music.presentation.stream.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun StreamControls(
    isPlaying: Boolean,
    isLiked: Boolean,
    isDisliked: Boolean,
    onPlayPause: () -> Unit,
    onNextStreamTrack: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onOpenLyricsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    val haptic = LocalHapticFeedback.current

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth()
    ) {
        // Панель основных кнопок управления
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Дизлайк
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDislike()
                },
                shape = CircleShape,
                color = c.bgCard,
                border = BorderStroke(1.dp, c.borderColor),
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isDisliked) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                        contentDescription = "Дизлайк",
                        tint = if (isDisliked) c.accentRose else c.textMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Play / Pause FAB
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .shadow(10.dp, CircleShape, spotColor = c.primary)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(c.primarySoft, c.primary)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Играть",
                        tint = c.textOnAccent,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            // Следующий трек Потока
            Surface(
                onClick = onNextStreamTrack,
                shape = CircleShape,
                color = c.bgCard,
                border = BorderStroke(1.dp, c.borderColor),
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Следующий трек",
                        tint = c.textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Лайк (Сердечко)
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLike()
                },
                shape = CircleShape,
                color = c.bgCard,
                border = BorderStroke(1.dp, c.borderColor),
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Лайк",
                        tint = if (isLiked) c.accentLike else c.textMuted,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Караоке текст
        Surface(
            onClick = onOpenLyricsClick,
            shape = CircleShape,
            color = c.primaryTint,
            border = BorderStroke(1.dp, c.borderHighlight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = null,
                    tint = c.primarySoft,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Текст песни и караоке",
                    color = c.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
