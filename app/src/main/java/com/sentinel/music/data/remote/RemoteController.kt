package com.sentinel.music.data.remote

import android.os.Build
import android.util.Log
import com.google.gson.JsonObject
import com.sentinel.music.data.api.MusicApiService
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.model.PartyInfoDto
import com.sentinel.music.data.model.RemoteCommandRequest
import com.sentinel.music.data.model.RemoteDeviceDto
import com.sentinel.music.data.model.RemoteEqualizerDto
import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.model.getNonNull
import com.sentinel.music.data.model.safeJsonArray
import com.sentinel.music.data.model.safeString
import com.sentinel.music.data.session.SessionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class RemoteController(
    private val sessionManager: SessionManager,
    private val api: MusicApiService,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val tag = "SentinelRemote"
    private val gson = SentinelGson.gson

    companion object {
        const val SELECTION_GRACE_WINDOW_MS = 2500L

        @Volatile
        var activeInstance: RemoteController? = null
            private set
    }
    private val scope = CoroutineScope(ioDispatcher + SupervisorJob())

    private val okHttpClient = com.sentinel.music.data.api.NetworkClient.sharedOkHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // 0 для непрерывного WebSocket стрима
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null

    private val _devices = MutableStateFlow<List<RemoteDeviceDto>>(emptyList())
    val devices: StateFlow<List<RemoteDeviceDto>> = _devices.asStateFlow()

    private val _selectedDevice = MutableStateFlow<RemoteDeviceDto?>(null)
    val selectedDevice: StateFlow<RemoteDeviceDto?> = _selectedDevice.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _remoteStatus = MutableStateFlow<com.sentinel.music.data.model.RemoteStatusResponse?>(null)
    val remoteStatus: StateFlow<com.sentinel.music.data.model.RemoteStatusResponse?> = _remoteStatus.asStateFlow()

    private val _partyInfo = MutableStateFlow<PartyInfoDto?>(null)
    val partyInfo: StateFlow<PartyInfoDto?> = _partyInfo.asStateFlow()

    private val _unexpectedDisconnect = MutableSharedFlow<RemoteDeviceDto>(extraBufferCapacity = 4)
    val unexpectedDisconnect: SharedFlow<RemoteDeviceDto> = _unexpectedDisconnect.asSharedFlow()

    private val deviceLock = Any()
    private var selectionEpoch: Long = 0L
    private var lastSelectionChangeMs: Long = 0L
    private var wsDevicesVersion: Long = 0L
    internal var timeProvider: () -> Long = { System.currentTimeMillis() }

    var onCommandReceived: ((command: String, payload: JsonObject?) -> Unit)? = null

    fun start() {
        activeInstance = this
        if (!_isConnected.value && webSocket == null) {
            connectWebSocket()
        }
        refreshDevicesHttp()
    }

    fun reconnectNow() {
        reconnectJob?.cancel()
        reconnectJob = null
        val curWs = webSocket
        webSocket = null
        runCatching { curWs?.close(1000, "Reconnect") }
        _isConnected.value = false
        connectWebSocket()
        refreshDevicesHttp()
    }

    suspend fun checkRemoteStatus(): com.sentinel.music.data.model.RemoteStatusResponse? {
        return try {
            if (sessionManager.isLoggedIn) {
                val myId = sessionManager.deviceId
                val (reqEpoch, reqWsVer) = synchronized(deviceLock) { selectionEpoch to wsDevicesVersion }
                val status = api.getRemoteStatus(myId)
                _remoteStatus.value = status
                val filtered = status.safeOnlineDevices.filter { it.id != myId }
                applyDeviceListLocked(
                    newList = filtered,
                    fromWebSocket = false,
                    requestEpoch = reqEpoch,
                    requestWsVersion = reqWsVer
                )
                status
            } else null
        } catch (e: Exception) {
            Log.w(tag, "Ошибка проверки статуса Sentinel Connect: ${e.message}")
            null
        }
    }

    fun updatePartyInfo(party: PartyInfoDto?) {
        _partyInfo.value = party
    }

    @Synchronized
    fun stop() {
        if (activeInstance === this) {
            activeInstance = null
        }
        reconnectJob?.cancel()
        reconnectJob = null
        val curWs = webSocket
        webSocket = null
        try {
            curWs?.close(1000, "App closed")
        } catch (_: Exception) {}
        _isConnected.value = false
        synchronized(deviceLock) {
            selectionEpoch++
            _devices.value = emptyList()
            _selectedDevice.value = null
        }
        _partyInfo.value = null
        _remoteStatus.value = null
        scope.cancel()
    }

    fun selectDevice(device: RemoteDeviceDto?) {
        synchronized(deviceLock) {
            selectionEpoch++
            lastSelectionChangeMs = timeProvider()
            _selectedDevice.value = device
        }
        Log.i(tag, "Выбрано устройство воспроизведения: ${device?.name ?: "Этот телефон (Локально)"}")
    }

    private fun applyDeviceListLocked(
        newList: List<RemoteDeviceDto>,
        fromWebSocket: Boolean,
        requestEpoch: Long = selectionEpoch,
        requestWsVersion: Long = wsDevicesVersion
    ) {
        var disconnectedDevice: RemoteDeviceDto? = null
        synchronized(deviceLock) {
            if (!fromWebSocket && wsDevicesVersion != requestWsVersion) {
                return
            }
            if (fromWebSocket) {
                wsDevicesVersion++
            }
            _devices.value = newList

            val curSelected = _selectedDevice.value ?: return@synchronized
            val fresh = newList.find { it.id == curSelected.id }
            val inGraceWindow = (timeProvider() - lastSelectionChangeMs) < SELECTION_GRACE_WINDOW_MS ||
                requestEpoch != selectionEpoch

            if (fresh != null) {
                val merged = if (inGraceWindow && fresh.currentTrack == null && curSelected.currentTrack != null) {
                    fresh.copy(
                        currentTrack = curSelected.currentTrack,
                        isPlaying = curSelected.isPlaying,
                        positionMs = curSelected.positionMs,
                        durationMs = curSelected.durationMs,
                        queue = curSelected.queue
                    )
                } else {
                    fresh
                }
                _selectedDevice.value = merged
            } else if (!inGraceWindow) {
                _selectedDevice.value = null
                disconnectedDevice = curSelected
            }
        }
        if (disconnectedDevice != null) {
            _unexpectedDisconnect.tryEmit(disconnectedDevice)
        }
    }

    fun refreshDevicesHttp() {
        scope.launch {
            try {
                if (sessionManager.isLoggedIn) {
                    val myId = sessionManager.deviceId
                    val (reqEpoch, reqWsVer) = synchronized(deviceLock) { selectionEpoch to wsDevicesVersion }
                    val resp = api.getRemoteDevices()
                    val filtered = resp.safeDevices.filter { it.id != myId }
                    applyDeviceListLocked(
                        newList = filtered,
                        fromWebSocket = false,
                        requestEpoch = reqEpoch,
                        requestWsVersion = reqWsVer
                    )
                }
            } catch (e: Exception) {
                Log.w(tag, "Ошибка запроса устройств через HTTP: ${e.message}")
            }
        }
    }

    @Synchronized
    private fun connectWebSocket() {
        if (!sessionManager.isLoggedIn) return
        if (_isConnected.value && webSocket != null) return

        val serverUrl = sessionManager.serverUrl
        val token = sessionManager.token ?: return
        if (serverUrl.isBlank()) return

        reconnectJob?.cancel()
        reconnectJob = null

        val oldWs = webSocket
        webSocket = null
        try {
            oldWs?.close(1000, "Reconnecting")
        } catch (_: Exception) {}

        val myId = sessionManager.deviceId
        val modelName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        val deviceName = "Смартфон ($modelName)"

        val baseUri = try {
            java.net.URI.create(serverUrl.trimEnd('/'))
        } catch (e: Exception) {
            Log.e(tag, "Некорректный serverUrl для WebSocket: ${e.message}")
            return
        }
        val scheme = if (baseUri.scheme?.equals("https", ignoreCase = true) == true) "wss" else "ws"
        val authority = baseUri.rawAuthority ?: baseUri.host ?: return
        val basePath = baseUri.rawPath?.trimEnd('/') ?: ""
        val wsUrl = "$scheme://$authority$basePath/api/remote/ws?" +
                "device_id=" + URLEncoder.encode(myId, "UTF-8") +
                "&device_name=" + URLEncoder.encode(deviceName, "UTF-8") +
                "&device_type=hybrid"

        val request = Request.Builder()
            .url(wsUrl)
            .addHeader("Authorization", "Bearer $token")
            .build()

        val newWs = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (this@RemoteController.webSocket !== webSocket) {
                    try { webSocket.close(1000, "Stale") } catch (_: Exception) {}
                    return
                }
                Log.i(tag, "Sentinel Connect WebSocket успешно подключен!")
                _isConnected.value = true
                reconnectJob?.cancel()
                reconnectJob = null
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (this@RemoteController.webSocket !== webSocket) return
                handleIncomingMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (this@RemoteController.webSocket !== webSocket) return
                _isConnected.value = false
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (this@RemoteController.webSocket !== webSocket) return
                _isConnected.value = false
                this@RemoteController.webSocket = null
                if (code == 1008) {
                    Log.w(tag, "WebSocket отклонен из-за недействительного токена (1008)")
                    NetworkClient.notifyUnauthorized()
                    return
                }
                // Не переподключаемся при нормальном закрытии (код 1000) или отмене скоупа
                if (code != 1000 && scope.isActive) {
                    scheduleReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (this@RemoteController.webSocket !== webSocket) return
                Log.w(tag, "Сбой WebSocket соединения: ${t.message} (HTTP ${response?.code})")
                _isConnected.value = false
                this@RemoteController.webSocket = null
                if (response?.code == 401 || response?.code == 403) {
                    NetworkClient.notifyUnauthorized()
                    return
                }
                if (scope.isActive) {
                    scheduleReconnect()
                }
            }
        })

        webSocket = newWs
    }

    private fun scheduleReconnect() {
        if (_isConnected.value) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(5000)
            if (isActive && sessionManager.isLoggedIn && !_isConnected.value) {
                Log.d(tag, "Попытка переподключения WebSocket...")
                connectWebSocket()
            }
        }
    }

    internal fun handleIncomingMessage(text: String) {
        try {
            val json = gson.fromJson(text, JsonObject::class.java) ?: return
            val type = json.safeString("type") ?: return
            val myId = sessionManager.deviceId

            when (type) {
                "pong" -> {
                    // Сердечный ритм от сервера
                }
                "command" -> {
                    val cmd = json.safeString("command") ?: return
                    val payload = json.getNonNull("payload")?.takeIf { it.isJsonObject }?.asJsonObject
                    Log.i(tag, "Получена входящая команда управления: $cmd")
                    scope.launch(Dispatchers.Main) {
                        try {
                            onCommandReceived?.invoke(cmd, payload)
                        } catch (e: Exception) {
                            Log.e(tag, "Ошибка обработки входящей команды $cmd: ${e.message}", e)
                        }
                    }
                }
                "welcome", "devices_update" -> {
                    val devicesArray = json.safeJsonArray("devices")
                    if (devicesArray != null) {
                        val list = mutableListOf<RemoteDeviceDto>()
                        for (el in devicesArray) {
                            try {
                                val dev = gson.fromJson(el, RemoteDeviceDto::class.java)
                                if (dev != null && dev.id.isNotBlank() && dev.id != myId) {
                                    list.add(dev)
                                }
                            } catch (e: Exception) {
                                Log.w(tag, "Ошибка десериализации устройства: ${e.message}")
                            }
                        }
                        applyDeviceListLocked(newList = list, fromWebSocket = true)
                    }
                }

                "device_state" -> {
                    val devId = json.safeString("device_id") ?: return
                    val devObj = json.getNonNull("device")?.takeIf { it.isJsonObject }?.asJsonObject ?: return
                    val updatedDev = gson.fromJson(devObj, RemoteDeviceDto::class.java) ?: return

                    synchronized(deviceLock) {
                        wsDevicesVersion++
                        _devices.update { current ->
                            if (current.any { it.id == devId }) {
                                current.map { if (it.id == devId) updatedDev else it }
                            } else if (devId != myId) {
                                current + updatedDev
                            } else {
                                current
                            }
                        }
                        val curSelected = _selectedDevice.value
                        if (curSelected?.id == devId) {
                            val inGraceWindow = (timeProvider() - lastSelectionChangeMs) < SELECTION_GRACE_WINDOW_MS
                            val merged = if (inGraceWindow && updatedDev.currentTrack == null && curSelected.currentTrack != null) {
                                updatedDev.copy(
                                    currentTrack = curSelected.currentTrack,
                                    isPlaying = curSelected.isPlaying,
                                    positionMs = curSelected.positionMs,
                                    durationMs = curSelected.durationMs,
                                    queue = curSelected.queue
                                )
                            } else {
                                updatedDev
                            }
                            _selectedDevice.value = merged
                        }
                    }
                }
                "party_sync", "party_update", "party" -> {
                    val partyEl = json.getNonNull("party")
                    if (partyEl != null && partyEl.isJsonObject) {
                        val parsed = gson.fromJson(partyEl, PartyInfoDto::class.java)
                        _partyInfo.value = parsed
                    } else {
                        _partyInfo.value = null
                    }
                }
                "party_closed" -> {
                    _partyInfo.value = null
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "Ошибка разбора входящего сообщения: ${e.message}")
        }
    }

    fun sendCommand(command: String, payload: Map<String, Any?>? = null) {
        val target = _selectedDevice.value ?: return
        sendCommandTo(target.id, command, payload)
    }

    fun sendCommandTo(targetDeviceId: String, command: String, payload: Map<String, Any?>? = null) {
        val msg = JsonObject().apply {
            addProperty("action", "command")
            addProperty("target_device_id", targetDeviceId)
            addProperty("command", command.uppercase())
            if (payload != null) {
                add("payload", gson.toJsonTree(payload))
            }
        }

        val jsonStr = gson.toJson(msg)
        val sentViaWs = webSocket?.send(jsonStr) ?: false

        if (!sentViaWs) {
            // Фолбэк через REST API если сокет временно недоступен
            scope.launch {
                try {
                    api.sendRemoteCommand(
                        RemoteCommandRequest(
                            targetDeviceId = targetDeviceId,
                            command = command.uppercase(),
                            payload = payload
                        )
                    )
                } catch (e: Exception) {
                    Log.e(tag, "Ошибка отправки команды через HTTP: ${e.message}")
                }
            }
        }
    }

    fun togglePlay() = sendCommand("TOGGLE_PLAY")
    fun play() = sendCommand("PLAY")
    fun pause() = sendCommand("PAUSE")
    fun next() = sendCommand("NEXT")
    fun prev() = sendCommand("PREV")
    fun seekTo(positionMs: Long) = sendCommand("SEEK", mapOf(
        "position_seconds" to positionMs / 1000.0,
        "position_ms" to positionMs
    ))
    fun setVolume(volume: Float) = sendCommand("SET_VOLUME", mapOf("volume" to volume.coerceIn(0f, 1f)))
    fun setReaction(trackId: Int, isLiked: Boolean, isDisliked: Boolean) = sendCommand("SET_REACTION", mapOf(
        "track_id" to trackId,
        "is_liked" to isLiked,
        "is_disliked" to isDisliked
    ))
    fun playTrack(track: TrackDto, positionSeconds: Double? = null, queue: List<TrackDto>? = null, autoPlay: Boolean = true) = sendCommand(
        "PLAY_TRACK",
        mutableMapOf<String, Any?>(
            "track" to track,
            "auto_play" to autoPlay,
            "is_preview" to track.isPreview,
            "candidate_id" to track.candidateId,
            "cover_url" to track.coverUrl
        ).apply {
            if (positionSeconds != null) put("position_seconds", positionSeconds)
            if (queue != null) put("queue", queue)
        }
    )

    fun transferPlaybackToDevice(
        targetDeviceId: String,
        track: TrackDto,
        queue: List<TrackDto>,
        positionMs: Long,
        autoPlay: Boolean
    ) {
        val payload = mapOf(
            "track" to track,
            "queue" to queue,
            "position_ms" to positionMs,
            "position_seconds" to (positionMs / 1000.0),
            "auto_play" to autoPlay,
            "is_preview" to track.isPreview,
            "candidate_id" to track.candidateId,
            "cover_url" to track.coverUrl
        )
        val msg = JsonObject().apply {
            addProperty("action", "command")
            addProperty("target_device_id", targetDeviceId)
            addProperty("command", "PREPARE_TRACK")
            add("payload", gson.toJsonTree(payload))
        }

        val jsonStr = gson.toJson(msg)
        val sentViaWs = webSocket?.send(jsonStr) ?: false

        if (!sentViaWs) {
            scope.launch {
                try {
                    api.sendRemoteCommand(
                        RemoteCommandRequest(
                            targetDeviceId = targetDeviceId,
                            command = "PREPARE_TRACK",
                            payload = payload
                        )
                    )
                } catch (e: Exception) {
                    Log.e(tag, "Ошибка передачи сессии на ПК: ${e.message}")
                }
            }
        }
    }
    fun setQueue(queue: List<TrackDto>, trackId: Int = 0) = sendCommand("SET_QUEUE", mapOf(
        "queue" to queue,
        "track_id" to trackId
    ))
    fun toggleShuffle(isShuffle: Boolean? = null) {
        val payload = if (isShuffle != null) mapOf("is_shuffle" to isShuffle) else null
        sendCommand("SHUFFLE", payload)
    }
    fun toggleRepeat(repeatMode: String? = null) {
        val payload = if (repeatMode != null) mapOf("repeat_mode" to repeatMode.lowercase()) else null
        sendCommand("REPEAT", payload)
    }
    fun setMute(isMuted: Boolean) = sendCommand("MUTE", mapOf("is_muted" to isMuted, "muted" to isMuted))
    fun startFlow(mood: String = "default", discoveryRatio: Float = 0.2f) = sendCommand(
        "START_FLOW",
        mapOf("mood" to mood, "discovery_ratio" to discoveryRatio)
    )

    fun setEqualizer(
        enabled: Boolean? = null,
        preset: String? = null,
        bandIndex: Int? = null,
        levelDb: Float? = null,
        bands: List<Float>? = null,
        bassBoost: Int? = null,
        reset: Boolean? = null
    ) {
        val payload = mutableMapOf<String, Any?>()
        if (enabled != null) payload["enabled"] = enabled
        if (preset != null) payload["preset"] = preset
        if (bandIndex != null && levelDb != null) {
            payload["band_index"] = bandIndex
            payload["level_db"] = levelDb
        }
        if (bands != null) payload["bands"] = bands
        if (bassBoost != null) payload["bass_boost"] = bassBoost
        if (reset != null) payload["reset"] = reset
        sendCommand("SET_EQUALIZER", payload)
    }

    fun setLimiter(
        mode: String? = null,
        loudnessEnabled: Boolean? = null,
        targetLufs: Float? = null
    ) {
        val payload = mutableMapOf<String, Any?>()
        if (mode != null) payload["mode"] = mode
        if (loudnessEnabled != null) payload["loudness_enabled"] = loudnessEnabled
        if (targetLufs != null) payload["target_lufs"] = targetLufs
        sendCommand("SET_LIMITER", payload)
    }

    private val broadcastLock = Any()
    @Volatile
    private var lastBroadcastTime = 0L

    fun broadcastLocalState(
        isPlaying: Boolean,
        currentTrack: TrackDto?,
        positionMs: Long,
        durationMs: Long,
        queue: List<TrackDto>,
        isShuffle: Boolean = false,
        repeatMode: String = "off",
        volume: Float = 1.0f,
        isMuted: Boolean = false,
        equalizer: RemoteEqualizerDto? = null,
        limiter: Map<String, Any?>? = null,
        force: Boolean = false
    ) {
        synchronized(broadcastLock) {
            val now = System.currentTimeMillis()
            if (!force && now - lastBroadcastTime < 1000L) {
                return
            }
            lastBroadcastTime = now
        }

        if (currentTrack == null) return

        val stateMap = mutableMapOf<String, Any?>(
            "is_playing" to isPlaying,
            "current_track" to currentTrack,
            "position_ms" to positionMs,
            "duration_ms" to durationMs,
            "queue" to queue.take(50),
            "volume" to volume.coerceIn(0f, 1f),
            "is_muted" to isMuted,
            "repeat_mode" to repeatMode,
            "is_shuffle" to isShuffle
        )
        if (equalizer != null) stateMap["equalizer"] = equalizer
        if (limiter != null) stateMap["limiter"] = limiter

        val msg = JsonObject().apply {
            addProperty("action", "state_update")
            add("state", gson.toJsonTree(stateMap))
        }

        val jsonStr = gson.toJson(msg)
        webSocket?.send(jsonStr)
    }
}
