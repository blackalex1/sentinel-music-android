package com.sentinel.music

import com.sentinel.music.data.api.NetworkClient
import com.sentinel.music.data.model.LyricsResponse
import com.sentinel.music.data.model.PlaylistDetailsDto
import com.sentinel.music.data.model.SentinelGson
import com.sentinel.music.data.model.SmartPlaylistDto
import com.sentinel.music.data.model.TrackDto
import com.sentinel.music.data.session.SessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAndSessionSecurityTest {

    @Test
    fun `isLocalOrPrivateHost rejects fd domains while allowing strict IPv6 ULA and RFC1918`() {
        assertFalse(NetworkClient.isLocalOrPrivateHost("fdexample.com"))
        assertFalse(NetworkClient.isLocalOrPrivateHost("fdk-cdn.org"))
        assertFalse(NetworkClient.isLocalOrPrivateHost("172.32.0.1"))
        assertFalse(NetworkClient.isLocalOrPrivateHost("8.8.8.8"))

        assertTrue(NetworkClient.isLocalOrPrivateHost("localhost"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("127.0.0.1:8000"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("192.168.1.55"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("10.0.2.2"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("172.16.0.1"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("172.31.255.254"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("[fd12:3456:789a::1]:8000"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("fc00::1"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("fe80::1%wlan0"))
        assertTrue(NetworkClient.isLocalOrPrivateHost("::1"))
    }

    @Test
    fun `SentinelGson safely parses candidate string ID and null strings without crashing`() {
        val json = """
            {
                "id": "candidate_yt_xyz987",
                "title": null,
                "artist": null,
                "duration": 195.0,
                "cover": "https://cdn.example.org/cover.jpg"
            }
        """.trimIndent()

        val track = SentinelGson.gson.fromJson(json, TrackDto::class.java)
        assertNotNull(track)
        assertTrue(track.id < 0)
        assertTrue(track.isPreview)
        assertEquals("candidate_yt_xyz987", track.candidateId)
        assertEquals("https://cdn.example.org/cover.jpg", track.coverUrl)
        assertEquals("", track.title)
        assertEquals("Без названия", track.safeTitle)
        assertEquals("Неизвестный исполнитель", track.safeArtist)
    }

    @Test
    fun `SentinelGson safely handles null tracks in PlaylistDetailsDto SmartPlaylistDto and null raw in LyricsResponse`() {
        val plJson = """{"id": 5, "title": null, "tracks": null}"""
        val pl = SentinelGson.gson.fromJson(plJson, PlaylistDetailsDto::class.java)
        assertEquals(5, pl.id)
        assertEquals(0, pl.tracks.size)
        assertEquals("Без названия", pl.safeTitle)

        val smartJson = """{"id": "smart_heavy_rotation", "title": "Heavy Rotation", "track_count": 1, "tracks": [{"id": 12, "title": "Song", "artist": "Art"}]}"""
        val smart = SentinelGson.gson.fromJson(smartJson, SmartPlaylistDto::class.java)
        assertEquals("smart_heavy_rotation", smart.id)
        assertEquals(1, smart.tracks.size)

        val lyrJson = """{"synced": true, "lines": null, "raw": null}"""
        val lyrics = SentinelGson.gson.fromJson(lyrJson, LyricsResponse::class.java)
        assertTrue(lyrics.synced)
        assertEquals(0, lyrics.lines.size)
        assertEquals("", lyrics.safeRaw)
    }

    @Test
    fun `SessionManager migrates plaintext token to secure storage and manages TOFU cert pins`() {
        val ctx = FakeContext()
        val legacyPrefs = FakeSharedPreferences().apply {
            edit().putString("auth_token", "legacy_jwt_secret").apply()
        }
        val securePrefs = FakeSharedPreferences()

        val sm = SessionManager(ctx, legacyPrefs, securePrefs)

        // Токен мигрирован в securePrefs и удален из обычных SharedPreferences
        assertNull(legacyPrefs.getString("auth_token", null))
        assertEquals("legacy_jwt_secret", sm.token)
        assertTrue(sm.isLoggedIn)

        // TOFU pinning
        sm.trustCertPinForUrl("https://music.example.org:8443", "AA:BB:CC:DD:EE:FF")
        assertEquals("aabbccddeeff", sm.getTrustedCertPin("music.example.org", 8443))
        assertEquals("aabbccddeeff", sm.getTrustedCertPinForUrl("https://music.example.org:8443/api/tracks"))

        // Logout удаляет токен
        sm.logout()
        assertNull(sm.token)
        assertFalse(sm.isLoggedIn)
    }

    private fun createFakeCert(
        cn: String,
        encodedBytes: ByteArray = "sentinel-test-$cn".toByteArray()
    ): java.security.cert.X509Certificate = object : java.security.cert.X509Certificate() {
        override fun getEncoded(): ByteArray = encodedBytes
        override fun getSubjectX500Principal(): javax.security.auth.x500.X500Principal =
            javax.security.auth.x500.X500Principal("CN=$cn")
        override fun getIssuerX500Principal(): javax.security.auth.x500.X500Principal =
            javax.security.auth.x500.X500Principal("CN=$cn")
        override fun checkValidity() {}
        override fun checkValidity(date: java.util.Date?) {}
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): java.math.BigInteger = java.math.BigInteger.ONE
        override fun getIssuerDN(): java.security.Principal = issuerX500Principal
        override fun getSubjectDN(): java.security.Principal = subjectX500Principal
        override fun getNotBefore(): java.util.Date = java.util.Date(0)
        override fun getNotAfter(): java.util.Date = java.util.Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = ByteArray(0)
        override fun getSignature(): ByteArray = ByteArray(0)
        override fun getSigAlgName(): String = "SHA256withRSA"
        override fun getSigAlgOID(): String = "1.2.840.113549.1.1.11"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = -1
        override fun verify(key: java.security.PublicKey?) {}
        override fun verify(key: java.security.PublicKey?, sigProvider: String?) {}
        override fun toString(): String = "FakeCert($cn)"
        override fun getPublicKey(): java.security.PublicKey = throw UnsupportedOperationException()
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getExtensionValue(oid: String?): ByteArray? = null
    }

    @Test
    fun `tofuTrustManager delegates non-null socket and engine without RootTrustManager NPE`() {
        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences())
        sm.saveSession("https://192.0.2.10:8000", "tok", "admin", true)
        NetworkClient.init(sm)

        val cert = createFakeCert("192.0.2.10", "sentinel-test-cert".toByteArray())

        // Эмулируем Android RootTrustManager: падает с NPE, если 3-аргументным перегрузкам передать null
        var socketCalls = 0
        var engineCalls = 0
        val strictAndroidTm = object : javax.net.ssl.X509ExtendedTrustManager() {
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, s: java.net.Socket?) {}
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, e: javax.net.ssl.SSLEngine?) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {
                throw java.security.cert.CertificateException("self-signed")
            }
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, s: java.net.Socket?) {
                if (s == null) throw NullPointerException("socket null")
                socketCalls++
                throw java.security.cert.CertificateException("self-signed")
            }
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?, e: javax.net.ssl.SSLEngine?) {
                if (e == null) throw NullPointerException("engine.getHandshakeSession() on null")
                engineCalls++
                throw java.security.cert.CertificateException("self-signed")
            }
        }

        val tofuTm = NetworkClient.createTofuTrustManager(strictAndroidTm)
        val fakeSocket = object : java.net.Socket() {
            override fun getInetAddress(): java.net.InetAddress = java.net.InetAddress.getByName("192.0.2.10")
            override fun getPort(): Int = 8000
        }

        var thrown: Throwable? = null
        try {
            tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeSocket)
        } catch (t: Throwable) {
            thrown = t
        }

        assertEquals(1, socketCalls)
        assertEquals(0, engineCalls)
        assertTrue(thrown is com.sentinel.music.data.api.UntrustedServerCertificateException)

        val fakeEngine = javax.net.ssl.SSLContext.getDefault().createSSLEngine("192.0.2.10", 8000)
        var engineThrown: Throwable? = null
        try {
            tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeEngine)
        } catch (t: Throwable) {
            engineThrown = t
        }
        assertEquals(1, engineCalls)
        assertTrue(engineThrown is com.sentinel.music.data.api.UntrustedServerCertificateException)
        assertEquals(1, NetworkClient.untrustedCertEvents.replayCache.size)

        // После подтверждения SHA-256 пина checkServerTrusted проходит без ошибок для Socket и SSLEngine
        val pin = (thrown as com.sentinel.music.data.api.UntrustedServerCertificateException).certInfo.sha256Hex
        sm.trustCertPin("192.0.2.10", 8000, pin)
        NetworkClient.onCertPinUpdated("192.0.2.10")
        assertTrue(NetworkClient.untrustedCertEvents.replayCache.isEmpty())
        tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeSocket)
        tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeEngine)
        assertEquals(2, socketCalls)
        assertEquals(2, engineCalls)
    }

    @Test
    fun `AppUpdateHelper enforces https GitHub hosts and mandatory SHA-256 verification`() {
        val helper = com.sentinel.music.data.update.AppUpdateHelper
        assertTrue(helper.isTrustedGithubUrl("https://github.com/blackalex1/sentinel-music-android/releases/download/v1.0.0/app.apk"))
        assertTrue(helper.isTrustedGithubUrl("https://api.github.com/repos/blackalex1/sentinel-music-android/releases/latest"))
        assertTrue(helper.isTrustedGithubUrl("https://objects.githubusercontent.com/github-production-release-asset/123.apk"))

        assertFalse(helper.isTrustedGithubUrl("http://github.com/blackalex1/repo/app.apk"))
        assertFalse(helper.isTrustedGithubUrl("https://github.com.evil.com/app.apk"))
        assertFalse(helper.isTrustedGithubUrl("https://evil.example.org/app.apk"))
        assertFalse(helper.isTrustedGithubUrl("https://attacker@github.com/app.apk"))

        val sampleHash = "a".repeat(64)
        val otherHash = "b".repeat(64)
        val sumsText = """
            $otherHash  other-file.zip
            $sampleHash *Sentinel-Music-v1.0.0.apk
        """.trimIndent()
        assertEquals(sampleHash, helper.parseSha256FromText(sumsText, "Sentinel-Music-v1.0.0.apk"))
        assertNull(helper.parseSha256FromText(sumsText, "missing.apk"))
        assertEquals(sampleHash, helper.parseSha256FromText("sha256:${sampleHash.uppercase()}"))

        val releaseWithDigest = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/blackalex1/sentinel-music-android/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "Sentinel-Music-v1.2.0.apk",
                  "browser_download_url": "https://github.com/blackalex1/sentinel-music-android/releases/download/v1.2.0/Sentinel-Music-v1.2.0.apk",
                  "digest": "sha256:$sampleHash"
                }
              ]
            }
        """.trimIndent()
        val parsedWithDigest = helper.parseGithubReleaseJson(releaseWithDigest)
        assertEquals("1.2.0", parsedWithDigest.version)
        assertEquals(sampleHash, parsedWithDigest.expectedSha256)

        val releaseWithoutDigest = """
            {
              "tag_name": "v1.2.0",
              "assets": [
                {
                  "name": "Sentinel-Music-v1.2.0.apk",
                  "browser_download_url": "https://github.com/blackalex1/sentinel-music-android/releases/download/v1.2.0/Sentinel-Music-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()
        val parsedNoDigest = helper.parseGithubReleaseJson(releaseWithoutDigest)
        assertNull(parsedNoDigest.expectedSha256)
        assertNull(parsedNoDigest.sha256AssetUrl)

        assertTrue(helper.isNewerAppVersion("1.2.10", "1.2.2"))
        assertTrue(helper.isNewerAppVersion("v1.0.1-beta", "1.0.0"))
        assertFalse(helper.isNewerAppVersion("1.0.0", "1.0.0"))
    }

    @Test
    fun `hostnameVerifier allows any valid external host if SHA-256 pin matches and rejects mismatched port`() {
        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences()).apply {
            saveSession("https://music.remote-vpn.example:8443", "tok", "alex", false)
        }
        NetworkClient.init(sm)

        val cert = createFakeCert("OtherName", byteArrayOf(0x30, 0x22, 0x11, 0x05, 0x7F))

        val fakeSession = object : javax.net.ssl.SSLSession {
            override fun getId(): ByteArray = ByteArray(0)
            override fun getSessionContext(): javax.net.ssl.SSLSessionContext? = null
            override fun getCreationTime(): Long = 0L
            override fun getLastAccessedTime(): Long = 0L
            override fun invalidate() {}
            override fun isValid(): Boolean = true
            override fun putValue(name: String?, value: Any?) {}
            override fun getValue(name: String?): Any? = null
            override fun removeValue(name: String?) {}
            override fun getValueNames(): Array<String> = emptyArray()
            override fun getPeerCertificates(): Array<java.security.cert.Certificate> = arrayOf(cert)
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            @Deprecated("Deprecated in Java")
            override fun getPeerCertificateChain(): Array<javax.security.cert.X509Certificate> = emptyArray()
            override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
            override fun getPeerPrincipal(): java.security.Principal? = null
            override fun getLocalPrincipal(): java.security.Principal? = null
            override fun getCipherSuite(): String = "TLS_AES_128_GCM_SHA256"
            override fun getProtocol(): String = "TLSv1.3"
            override fun getPeerHost(): String = "music.remote-vpn.example"
            override fun getPeerPort(): Int = 8443
            override fun getPacketBufferSize(): Int = 16384
            override fun getApplicationBufferSize(): Int = 16384
        }

        assertFalse(NetworkClient.verifyHostnameOrPin("music.remote-vpn.example", fakeSession) { _, _ -> false })

        val pin = NetworkClient.computeSha256Hex(cert)
        sm.trustCertPin("music.remote-vpn.example", 8443, pin)
        assertTrue(NetworkClient.verifyHostnameOrPin("music.remote-vpn.example", fakeSession) { _, _ -> false })
        assertFalse(NetworkClient.verifyHostnameOrPin("wrong-host.example", fakeSession) { _, _ -> false })
    }

    @Test
    fun `SessionManager persists selected UI theme across restarts`() {
        val ctx = FakeContext()
        val prefs = FakeSharedPreferences()
        val sm = SessionManager(ctx, prefs, FakeSharedPreferences())

        assertEquals("obsidian-glass", sm.uiThemeId)
        assertEquals("obsidian-glass", sm.uiThemeFlow.value)

        sm.uiThemeId = "light-clean"
        assertEquals("light-clean", sm.uiThemeId)
        assertEquals("light-clean", sm.uiThemeFlow.value)

        val restored = SessionManager(ctx, prefs, FakeSharedPreferences())
        assertEquals("light-clean", restored.uiThemeId)

        restored.uiThemeId = "minimal-blueprint"
        assertEquals("minimal-blueprint", restored.uiThemeFlow.value)
    }

    @Test
    fun `formatConnectErrorMessage detects UnknownHostException and formats actionable hint`() {
        val dnsErr = RuntimeException("Connect fail", java.net.UnknownHostException("Unable to resolve host \"music.example.local\": No address associated with hostname"))
        assertTrue(com.sentinel.music.presentation.auth.isUnknownHostThrowable(dnsErr))
        val formatted = com.sentinel.music.presentation.auth.formatConnectErrorMessage(
            e = dnsErr,
            targetUrl = "https://music.example.local:8443",
            isQrAuth = true
        )
        assertTrue(formatted.contains("music.example.local"))
        assertTrue(formatted.contains("Private DNS"))

        val authErr = Exception("HTTP 401 Unauthorized")
        assertFalse(com.sentinel.music.presentation.auth.isUnknownHostThrowable(authErr))
        val formatted401 = com.sentinel.music.presentation.auth.formatConnectErrorMessage(
            e = authErr,
            targetUrl = "https://music.example.org:8443",
            isQrAuth = true
        )
        assertTrue(formatted401.contains("401"))
    }
}
