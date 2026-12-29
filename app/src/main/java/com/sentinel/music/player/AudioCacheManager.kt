package com.sentinel.music.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.session.SessionManager
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.min

@OptIn(UnstableApi::class)
private class DynamicSizeCacheEvictor(initialMaxBytes: Long) : CacheEvictor {
    private val leastRecentlyUsed = java.util.TreeSet<CacheSpan> { lhs, rhs ->
        val d = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
        if (d == 0L) lhs.compareTo(rhs) else if (d < 0L) -1 else 1
    }
    private var currentSize: Long = 0L
    @Volatile
    private var maxBytes: Long = initialMaxBytes.coerceAtLeast(0L)

    @Synchronized
    fun updateMaxBytes(newMaxBytes: Long) {
        maxBytes = newMaxBytes.coerceAtLeast(0L)
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    @Synchronized
    override fun onCacheInitialized() {
        // Нет дополнительной инициализации
    }

    @Synchronized
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) {
            evictCache(cache, length)
        }
    }

    @Synchronized
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (leastRecentlyUsed.add(span)) {
            currentSize += span.length
        }
        evictCache(cache, 0L)
    }

    @Synchronized
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (leastRecentlyUsed.remove(span)) {
            currentSize = (currentSize - span.length).coerceAtLeast(0L)
        }
    }

    @Synchronized
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evictCache(cache: Cache, requiredSpace: Long) {
        val limit = maxBytes
        while ((currentSize + requiredSpace > limit || (limit <= 0L && currentSize > 0L)) &&
            leastRecentlyUsed.isNotEmpty()
        ) {
            val oldest = leastRecentlyUsed.first()
            cache.removeSpan(oldest)
        }
    }
}

/**
 * DataSource на базе OkHttpClient (sharedOkHttpClient с TOFU TLS и единым ConnectionPool),
 * исключающий необходимость глобального переопределения HttpsURLConnection.
 */
@OptIn(UnstableApi::class)
private class OkHttpMediaDataSource(
    private val okHttpClient: OkHttpClient
) : BaseDataSource(/* isNetwork = */ true) {

    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseStream: InputStream? = null
    private var bytesToRead: Long = C.LENGTH_UNSET.toLong()
    private var bytesRead: Long = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        this.bytesRead = 0L
        transferInitializing(dataSpec)

        val requestBuilder = Request.Builder().url(dataSpec.uri.toString())
        dataSpec.httpRequestHeaders.forEach { (k, v) ->
            requestBuilder.header(k, v)
        }
        if (dataSpec.position > 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            val start = dataSpec.position
            val rangeValue = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                "bytes=$start-${start + dataSpec.length - 1}"
            } else {
                "bytes=$start-"
            }
            requestBuilder.header("Range", rangeValue)
        }

        val callResponse = try {
            okHttpClient.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }

        this.response = callResponse
        val code = callResponse.code
        val requiresPartialRange = dataSpec.position > 0L
        if (!callResponse.isSuccessful || (requiresPartialRange && code != 206)) {
            val headers = callResponse.headers.toMultimap()
            closeConnectionQuietly()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                callResponse.message,
                null,
                headers,
                dataSpec,
                ByteArray(0)
            )
        }

        if (requiresPartialRange) {
            val contentRange = callResponse.header("Content-Range")
            val rangeStart = contentRange
                ?.removePrefix("bytes")
                ?.trim()
                ?.substringBefore('-')
                ?.toLongOrNull()
            if (rangeStart != dataSpec.position) {
                closeConnectionQuietly()
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    IOException("Invalid Content-Range header: $contentRange for position ${dataSpec.position}"),
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
        }

        val body = callResponse.body
        if (body == null) {
            closeConnectionQuietly()
            throw IOException("Empty HTTP response body")
        }

        this.responseStream = body.byteStream()
        val contentLength = body.contentLength()
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            contentLength
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = bytesToRead - bytesRead
            if (remaining <= 0L) return C.RESULT_END_OF_INPUT
            val boundedLen = min(length.toLong(), remaining).toInt()
            val read = responseStream?.read(buffer, offset, boundedLen) ?: C.RESULT_END_OF_INPUT
            if (read == -1) return C.RESULT_END_OF_INPUT
            bytesRead += read
            bytesTransferred(read)
            return read
        }

        val read = responseStream?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        if (read == -1) return C.RESULT_END_OF_INPUT
        bytesRead += read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun close() {
        dataSpec = null
        closeConnectionQuietly()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeConnectionQuietly() {
        runCatching { responseStream?.close() }
        responseStream = null
        runCatching { response?.close() }
        response = null
    }
}

