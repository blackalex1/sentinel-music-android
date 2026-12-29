package com.sentinel.music

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.MusicService
import com.sentinel.music.presentation.auth.LoginScreen
import com.sentinel.music.presentation.main.MainScreen
import com.sentinel.music.ui.theme.SentinelAmbientBackdrop
import com.sentinel.music.ui.theme.SentinelAppTheme
import com.sentinel.music.ui.theme.SentinelThemeId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)
    private val sessionManager by lazy { SessionManager(this) }

    private fun startAndBindMusicService() {
        val serviceIntent = Intent(this, MusicService::class.java)
        runCatching { startService(serviceIntent) }
        if (controllerFuture == null) {
            val sessionToken = SessionToken(this, ComponentName(this, MusicService::class.java))
            val future = MediaController.Builder(this, sessionToken).buildAsync()
            controllerFuture = future
            future.addListener({
                try {
                    val controller = future.get()
                    runOnUiThread {
                        mediaController = controller
                    }
                } catch (e: Exception) {
                    Log.w("MainActivity", "Не удалось подключиться к MediaController: ${e.message}")
                    runOnUiThread {
                        if (controllerFuture === future) {
                            controllerFuture = null
                        }
                        mediaController = null
                    }
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun releaseServiceAndController() {
        runCatching {
            mediaController?.pause()
            mediaController?.stop()
        }
        controllerFuture?.let {
            runCatching { MediaController.releaseFuture(it) }
        }
        controllerFuture = null
        mediaController = null
        runCatching { stopService(Intent(this, MusicService::class.java)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Безопасная валидация точки входа для экспортированной активности
        val action = intent?.action
        if (action != null && action != Intent.ACTION_MAIN && action != Intent.ACTION_VIEW) {
            Log.w("MainActivity", "Received unexpected external intent action: $action")
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }

        if (sessionManager.isLoggedIn) {
            startAndBindMusicService()
        }

        setContent {
            val selectedThemeIdRaw by sessionManager.uiThemeFlow.collectAsState()
            val themeId = SentinelThemeId.fromId(selectedThemeIdRaw)
            SentinelAppTheme(themeId = themeId) {
                SentinelAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
                    var isLoggedIn by remember { mutableStateOf(sessionManager.isLoggedIn) }

                    LaunchedEffect(isLoggedIn) {
                        if (isLoggedIn) {
                            startAndBindMusicService()
                        }
                    }

                    val hasValidUrl = remember(sessionManager.serverUrl) {
                        sessionManager.serverUrl.trim().toHttpUrlOrNull() != null
                    }

                    if (!isLoggedIn || !hasValidUrl) {
                        LaunchedEffect(hasValidUrl, isLoggedIn) {
                            if (isLoggedIn && !hasValidUrl) {
                                sessionManager.logout()
                                isLoggedIn = false
                            }
                        }
                        LoginScreen(
                            sessionManager = sessionManager,
                            onLoginSuccess = {
                                isLoggedIn = true
                            }
                        )
                    } else {
                        val api = remember(sessionManager.serverUrl, sessionManager.token) {
                            NetworkClient.createApiService(sessionManager)
                        }
                        MainScreen(
                            api = api,
                            sessionManager = sessionManager,
                            controllerProvider = { mediaController },
                            onLogout = {
                                val hasSession = sessionManager.isLoggedIn && sessionManager.serverUrl.isNotBlank()
                                val logoutApi = if (hasSession) api else null
                                lifecycleScope.launch {
                                    if (logoutApi != null) {
                                        withTimeoutOrNull(2500L) {
                                            withContext(Dispatchers.IO) {
                                                runCatching { logoutApi.logout() }
                                            }
                                        }
                                    }
                                    releaseServiceAndController()
                                    viewModelStore.clear()
                                    sessionManager.logout()
                                    isLoggedIn = false
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        controllerFuture?.let {
            runCatching { MediaController.releaseFuture(it) }
        }
        controllerFuture = null
        super.onDestroy()
    }
}
