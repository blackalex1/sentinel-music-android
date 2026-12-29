package com.sentinel.music.presentation.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.sentinel.music.ui.theme.SentinelTheme
import com.sentinel.music.data.api.CertPinInfo
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.model.AuthRequest
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.presentation.auth.components.AuthHeader
import com.sentinel.music.presentation.auth.components.AuthModeToggle
import com.sentinel.music.presentation.auth.components.ManualLoginForm
import com.sentinel.music.presentation.auth.components.QrCameraScannerDialog
import com.sentinel.music.presentation.auth.components.QrTokenDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.UnknownHostException

private data class PendingQrAuth(
    val cleanUrl: String,
    val token: String,
    val username: String,
    val isAdmin: Boolean,
    val certPin: String
)

internal fun isUnknownHostThrowable(t: Throwable?): Boolean {
    var cur = t
    var depth = 0
    while (cur != null && depth < 12) {
        if (cur is UnknownHostException) return true
        val msg = cur.message.orEmpty()
        if (msg.contains("Unable to resolve host", ignoreCase = true) ||
            msg.contains("No address associated with hostname", ignoreCase = true)
        ) {
            return true
        }
        cur = cur.cause
        depth++
    }
    return false
}

internal fun formatConnectErrorMessage(
    e: Throwable,
    targetUrl: String,
    isQrAuth: Boolean = false
): String {
    val hostHint = runCatching { java.net.URI.create(targetUrl).host.orEmpty() }.getOrDefault("")
    if (isUnknownHostThrowable(e)) {
        val displayHost = hostHint.ifBlank { targetUrl }
        return "Сервер «$displayHost» не найден по DNS (Unable to resolve host). " +
            "Если используется локальный домен (.home/.local), отключите «Частный DNS-сервер» (Private DNS) " +
            "в настройках Android или укажите прямой LAN IP (например https://192.168.1.x:8000)."
    }
    val msg = e.localizedMessage ?: "Ошибка сети"
    return when {
        msg.contains("401", ignoreCase = true) ->
            if (isQrAuth) "Токен QR-кода недействителен или отозван (401)" else "Неверный логин или пароль"
        msg.contains("403", ignoreCase = true) -> "Публичная регистрация отключена администратором сервера (403)"
        msg.contains("400", ignoreCase = true) -> "Пользователь уже существует или неверные данные"
        msg.contains("CLEARTEXT communication", ignoreCase = true) ->
            "Открытый HTTP запрещен политикой безопасности. Используйте https://."
        msg.contains("Failed to connect", ignoreCase = true) || msg.contains("Connection refused", ignoreCase = true) ->
            "Не удалось подключиться к серверу $targetUrl. Проверьте IP и запущен ли сервер."
        else -> "Ошибка подключения: $msg"
    }
}

