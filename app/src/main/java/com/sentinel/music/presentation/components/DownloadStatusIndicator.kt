package com.sentinel.music.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun DownloadStatusIndicator(
    isDownloaded: Boolean,
    modifier: Modifier = Modifier,
    isDownloading: Boolean = false,
    showText: Boolean = true
) {
    val colors = SentinelTheme.colors

    if (isDownloading) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
        ) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = colors.primarySoft,
                modifier = Modifier.size(11.dp)
            )
            if (showText) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Загрузка...",
                    fontSize = 10.sp,
                    color = colors.primarySoft,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    } else if (isDownloaded) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = colors.accentGreen.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, colors.accentGreen.copy(alpha = 0.3f)),
            modifier = modifier
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Скачан в кеш",
                    tint = colors.accentGreen,
                    modifier = Modifier.size(11.dp)
                )
                if (showText) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "В кеше",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accentGreen
                    )
                }
            }
        }
    }
}