@OptIn(UnstableApi::class)
object AudioCacheManager {
    private const val TAG = "AudioCacheManager"
    private const val DEFAULT_CACHE_SIZE_MB = 500
    private const val PREFS_KEY_CACHE_SIZE_MB = "stream_cache_size_mb"

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var dynamicEvictor: DynamicSizeCacheEvictor? = null

    @Volatile
    private var cachedSessionManager: SessionManager? = null

    private fun getSessionManager(context: Context): SessionManager {
        return cachedSessionManager ?: synchronized(this) {
            cachedSessionManager ?: SessionManager(context.applicationContext).also {
                cachedSessionManager = it
            }
        }
    }

    /**
     * Формирует детерминированный ключ кеша без query-параметра token,
     * чтобы смена JWT-токена не ломала уже закешированные потоки.
     */
    internal fun buildCacheKey(uri: Uri): String {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file") return uri.toString()

        val encodedPath = uri.encodedPath.orEmpty()
        val streamMarker = "/api/stream/"
        val streamIdx = encodedPath.indexOf(streamMarker)
        if (streamIdx >= 0) {
            val idPart = encodedPath.substring(streamIdx + streamMarker.length).substringBefore('/')
            if (idPart.isNotBlank()) {
                return "sentinel_stream_$idPart"
            }
        }

        val queryNames = runCatching { uri.queryParameterNames }.getOrNull().orEmpty()
        if (!queryNames.contains("token")) {
            return uri.toString()
        }
        val cleanBuilder = uri.buildUpon().clearQuery()
        for (name in queryNames) {
            if (!name.equals("token", ignoreCase = true)) {
                uri.getQueryParameters(name).forEach { value ->
                    cleanBuilder.appendQueryParameter(name, value)
                }
            }
        }
        return cleanBuilder.build().toString()
    }

    internal fun buildCacheKeyString(rawUri: String): String {
        val noToken = rawUri
            .replace(Regex("([?&])token=[^&]*&?"), "$1")
            .trimEnd('&', '?')
        val idx = noToken.indexOf("/api/stream/")
        if (idx >= 0) {
            val idPart = noToken.substring(idx + "/api/stream/".length).substringBefore('?').substringBefore('/')
            if (idPart.isNotBlank()) {
                return "sentinel_stream_$idPart"
            }
        }
        return noToken
    }

    fun getMaxCacheSizeMb(context: Context): Int {
        val prefs = context.getSharedPreferences("music_service_prefs", Context.MODE_PRIVATE)
        return prefs.getInt(PREFS_KEY_CACHE_SIZE_MB, DEFAULT_CACHE_SIZE_MB)
    }

    /**
     * Обновляет лимит кеша без освобождения активного SimpleCache, пока работает ExoPlayer.
     */
    fun setMaxCacheSizeMb(context: Context, sizeMb: Int) {
        val prefs = context.getSharedPreferences("music_service_prefs", Context.MODE_PRIVATE)
        prefs.edit().putInt(PREFS_KEY_CACHE_SIZE_MB, sizeMb).apply()
        synchronized(this) {
            dynamicEvictor?.updateMaxBytes(sizeMb.toLong() * 1024L * 1024L)
        }
    }

    fun getMaxCacheSizeBytes(context: Context): Long {
        val mb = getMaxCacheSizeMb(context)
        return mb.toLong() * 1024L * 1024L
    }

    @Synchronized
    fun getCache(context: Context): SimpleCache {
        return simpleCache ?: run {
            val appCtx = context.applicationContext
            val cacheDir = File(appCtx.cacheDir, "sentinel_audio_cache")
            val evictor = DynamicSizeCacheEvictor(getMaxCacheSizeBytes(appCtx)).also {
                dynamicEvictor = it
            }
            val databaseProvider = StandaloneDatabaseProvider(appCtx)
            SimpleCache(cacheDir, evictor, databaseProvider).also {
                simpleCache = it
            }
        }
    }

