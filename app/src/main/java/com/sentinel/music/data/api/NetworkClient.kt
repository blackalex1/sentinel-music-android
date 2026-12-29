package com.sentinel.music.data.api

import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.session.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

data class CertPinInfo(
    val host: String,
    val port: Int,
    val sha256Hex: String,
    val formattedFingerprint: String,
    val subject: String,
    val issuer: String
)

class UntrustedServerCertificateException(
    val certInfo: CertPinInfo,
    cause: Throwable? = null
) : CertificateException(
    "Сертификат сервера ${certInfo.host}:${certInfo.port} не доверен (SHA-256: ${certInfo.formattedFingerprint})",
    cause
)

class AuthInterceptor(private val sessionManager: SessionManager) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()

        val token = sessionManager.token
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }

        val response = chain.proceed(builder.build())
        val path = original.url.encodedPath
        val isAuthEndpoint = isAuthPath(path)
        if (response.code == 401 && !isAuthEndpoint && sessionManager.isLoggedIn) {
            NetworkClient.notifyUnauthorized()
        }
        return response
    }
}

private fun isAuthPath(encodedPath: String): Boolean {
    val clean = encodedPath.trimEnd('/')
    return clean == "/api/auth/login" ||
        clean == "/api/auth/register" ||
        clean.endsWith("/api/auth/login") ||
        clean.endsWith("/api/auth/register")
}

