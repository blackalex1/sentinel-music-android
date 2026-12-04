package com.sentinel.music

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.player.MusicService
import com.sentinel.music.presentation.auth.LoginScreen
import com.sentinel.music.presentation.main.MainScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF121212))) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF121212)) {
                    var isLoggedIn by remember { mutableStateOf(sessionManager.isLoggedIn) }

                    LaunchedEffect(isLoggedIn) {
                        if (isLoggedIn) {
                            startAndBindMusicService()
                        }
                    }

                    if (!isLoggedIn) {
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
                                if (logoutApi != null) {
                                    CoroutineScope(Dispatchers.IO).launch {
                                        runCatching { logoutApi.logout() }
                                    }
                                }
                                releaseServiceAndController()
                                viewModelStore.clear()
                                sessionManager.logout()
                                isLoggedIn = false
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
