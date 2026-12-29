package com.sentinel.music.presentation.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme
import com.sentinel.music.data.api.AddTrackToPlaylistRequest
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.api.PlaylistDto
import com.sentinel.music.data.api.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AddToPlaylistDialog(
    track: TrackDto,
    api: MusicApiService,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isAdding by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val isTrackEligible = track.id > 0 && !track.isPreview

    LaunchedEffect(Unit) {
        if (!isTrackEligible) {
            isLoading = false
            return@LaunchedEffect
        }
        errorMessage = null
        try {
            val list = withContext(Dispatchers.IO) { api.getPlaylists() }
            playlists = list
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: "Не удалось загрузить плейлисты"
        } finally {
            isLoading = false
        }
    }

    fun add(playlist: PlaylistDto) {
        if (!isTrackEligible || isAdding) return
        isAdding = true
        errorMessage = null
        coroutineScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    api.addTrackToPlaylist(playlist.id, AddTrackToPlaylistRequest(trackId = track.id))
                }
                onSuccess()
            } catch (e: Exception) {
                isAdding = false
                errorMessage = e.localizedMessage ?: "Не удалось добавить трек в плейлист"
            }
        }
    }

    val colors = SentinelTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgModal,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text("Добавить в плейлист", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = colors.accentRose,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                when {
                    !isTrackEligible -> {
                        Text(
                            text = "Трек еще не добавлен в медиатеку сервера. Сначала скачайте его.",
                            color = colors.textMuted
                        )
                    }
                    isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(100.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.primary)
                        }
                    }
                    playlists.isEmpty() -> {
                        Text(
                            text = "У вас пока нет плейлистов. Создайте плейлист на вкладке «Плейлисты».",
                            color = colors.textMuted
                        )
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                            items(playlists, key = { it.id }) { pl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = !isAdding) { add(pl) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = null,
                                        tint = colors.primarySoft
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        pl.safeTitle,
                                        color = colors.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                HorizontalDivider(color = colors.borderSubtle)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}