object NetworkClient {
    val sharedConnectionPool = okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES)

    private val _unauthorizedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val unauthorizedEvents: SharedFlow<Unit> = _unauthorizedEvents.asSharedFlow()

    private val _untrustedCertEvents = MutableSharedFlow<CertPinInfo>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val untrustedCertEvents: SharedFlow<CertPinInfo> = _untrustedCertEvents.asSharedFlow()

    fun notifyUnauthorized() {
        _unauthorizedEvents.tryEmit(Unit)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun onCertPinUpdated(host: String? = null) {
        if (!host.isNullOrBlank()) {
            recentRejectedCerts.remove(normalizeHost(host))
        } else {
            recentRejectedCerts.clear()
        }
        _untrustedCertEvents.resetReplayCache()
        sharedConnectionPool.evictAll()
    }

    private class SessionBridge(
        val serverUrlProvider: () -> String,
        val tokenProvider: () -> String?,
        val isLoggedInProvider: () -> Boolean,
        val certPinLookup: (host: String, port: Int) -> String?
    )

    @Volatile
    private var boundSession: SessionBridge? = null

    private val recentRejectedCerts = ConcurrentHashMap<String, CertPinInfo>()

    fun init(sessionManager: SessionManager) {
        boundSession = SessionBridge(
            serverUrlProvider = { sessionManager.serverUrl },
            tokenProvider = { sessionManager.token },
            isLoggedInProvider = { sessionManager.isLoggedIn },
            certPinLookup = { host, port -> sessionManager.getTrustedCertPin(host, port) }
        )
    }

    fun consumeRejectedCert(host: String): CertPinInfo? {
        val clean = normalizeHost(host)
        return recentRejectedCerts.remove(clean)
    }

    fun findUntrustedCertError(throwable: Throwable?): UntrustedServerCertificateException? {
        var cur = throwable
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is UntrustedServerCertificateException) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun normalizeHost(host: String): String {
        val trimmed = host.trim().lowercase()
            .removePrefix("http://")
            .removePrefix("https://")
        val noPath = trimmed.substringBefore('/')
        return if (noPath.startsWith("[")) {
            noPath.removePrefix("[").substringBefore(']').substringBefore('%')
        } else {
            val colonCount = noPath.count { it == ':' }
            if (colonCount == 1) {
                noPath.substringBefore(':')
            } else {
                noPath.substringBefore('%')
            }
        }
    }

    private val IPV4_172_PRIVATE_REGEX = Regex("""^172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3}$""")
    private val IPV4_PRIVATE_192_REGEX = Regex("""^192\.168\.\d{1,3}\.\d{1,3}$""")
    private val IPV4_PRIVATE_10_REGEX = Regex("""^10\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")
    private val IPV4_LOOPBACK_REGEX = Regex("""^127\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")
    private val IPV6_LINK_LOCAL_REGEX = Regex("""^fe[89ab][0-9a-f]:.*""")
    private val IPV6_ULA_REGEX = Regex("""^f[cd][0-9a-f]{2}:.*""")

    /**
     * Строгая проверка локальных и частных хостов RFC 1918 / Loopback / IPv6 ULA (fc00::/7) и link-local (fe80::/10).
     * Домены вроде "fdexample.com" отклоняются.
     */
    fun isLocalOrPrivateHost(host: String): Boolean {
        val clean = normalizeHost(host)
        if (clean.isEmpty()) return false
        if (clean == "localhost" || clean == "::1" || clean == "0:0:0:0:0:0:0:1") return true
        if (IPV4_LOOPBACK_REGEX.matches(clean) ||
            IPV4_PRIVATE_10_REGEX.matches(clean) ||
            IPV4_PRIVATE_192_REGEX.matches(clean) ||
            IPV4_172_PRIVATE_REGEX.matches(clean)
        ) {
            return true
        }
        return clean.contains(':') && (IPV6_LINK_LOCAL_REGEX.matches(clean) || IPV6_ULA_REGEX.matches(clean))
    }

    internal fun computeSha256Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString("") { "%02x".format(it) }
    }

    internal fun formatSha256Fingerprint(hex: String): String {
        return hex.uppercase().chunked(2).joinToString(":")
    }

    private fun isPinTrusted(host: String, port: Int, sha256Hex: String): Boolean {
        val expectedPin = boundSession?.certPinLookup?.invoke(host, port) ?: return false
        return expectedPin.equals(sha256Hex, ignoreCase = true)
    }

    private fun recordRejectedCert(host: String, port: Int, cert: X509Certificate): CertPinInfo {
        val hex = computeSha256Hex(cert)
        val info = CertPinInfo(
            host = normalizeHost(host),
            port = port,
            sha256Hex = hex,
            formattedFingerprint = formatSha256Fingerprint(hex),
            subject = cert.subjectX500Principal?.name ?: "",
            issuer = cert.issuerX500Principal?.name ?: ""
        )
        recentRejectedCerts[info.host] = info
        val session = boundSession
        val boundHost = session?.serverUrlProvider?.invoke()?.toHttpUrlOrNull()?.host
        if (session?.isLoggedInProvider?.invoke() == true &&
            !boundHost.isNullOrBlank() &&
            normalizeHost(boundHost) == info.host
        ) {
            _untrustedCertEvents.tryEmit(info)
        }
        return info
    }

    private fun isSameServerOrigin(reqUrl: okhttp3.HttpUrl, serverUrl: String): Boolean {
        val srvUrl = serverUrl.trim().toHttpUrlOrNull() ?: return false
        return reqUrl.scheme.equals(srvUrl.scheme, ignoreCase = true) &&
                reqUrl.host.equals(srvUrl.host, ignoreCase = true) &&
                reqUrl.port == srvUrl.port
    }

    private val systemTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    internal fun createTofuTrustManager(baseTrustManager: X509TrustManager): X509ExtendedTrustManager {
        return object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                baseTrustManager.checkClientTrusted(chain, authType)
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                val sysExt = baseTrustManager as? X509ExtendedTrustManager
                if (sysExt != null && socket != null) {
                    sysExt.checkClientTrusted(chain, authType, socket)
                } else {
                    baseTrustManager.checkClientTrusted(chain, authType)
                }
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                val sysExt = baseTrustManager as? X509ExtendedTrustManager
                if (sysExt != null && engine != null) {
                    sysExt.checkClientTrusted(chain, authType, engine)
                } else {
                    baseTrustManager.checkClientTrusted(chain, authType)
                }
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verifyWithTofu(chain, authType, hostHint = null, portHint = -1, socket = null, engine = null)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                val sslSocket = socket as? javax.net.ssl.SSLSocket
                val host = sslSocket?.handshakeSession?.peerHost
                    ?: socket?.inetAddress?.hostAddress
                    ?: socket?.inetAddress?.hostName
                val port = socket?.port ?: -1
                verifyWithTofu(chain, authType, host, port, socket = socket, engine = null)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                val host = engine?.peerHost
                val port = engine?.peerPort ?: -1
                verifyWithTofu(chain, authType, host, port, socket = null, engine = engine)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = baseTrustManager.acceptedIssuers

            private fun verifyWithTofu(
                chain: Array<out X509Certificate>?,
                authType: String?,
                hostHint: String?,
                portHint: Int,
                socket: Socket?,
                engine: SSLEngine?
            ) {
                try {
                    val sysExt = baseTrustManager as? X509ExtendedTrustManager
                    try {
                        when {
                            sysExt != null && engine != null -> sysExt.checkServerTrusted(chain, authType, engine)
                            sysExt != null && socket != null -> sysExt.checkServerTrusted(chain, authType, socket)
                            else -> baseTrustManager.checkServerTrusted(chain, authType)
                        }
                    } catch (_: NullPointerException) {
                        // Защита от OEM-реализаций RootTrustManager при отсутствии handshake-сессии у 3-аргументной перегрузки
                        baseTrustManager.checkServerTrusted(chain, authType)
                    }
                    return
                } catch (sysError: CertificateException) {
                    val leaf = chain?.firstOrNull() ?: throw sysError
                    // Проверяем срок действия сертификата даже при TOFU-пиннинге (не принимаем просроченные сертификаты)
                    try {
                        leaf.checkValidity()
                    } catch (validityErr: CertificateException) {
                        throw validityErr
                    }
                    val parsedBound = boundSession?.serverUrlProvider?.invoke()?.toHttpUrlOrNull()
                    val host = normalizeHost(hostHint ?: parsedBound?.host.orEmpty())
                    val port = if (portHint > 0) {
                        portHint
                    } else {
                        parsedBound?.port?.takeIf { it > 0 } ?: 443
                    }
                    if (host.isBlank()) throw sysError

                    val sha256 = computeSha256Hex(leaf)
                    if (isPinTrusted(host, port, sha256)) {
                        return
                    }
                    val info = recordRejectedCert(host, port, leaf)
                    throw UntrustedServerCertificateException(info, sysError)
                }
            }
        }
    }

    private val tofuTrustManager: X509ExtendedTrustManager by lazy {
        createTofuTrustManager(systemTrustManager)
    }

    val sharedOkHttpClient: OkHttpClient by lazy {
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(tofuTrustManager), null)
        }
        OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, tofuTrustManager)
            .addInterceptor { chain ->
                val original = chain.request()
                val session = boundSession
                val token = session?.tokenProvider?.invoke()
                val serverUrl = session?.serverUrlProvider?.invoke()
                val req = if (!token.isNullOrBlank() && !serverUrl.isNullOrBlank() &&
                    original.header("Authorization") == null && isSameServerOrigin(original.url, serverUrl)
                ) {
                    original.newBuilder().header("Authorization", "Bearer $token").build()
                } else {
                    original
                }
                val response = chain.proceed(req)
                val path = original.url.encodedPath
                val isAuthEndpoint = isAuthPath(path)
                if (response.code == 401 && !isAuthEndpoint &&
                    session?.isLoggedInProvider?.invoke() == true &&
                    !serverUrl.isNullOrBlank() && isSameServerOrigin(original.url, serverUrl)
                ) {
                    notifyUnauthorized()
                }
                response
            }
            .hostnameVerifier { hostname, session ->
                verifyHostnameOrPin(hostname, session)
            }
            .build()
    }

    internal fun verifyHostnameOrPin(
        hostname: String,
        session: javax.net.ssl.SSLSession,
        defaultVerify: (String, javax.net.ssl.SSLSession) -> Boolean = { h, s ->
            HttpsURLConnection.getDefaultHostnameVerifier().verify(h, s)
        }
    ): Boolean {
        if (defaultVerify(hostname, session)) {
            return true
        }
        // Не привязываемся к конкретной подсети или TLD: допускаем несовпадение SAN
        // строго при наличии явно подтвержденного пользователем SHA-256 пина для host:port.
        val peerCert = session.peerCertificates?.firstOrNull() as? X509Certificate ?: return false
        if (runCatching { peerCert.checkValidity() }.isFailure) {
            return false
        }
        val parsedBound = boundSession?.serverUrlProvider?.invoke()?.toHttpUrlOrNull()
        val resolvedPort = if (session.peerPort > 0) {
            session.peerPort
        } else {
            parsedBound?.port?.takeIf { it > 0 } ?: 443
        }
        val sha256 = computeSha256Hex(peerCert)
        val matched = isPinTrusted(normalizeHost(hostname), resolvedPort, sha256)
        if (!matched) {
            recordRejectedCert(hostname, resolvedPort, peerCert)
        }
        return matched
    }

    fun createApiService(sessionManager: SessionManager): MusicApiService {
        init(sessionManager)
        val rawUrl = sessionManager.serverUrl.trim()
        val parsed = rawUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Некорректный URL сервера: '$rawUrl'")
        val baseUrl = if (parsed.toString().endsWith("/")) parsed.toString() else "${parsed}/"

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(sharedOkHttpClient)
            .addConverterFactory(GsonConverterFactory.create(SentinelGson.gson))
            .build()
            .create(MusicApiService::class.java)
    }

    /**
     * Создает временный клиент для проверки подключения и авторизации к произвольному URL
     */
    fun createProbeService(targetUrl: String, sessionManager: SessionManager? = null): MusicApiService {
        if (sessionManager != null) {
            init(sessionManager)
        }
        val parsed = targetUrl.trim().toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Некорректный URL сервера: '$targetUrl'")
        val okHttpClient = sharedOkHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        val baseUrl = if (parsed.toString().endsWith("/")) parsed.toString() else "${parsed}/"

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(SentinelGson.gson))
            .build()
            .create(MusicApiService::class.java)
    }
}
