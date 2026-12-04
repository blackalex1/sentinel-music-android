package com.sentinel.music.presentation.main.modules

import com.sentinel.music.data.api.CreatePlaylistRequest
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.api.UpdatePlaylistRequest
import com.sentinel.music.data.model.PlaylistDetailsDto
import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.model.SmartPlaylistDto
import com.sentinel.music.presentation.main.MainUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Модуль управления плейлистами и умными подборками, сохраняющий состояние списка и открытого плейлиста во ViewModel.
 */
class PlaylistsModule(
    private val scope: CoroutineScope,
    private val api: MusicApiService,
    private val uiStateFlow: MutableStateFlow<MainUiState>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    fun loadPlaylists() {
        scope.launch {
            uiStateFlow.update { it.copy(isLoadingPlaylists = true, playlistsError = null) }
            try {
                val (list, smarts) = withContext(ioDispatcher) {
                    val pl = api.getPlaylists()
                    val smartList = listOfNotNull(
                        runCatching { api.getSmartForgottenFavorites() }.getOrNull(),
                        runCatching { api.getSmartHeavyRotation() }.getOrNull()
                    )
                    pl to smartList
                }
                uiStateFlow.update {
                    it.copy(
                        playlists = list,
                        smartPlaylists = smarts,
                        isLoadingPlaylists = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                uiStateFlow.update {
                    it.copy(
                        isLoadingPlaylists = false,
                        playlistsError = e.localizedMessage ?: "Не удалось загрузить плейлисты"
                    )
                }
            }
        }
    }

    fun openPlaylist(playlistId: Int) {
        scope.launch {
            uiStateFlow.update { it.copy(isLoadingPlaylists = true, playlistsError = null) }
            try {
                val details = withContext(ioDispatcher) { api.getPlaylistDetails(playlistId) }
                uiStateFlow.update {
                    it.copy(selectedPlaylistDetails = details, isLoadingPlaylists = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                uiStateFlow.update {
                    it.copy(
                        isLoadingPlaylists = false,
                        playlistsError = e.localizedMessage ?: "Не удалось открыть плейлист"
                    )
                }
            }
        }
    }

    fun openSmartPlaylist(smart: SmartPlaylistDto) {
        val syntheticId = if (smart.id.contains("heavy")) -102 else -101
        uiStateFlow.update {
            it.copy(
                selectedPlaylistDetails = PlaylistDetailsDto(
                    id = syntheticId,
                    title = smart.safeTitle,
                    description = smart.description,
                    tracks = smart.tracks
                ),
                playlistsError = null
            )
        }
    }

    fun closePlaylistDetails() {
        uiStateFlow.update { it.copy(selectedPlaylistDetails = null) }
    }

    fun createPlaylist(title: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        val clean = title.trim()
        if (clean.isBlank()) {
            onComplete(false, "Название плейлиста не может быть пустым")
            return
        }
        if (clean.lowercase() in RESERVED_PLAYLIST_TITLES) {
            onComplete(false, "Это название зарезервировано системой")
            return
        }
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    api.createPlaylist(CreatePlaylistRequest(title = clean))
                }
                loadPlaylists()
                onComplete(true, "Плейлист «$clean» создан")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, extractErrorMessage(e, "Не удалось создать плейлист"))
            }
        }
    }

    fun renamePlaylist(playlistId: Int, newTitle: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        if (playlistId <= 0) {
            onComplete(false, "Нельзя переименовать системный или умный плейлист")
            return
        }
        val clean = newTitle.trim()
        if (clean.isBlank()) {
            onComplete(false, "Название плейлиста не может быть пустым")
            return
        }
        if (clean.length > 200) {
            onComplete(false, "Название плейлиста слишком длинное (максимум 200 символов)")
            return
        }
        if (clean.lowercase() in RESERVED_PLAYLIST_TITLES) {
            onComplete(false, "Это название зарезервировано системой")
            return
        }
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    api.updatePlaylist(playlistId, UpdatePlaylistRequest(title = clean))
                }
                uiStateFlow.update { state ->
                    val updatedPlaylists = state.playlists.map { pl ->
                        if (pl.id == playlistId) pl.copy(title = clean) else pl
                    }
                    val currentDetails = state.selectedPlaylistDetails
                    val updatedDetails = if (currentDetails != null && currentDetails.id == playlistId) {
                        currentDetails.copy(title = clean)
                    } else {
                        currentDetails
                    }
                    state.copy(
                        playlists = updatedPlaylists,
                        selectedPlaylistDetails = updatedDetails
                    )
                }
                loadPlaylists()
                onComplete(true, "Плейлист переименован в «$clean»")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, extractErrorMessage(e, "Не удалось переименовать плейлист"))
            }
        }
    }

    private fun extractErrorMessage(e: Exception, fallback: String): String {
        if (e is retrofit2.HttpException) {
            val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = runCatching {
                    SentinelGson.gson.fromJson(raw, Map::class.java)["detail"] as? String
                }.getOrNull()
                if (!parsed.isNullOrBlank()) return parsed
            }
        }
        return e.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
    }

    companion object {
        private val RESERVED_PLAYLIST_TITLES = setOf("поток", "stream", "discovery_buffer")
    }

    fun removeTrackFromPlaylist(playlistId: Int, trackId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        if (playlistId <= 0) return
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    api.removeTrackFromPlaylist(playlistId, trackId)
                }
                uiStateFlow.update { state ->
                    val currentDetails = state.selectedPlaylistDetails
                    val updatedDetails = if (currentDetails != null && currentDetails.id == playlistId) {
                        currentDetails.copy(tracks = currentDetails.tracks.filterNot { it.id == trackId })
                    } else {
                        currentDetails
                    }
                    state.copy(selectedPlaylistDetails = updatedDetails)
                }
                loadPlaylists()
                onComplete(true, "Трек удален из плейлиста")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Не удалось удалить трек из плейлиста")
            }
        }
    }

    fun deletePlaylist(playlistId: Int, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        scope.launch {
            try {
                withContext(ioDispatcher) {
                    api.deletePlaylist(playlistId)
                }
                uiStateFlow.update { state ->
                    state.copy(
                        playlists = state.playlists.filterNot { it.id == playlistId },
                        selectedPlaylistDetails = if (state.selectedPlaylistDetails?.id == playlistId) null else state.selectedPlaylistDetails
                    )
                }
                loadPlaylists()
                onComplete(true, "Плейлист удален")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Не удалось удалить плейлист")
            }
        }
    }
}
