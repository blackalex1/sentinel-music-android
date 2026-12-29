package com.sentinel.music.presentation.playlists

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.api.PlaylistDetailsDto
import com.sentinel.music.data.api.PlaylistDto
import com.sentinel.music.data.api.TrackDto
import com.sentinel.music.data.model.SmartPlaylistDto
import com.sentinel.music.presentation.components.media.LocalDeferUncachedCovers
import com.sentinel.music.presentation.components.media.TrackCover
import com.sentinel.music.presentation.components.media.rememberIsFastScrolling
import com.sentinel.music.presentation.components.track.TrackActionDropdown

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistDto>,
    smartPlaylists: List<SmartPlaylistDto> = emptyList(),
    selectedPlaylistDetails: PlaylistDetailsDto?,
    isLoading: Boolean,
    errorMessage: String? = null,
    serverUrl: String,
    token: String,
    onLoadPlaylists: () -> Unit,
    onOpenPlaylist: (PlaylistDto) -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistDto) -> Unit = {},
    onBackFromPlaylist: () -> Unit,
    onCreatePlaylist: (String, onComplete: (Boolean, String?) -> Unit) -> Unit,
    onRenamePlaylist: (Int, String, onComplete: (Boolean, String?) -> Unit) -> Unit = { _, _, _ -> },
    onDeletePlaylist: (PlaylistDto) -> Unit,
    onRemoveTrackFromPlaylist: (Int, Int) -> Unit,
    onTrackClick: (TrackDto, List<TrackDto>) -> Unit,
    currentTrack: TrackDto?,
    downloadedTrackIds: Set<Int> = emptySet(),
    downloadingTrackIds: Set<Int> = emptySet(),
    onPlayNextClick: ((TrackDto) -> Unit)? = null,
    onAddToPlaylistClick: ((TrackDto) -> Unit)? = null,
    onReplaceTrackClick: ((TrackDto) -> Unit)? = null,
    onDownloadTrack: ((TrackDto) -> Unit)? = null,
    onDownloadPlaylistTracks: ((List<TrackDto>) -> Unit)? = null,
    onDeleteDownloadedTrack: ((TrackDto) -> Unit)? = null,
    onDeleteFromServerClick: ((TrackDto) -> Unit)? = null,
    onRefreshMetadataClick: ((TrackDto) -> Unit)? = null
) {
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistTitle by remember { mutableStateOf("") }
    var playlistToRename by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var renamePlaylistTitle by remember { mutableStateOf("") }
    var playlistToDelete by remember { mutableStateOf<PlaylistDto?>(null) }
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val openRenameDialog: (Int, String) -> Unit = { id, currentTitle ->
        renamePlaylistTitle = currentTitle
        playlistToRename = id to currentTitle
    }

    LaunchedEffect(Unit) {
        if (playlists.isEmpty() && selectedPlaylistDetails == null) {
            onLoadPlaylists()
        }
    }

    if (selectedPlaylistDetails != null) {
        val details = selectedPlaylistDetails
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackFromPlaylist) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад к плейлистам", tint = colors.textPrimary)
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(details.safeTitle, color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Треков: ${details.tracks.size}", color = colors.textMuted, fontSize = 12.sp)
                }
                if (details.id > 0) {
                    IconButton(onClick = { openRenameDialog(details.id, details.safeTitle) }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Переименовать плейлист",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (details.tracks.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
                            val first = details.tracks.first()
                            onTrackClick(first, details.tracks.drop(1))
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.primary,
                            contentColor = colors.textOnAccent
                        ),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = colors.textOnAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Играть", color = colors.textOnAccent, fontSize = 12.sp)
                    }
                }
                if (details.tracks.isNotEmpty() && (onDownloadPlaylistTracks != null || onDownloadTrack != null)) {
                    FilledTonalButton(
                        onClick = {
                            if (onDownloadPlaylistTracks != null) {
                                onDownloadPlaylistTracks(details.tracks)
                            } else {
                                details.tracks.take(10).forEach { track ->
                                    if (!downloadedTrackIds.contains(track.id)) {
                                        onDownloadTrack?.invoke(track)
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.accentGreen.copy(alpha = 0.16f),
                            contentColor = colors.accentGreen
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, colors.accentGreen.copy(alpha = 0.35f))
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, tint = colors.accentGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("В кеш", color = colors.accentGreen, fontSize = 12.sp)
                    }
                }
            }

            if (details.tracks.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("В этом плейлисте пока нет треков", color = colors.textMuted)
                }
            } else {
                val playlistListState = rememberLazyListState()
                val isFastScrolling by com.sentinel.music.presentation.components.media.rememberIsFastScrolling(playlistListState)
                CompositionLocalProvider(
                    com.sentinel.music.presentation.components.media.LocalDeferUncachedCovers provides isFastScrolling
                ) {
                LazyColumn(
                    state = playlistListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 100.dp)
                ) {
                    itemsIndexed(details.tracks, key = { index, track -> "${track.id}_$index" }, contentType = { _, _ -> "playlist_track" }) { index, track ->
                        val isPlayingCurrent = currentTrack?.id == track.id
                        val isDownloaded = downloadedTrackIds.contains(track.id)
                        val isDownloading = downloadingTrackIds.contains(track.id)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isPlayingCurrent) {
                                        Modifier.background(colors.primaryTint, RoundedCornerShape(12.dp))
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable {
                                    val upcoming = if (index + 1 < details.tracks.size) {
                                        details.tracks.subList(index + 1, details.tracks.size)
                                    } else emptyList()
                                    onTrackClick(track, upcoming)
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackCover(
                                trackId = track.id,
                                serverUrl = serverUrl,
                                token = token,
                                size = 46.dp,
                                shapeRadius = 8.dp,
                                customCoverUrl = track.coverUrl
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    track.safeTitle,
                                    color = if (isPlayingCurrent) colors.primarySoft else colors.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        track.safeArtist,
                                        modifier = Modifier.weight(1f, fill = false),
                                        color = colors.textMuted,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isDownloaded || isDownloading) {
                                        Spacer(Modifier.width(6.dp))
                                        com.sentinel.music.presentation.components.DownloadStatusIndicator(
                                            isDownloaded = isDownloaded,
                                            isDownloading = isDownloading,
                                            showText = true
                                        )
                                    }
                                }
                            }

                            if (details.id > 0) {
                                IconButton(
                                    onClick = { onRemoveTrackFromPlaylist(details.id, track.id) }
                                ) {
                                    Icon(
                                        Icons.Filled.RemoveCircleOutline,
                                        contentDescription = "Убрать из плейлиста",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            TrackActionDropdown(
                                track = track,
                                isDownloaded = isDownloaded,
                                onPlayNextClick = onPlayNextClick,
                                onAddToPlaylistClick = onAddToPlaylistClick,
                                onReplaceTrackClick = onReplaceTrackClick,
                                onDownloadTrack = onDownloadTrack,
                                onDeleteDownloadedTrack = onDeleteDownloadedTrack,
                                onDeleteFromServerClick = onDeleteFromServerClick,
                                onRefreshMetadataClick = onRefreshMetadataClick
                            )
                        }
                        HorizontalDivider(color = colors.borderSubtle)
                    }
                }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Мои плейлисты",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onLoadPlaylists) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Обновить", tint = colors.textSecondary)
                    }
                    FilledTonalButton(
                        onClick = { showCreateDialog = true },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.primary,
                            contentColor = colors.textOnAccent
                        )
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = colors.textOnAccent)
                        Spacer(Modifier.width(4.dp))
                        Text("Создать", color = colors.textOnAccent)
                    }
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    color = colors.accentRose,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            if (isLoading && playlists.isEmpty() && smartPlaylists.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            } else if (playlists.isEmpty() && smartPlaylists.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Нет созданных плейлистов", color = colors.textMuted)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 100.dp, top = 4.dp)
                ) {
                    if (smartPlaylists.isNotEmpty()) {
                        item {
                            Text(
                                text = "Умные подборки",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primarySoft,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                        itemsIndexed(smartPlaylists, key = { idx, sp -> "smart_${sp.id}_$idx" }) { _, sp ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenSmartPlaylist(sp) },
                                shape = RoundedCornerShape(12.dp),
                                color = colors.bgCard,
                                border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderHighlight)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.primaryTint),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = colors.accentAmber,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sp.safeTitle,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = "${sp.tracks.size} треков",
                                            fontSize = 12.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                    Icon(
                                        Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.textMuted
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(10.dp)) }
                    }

                    itemsIndexed(playlists, key = { index, pl -> "${pl.id}_$index" }) { _, pl ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenPlaylist(pl) },
                            shape = RoundedCornerShape(12.dp),
                            color = colors.bgCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.bgWell),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = null,
                                        tint = colors.primarySoft,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }

                                Spacer(Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.safeTitle,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "${pl.trackCount} треков",
                                        fontSize = 13.sp,
                                        color = colors.textMuted
                                    )
                                }

                                IconButton(onClick = { openRenameDialog(pl.id, pl.safeTitle) }) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = "Переименовать плейлист",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                IconButton(onClick = { playlistToDelete = pl }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Удалить плейлист",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Icon(
                                    Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Новый плейлист", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistTitle,
                    onValueChange = { newPlaylistTitle = it },
                    placeholder = { Text("Название плейлиста", color = colors.textDim) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderColor,
                        focusedContainerColor = colors.bgWell,
                        unfocusedContainerColor = colors.bgWell,
                        cursorColor = colors.primary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val title = newPlaylistTitle.trim()
                        if (title.isNotBlank()) {
                            onCreatePlaylist(title) { success, msg ->
                                if (success) {
                                    newPlaylistTitle = ""
                                    showCreateDialog = false
                                }
                                msg?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.textOnAccent
                    )
                ) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
                ) {
                    Text("Отмена")
                }
            }
        )
    }

    val pendingRename = playlistToRename
    if (pendingRename != null) {
        AlertDialog(
            onDismissRequest = { playlistToRename = null },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Переименовать плейлист", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renamePlaylistTitle,
                    onValueChange = { renamePlaylistTitle = it },
                    placeholder = { Text("Новое название", color = colors.textDim) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderColor,
                        focusedContainerColor = colors.bgWell,
                        unfocusedContainerColor = colors.bgWell,
                        cursorColor = colors.primary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = renamePlaylistTitle.trim()
                        if (trimmed.isNotBlank()) {
                            onRenamePlaylist(pendingRename.first, trimmed) { success, msg ->
                                if (success) {
                                    playlistToRename = null
                                }
                                msg?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                            }
                        } else {
                            Toast.makeText(context, "Введите название плейлиста", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.textOnAccent
                    )
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { playlistToRename = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
                ) {
                    Text("Отмена")
                }
            }
        )
    }

    val pendingDelete = playlistToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Удалить плейлист?") },
            text = { Text("Плейлист «${pendingDelete.safeTitle}» будет удален. Треки из медиатеки не удаляются.") },
            confirmButton = {
                Button(
                    onClick = {
                        val target = pendingDelete
                        playlistToDelete = null
                        onDeletePlaylist(target)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentRose,
                        contentColor = colors.textOnAccent
                    )
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { playlistToDelete = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
                ) {
                    Text("Отмена")
                }
            }
        )
    }
}