    private fun createCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        val httpFactory = DataSource.Factory { OkHttpMediaDataSource(NetworkClient.sharedOkHttpClient) }
        val defaultDataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)

        val resolvingFactory = ResolvingDataSource.Factory(defaultDataSourceFactory) { dataSpec ->
            val sm = getSessionManager(context)
            val token = sm.token
            val serverUri = runCatching { Uri.parse(sm.serverUrl) }.getOrNull()
            val scheme = dataSpec.uri.scheme?.lowercase()
            if (!token.isNullOrBlank() && (scheme == "http" || scheme == "https") && serverUri != null) {
                val sameHost = dataSpec.uri.host?.equals(serverUri.host, ignoreCase = true) == true
                val reqPort = if (dataSpec.uri.port != -1) dataSpec.uri.port else if (scheme == "https") 443 else 80
                val srvPort = if (serverUri.port != -1) serverUri.port else if (serverUri.scheme.equals("https", ignoreCase = true)) 443 else 80
                if (sameHost && reqPort == srvPort) {
                    return@Factory dataSpec.withAdditionalHeaders(mapOf("Authorization" to "Bearer $token"))
                }
            }
            dataSpec
        }

        return CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(resolvingFactory)
            .setCacheKeyFactory { dataSpec -> buildCacheKey(dataSpec.uri) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @Volatile
    private var cachedDataSourceFactory: CacheDataSource.Factory? = null

    private fun getOrCreateCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        return cachedDataSourceFactory ?: synchronized(this) {
            cachedDataSourceFactory ?: createCacheDataSourceFactory(context.applicationContext).also {
                cachedDataSourceFactory = it
            }
        }
    }

    fun warmCache(context: Context) {
        getCache(context.applicationContext)
    }

    fun createMediaSourceFactory(context: Context): MediaSource.Factory {
        val appCtx = context.applicationContext
        val lazyDataSourceFactory = DataSource.Factory {
            getOrCreateCacheDataSourceFactory(appCtx).createDataSource()
        }
        return DefaultMediaSourceFactory(appCtx)
            .setDataSourceFactory(lazyDataSourceFactory)
    }

    /**
     * Предзагружает начало следующего трека в SimpleCache для мгновенного старта даже в стриминг-режиме.
     */
    suspend fun preloadTrackStream(
        context: Context,
        track: TrackDto,
        serverUrl: String,
        token: String,
        maxBytes: Long = 1024L * 1024L
    ) {
        if (track.id <= 0 || track.isPreview || serverUrl.isBlank()) return
        val url = com.sentinel.music.data.model.PlaybackUrlResolver.resolvePlaybackUrl(track, serverUrl, token)
        val uri = Uri.parse(url)
        val key = buildCacheKey(uri)

        val cache = getCache(context)
        if (cache.getCachedBytes(key, 0L, maxBytes) >= maxBytes) return

        val dataSource = getOrCreateCacheDataSourceFactory(context.applicationContext).createDataSource()
        try {
            val dataSpec = DataSpec.Builder()
                .setUri(uri)
                .setPosition(0L)
                .setLength(maxBytes)
                .setKey(key)
                .build()
            dataSource.open(dataSpec)
            val buffer = ByteArray(16 * 1024)
            var totalRead = 0L
            while (totalRead < maxBytes && currentCoroutineContext().isActive) {
                val read = dataSource.read(buffer, 0, buffer.size)
                if (read <= 0) break
                totalRead += read
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Stream preload skipped for track ${track.id}: ${e.message}")
        } finally {
            runCatching { dataSource.close() }
        }
    }

    /**
     * Инвалидирует закешированные фрагменты конкретного трека (например, после замены файла на сервере).
     */
    fun invalidateTrack(context: Context, trackId: Int) {
        if (trackId <= 0) return
        synchronized(this) {
            runCatching {
                val cache = getCache(context)
                val targetKeys = cache.keys.filter { key ->
                    key == "sentinel_stream_$trackId" || key.contains("/api/stream/$trackId")
                }
                for (key in targetKeys) {
                    cache.removeResource(key)
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to invalidate track $trackId in cache: ${e.message}")
            }
        }
    }

    fun getStreamCacheSizeBytes(context: Context): Long {
        val cacheDir = File(context.cacheDir, "sentinel_audio_cache")
        return getFolderSize(cacheDir)
    }

    private fun getFolderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { file ->
            total += if (file.isDirectory) getFolderSize(file) else file.length()
        }
        return total
    }

    /**
     * Безопасно очищает кеш через SimpleCache.removeResource, не освобождая живой объект под ExoPlayer.
     */
    fun clearCache(context: Context) {
        synchronized(this) {
            runCatching {
                val activeCache = simpleCache
                if (activeCache != null) {
                    for (key in activeCache.keys.toList()) {
                        activeCache.removeResource(key)
                    }
                } else {
                    val cacheDir = File(context.applicationContext.cacheDir, "sentinel_audio_cache")
                    cacheDir.deleteRecursively()
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed clearing audio cache: ${e.message}")
            }
        }
    }
}