@Composable
fun LoginScreen(
    sessionManager: SessionManager,
    onLoginSuccess: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var isRegisterMode by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(sessionManager.keystoreErrorMessage) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var showCameraScanner by remember { mutableStateOf(false) }
    var showManualQrDialog by remember { mutableStateOf(false) }
    var pendingTofuCert by remember { mutableStateOf<CertPinInfo?>(null) }
    var pendingQrAuth by remember { mutableStateOf<PendingQrAuth?>(null) }

    fun validateServerUrl(rawUrl: String): String? {
        val clean = rawUrl.trim().removeSuffix("/")
        if (clean.isBlank()) {
            errorMessage = "Укажите адрес сервера (например https://192.168.1.10:8000)"
            return null
        }
        val parsed = okhttp3.HttpUrl.Companion.run { clean.toHttpUrlOrNull() }
        if (parsed == null || parsed.host.isBlank()) {
            errorMessage = "Некорректный URL сервера: используйте http(s)://хост:порт"
            return null
        }
        if (parsed.scheme.equals("http", ignoreCase = true) && !com.sentinel.music.BuildConfig.DEBUG) {
            errorMessage = "Открытый HTTP отключен в релизной сборке. Используйте HTTPS (самоподписанный сертификат можно подтвердить по SHA-256)."
            return null
        }
        return clean
    }

    fun handleAuthException(
        e: Exception,
        targetUrl: String,
        isQrAuth: Boolean,
        pendingQr: PendingQrAuth? = null
    ) {
        val certErr = NetworkClient.findUntrustedCertError(e)
        val hostHint = runCatching { java.net.URI.create(targetUrl).host.orEmpty() }.getOrDefault("")
        val rejectedCert = if (certErr == null && hostHint.isNotBlank()) {
            NetworkClient.consumeRejectedCert(hostHint)
        } else {
            certErr?.certInfo
        }
        if (rejectedCert != null) {
            pendingQrAuth = pendingQr
            pendingTofuCert = rejectedCert
            return
        }
        pendingQrAuth = null
        errorMessage = formatConnectErrorMessage(e, targetUrl, isQrAuth = isQrAuth)
    }

    fun performAuth() {
        errorMessage = null
        infoMessage = null
        pendingQrAuth = null
        focusManager.clearFocus()

        if (!sessionManager.isSecureStorageAvailable) {
            errorMessage = sessionManager.keystoreErrorMessage
                ?: "Защищённое хранилище Android Keystore недоступно"
            return
        }

        val cleanUrl = validateServerUrl(serverUrl) ?: return
        val cleanUser = username.trim()
        val cleanPass = password.trim()

        if (cleanUser.length < 3) {
            errorMessage = "Имя пользователя должно быть не короче 3 символов"
            return
        }
        if (cleanPass.length < 4) {
            errorMessage = "Пароль должен быть не короче 4 символов"
            return
        }

        isLoading = true
        coroutineScope.launch {
            try {
                val probeApi = NetworkClient.createProbeService(cleanUrl, sessionManager)
                val req = AuthRequest(username = cleanUser, password = cleanPass, deviceName = "Android App")

                val response = withContext(Dispatchers.IO) {
                    if (isRegisterMode) {
                        probeApi.register(req)
                    } else {
                        probeApi.login(req)
                    }
                }

                if (response.token.isNotBlank()) {
                    sessionManager.saveSession(
                        serverUrl = cleanUrl,
                        token = response.token,
                        username = response.username,
                        isAdmin = response.isAdmin
                    )
                    withContext(Dispatchers.Main) {
                        onLoginSuccess()
                    }
                } else {
                    errorMessage = "Сервер не вернул токен сессии"
                }
            } catch (e: Exception) {
                handleAuthException(e, cleanUrl, isQrAuth = false)
            } finally {
                isLoading = false
            }
        }
    }

    fun verifyAndSaveQrAuth(pending: PendingQrAuth) {
        errorMessage = null
        infoMessage = null
        focusManager.clearFocus()
        serverUrl = pending.cleanUrl

        if (pending.certPin.isNotBlank()) {
            sessionManager.trustCertPinForUrl(pending.cleanUrl, pending.certPin)
            NetworkClient.onCertPinUpdated()
        }

        isLoading = true
        coroutineScope.launch {
            try {
                val probeApi = NetworkClient.createProbeService(pending.cleanUrl, sessionManager)
                val profile = withContext(Dispatchers.IO) {
                    probeApi.getMeWithToken("Bearer ${pending.token}")
                }
                pendingQrAuth = null
                sessionManager.saveSession(
                    serverUrl = pending.cleanUrl,
                    token = pending.token,
                    username = profile.username.ifBlank { pending.username },
                    isAdmin = profile.isAdmin || pending.isAdmin
                )
                withContext(Dispatchers.Main) {
                    onLoginSuccess()
                }
            } catch (e: Exception) {
                handleAuthException(e, pending.cleanUrl, isQrAuth = true, pendingQr = pending)
            } finally {
                isLoading = false
            }
        }
    }

    fun handleQrPayload(payload: String) {
        errorMessage = null
        if (!sessionManager.isSecureStorageAvailable) {
            errorMessage = sessionManager.keystoreErrorMessage
                ?: "Защищённое хранилище Android Keystore недоступно"
            return
        }
        try {
            val trimmed = payload.trim()
            if (trimmed.startsWith("{") && trimmed.contains("token")) {
                val json = JSONObject(trimmed)
                val rawUrl = json.optString("url", "").ifEmpty { json.optString("server", "") }
                val token = json.optString("token", "").trim()
                val user = json.optString("username", "SentinelUser").ifBlank { "SentinelUser" }
                val isAdmin = json.optBoolean("is_admin", false)
                val certPin = json.optString("cert_sha256", "").ifBlank { json.optString("sha256", "") }

                if (rawUrl.isNotBlank() && token.isNotBlank()) {
                    serverUrl = rawUrl.trim().removeSuffix("/")
                    val cleanUrl = validateServerUrl(rawUrl) ?: return
                    verifyAndSaveQrAuth(
                        PendingQrAuth(
                            cleanUrl = cleanUrl,
                            token = token,
                            username = user,
                            isAdmin = isAdmin,
                            certPin = certPin
                        )
                    )
                    return
                }
            }
            errorMessage = "Неверный формат данных QR-кода: ожидается JSON с url и token"
        } catch (e: Exception) {
            errorMessage = "Ошибка парсинга QR-кода: ${e.localizedMessage}"
        }
    }

    val c = SentinelTheme.colors

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AuthHeader()

            Spacer(Modifier.height(28.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = c.bgCard,
                border = BorderStroke(1.dp, c.borderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    AuthModeToggle(
                        isRegisterMode = isRegisterMode,
                        onModeChange = {
                            isRegisterMode = it
                            errorMessage = null
                            infoMessage = null
                        }
                    )

                    Spacer(Modifier.height(20.dp))

                    ManualLoginForm(
                        serverUrl = serverUrl,
                        onServerUrlChange = { serverUrl = it },
                        username = username,
                        onUsernameChange = { username = it },
                        password = password,
                        onPasswordChange = { password = it },
                        isRegisterMode = isRegisterMode,
                        isLoading = isLoading,
                        errorMessage = errorMessage,
                        infoMessage = infoMessage,
                        onSubmit = { performAuth() },
                        onOpenQrDialog = { showCameraScanner = true }
                    )
                }
            }
        }
    }

    if (showCameraScanner) {
        QrCameraScannerDialog(
            onDismiss = { showCameraScanner = false },
            onQrScanned = { payload ->
                showCameraScanner = false
                handleQrPayload(payload)
            },
            onManualInputClick = {
                showCameraScanner = false
                showManualQrDialog = true
            }
        )
    }

    if (showManualQrDialog) {
        QrTokenDialog(
            onDismiss = { showManualQrDialog = false },
            onApplyPayload = { payload ->
                showManualQrDialog = false
                handleQrPayload(payload)
            }
        )
    }

    val certToConfirm = pendingTofuCert
    if (certToConfirm != null) {
        com.sentinel.music.presentation.components.security.TofuCertificateDialog(
            certInfo = certToConfirm,
            confirmText = "Доверять и войти",
            onConfirm = {
                val cleanTarget = serverUrl.trim().removeSuffix("/")
                if (cleanTarget.isNotBlank()) {
                    sessionManager.trustCertPinForUrl(cleanTarget, certToConfirm.sha256Hex)
                }
                sessionManager.trustCertPin(certToConfirm.host, certToConfirm.port, certToConfirm.sha256Hex)
                com.sentinel.music.data.api.NetworkClient.onCertPinUpdated(certToConfirm.host)
                pendingTofuCert = null
                val qrToResume = pendingQrAuth
                if (qrToResume != null) {
                    verifyAndSaveQrAuth(qrToResume)
                } else {
                    performAuth()
                }
            },
            onDismiss = {
                pendingTofuCert = null
                pendingQrAuth = null
            }
        )
    }
}
