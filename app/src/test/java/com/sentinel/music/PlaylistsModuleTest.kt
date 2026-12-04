package com.sentinel.music

import com.sentinel.music.data.model.PlaylistDetailsDto
import com.sentinel.music.data.model.PlaylistDto
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.modules.PlaylistsModule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistsModuleTest {

    @Test
    fun `renamePlaylist updates state list, active details and trims title`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val api = FakeMusicApiService().apply {
            storedPlaylists.add(PlaylistDto(id = 7, title = "Старое название", trackCount = 3))
        }
        val state = MutableStateFlow(
            MainUiState(
                playlists = api.storedPlaylists.toList(),
                selectedPlaylistDetails = PlaylistDetailsDto(id = 7, title = "Старое название", tracks = emptyList())
            )
        )
        val module = PlaylistsModule(this, api, state, ioDispatcher = dispatcher)

        var ok = false
        var msg: String? = null
        module.renamePlaylist(7, "  Новое название  ") { success, message ->
            ok = success
            msg = message
        }
        advanceUntilIdle()

        assertTrue(ok)
        assertEquals("Плейлист переименован в «Новое название»", msg)
        assertEquals(1, api.recordedPlaylistRenames.size)
        assertEquals(7 to "Новое название", api.recordedPlaylistRenames.first().let { it.first to it.second.title })
        assertEquals("Новое название", state.value.playlists.first().title)
        assertEquals("Новое название", state.value.selectedPlaylistDetails?.title)
    }

    @Test
    fun `renamePlaylist rejects blank, reserved and smart playlist ids`() = runTest {
        val api = FakeMusicApiService()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = MutableStateFlow(MainUiState())
        val module = PlaylistsModule(this, api, state, ioDispatcher = dispatcher)

        var blankOk = true
        module.renamePlaylist(1, "   ") { success, _ -> blankOk = success }
        var reservedOk = true
        module.renamePlaylist(1, "Stream") { success, _ -> reservedOk = success }
        var smartOk = true
        module.renamePlaylist(-101, "Smart") { success, _ -> smartOk = success }
        advanceUntilIdle()

        assertFalse(blankOk)
        assertFalse(reservedOk)
        assertFalse(smartOk)
        assertTrue(api.recordedPlaylistRenames.isEmpty())
    }

    @Test
    fun `renamePlaylist reports server error without crashing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val api = FakeMusicApiService().apply {
            storedPlaylists.add(PlaylistDto(id = 5, title = "Rock", trackCount = 1))
            playlistRenameError = IllegalStateException("Сервер недоступен")
        }
        val state = MutableStateFlow(MainUiState(playlists = api.storedPlaylists.toList()))
        val module = PlaylistsModule(this, api, state, ioDispatcher = dispatcher)

        var ok = true
        var msg: String? = null
        module.renamePlaylist(5, "Metal") { success, message ->
            ok = success
            msg = message
        }
        advanceUntilIdle()

        assertFalse(ok)
        assertEquals("Сервер недоступен", msg)
        assertEquals("Rock", state.value.playlists.first().title)
    }
}
