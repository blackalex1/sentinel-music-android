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
        sm.trustCertPinForUrl("https://192.168.1.25:8443", "AA:BB:CC:DD:EE:FF")
        assertEquals("aabbccddeeff", sm.getTrustedCertPin("192.168.1.25", 8443))
        assertEquals("aabbccddeeff", sm.getTrustedCertPinForUrl("https://192.168.1.25:8443/api/tracks"))

        // Logout удаляет токен
        sm.logout()
        assertNull(sm.token)
        assertFalse(sm.isLoggedIn)
    }

    @Test
    fun `tofuTrustManager delegates non-null socket and engine without RootTrustManager NPE`() {
        val ctx = FakeContext()
        val sm = SessionManager(ctx, FakeSharedPreferences(), FakeSharedPreferences())
        sm.saveSession("https://192.168.1.97:8000", "tok", "admin", true)
        NetworkClient.init(sm)

        val cert = object : java.security.cert.X509Certificate() {
            override fun getEncoded(): ByteArray = "sentinel-test-cert".toByteArray()
            override fun getSubjectX500Principal(): javax.security.auth.x500.X500Principal =
                javax.security.auth.x500.X500Principal("CN=192.168.1.97")
            override fun getIssuerX500Principal(): javax.security.auth.x500.X500Principal =
                javax.security.auth.x500.X500Principal("CN=192.168.1.97")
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
            override fun toString(): String = "FakeCert"
            override fun getPublicKey(): java.security.PublicKey = throw UnsupportedOperationException()
            override fun hasUnsupportedCriticalExtension(): Boolean = false
            override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
            override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
            override fun getExtensionValue(oid: String?): ByteArray? = null
        }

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
            override fun getInetAddress(): java.net.InetAddress = java.net.InetAddress.getByName("192.168.1.97")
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

        val fakeEngine = javax.net.ssl.SSLContext.getDefault().createSSLEngine("192.168.1.97", 8000)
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
        sm.trustCertPin("192.168.1.97", 8000, pin)
        NetworkClient.onCertPinUpdated("192.168.1.97")
        assertTrue(NetworkClient.untrustedCertEvents.replayCache.isEmpty())
        tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeSocket)
        tofuTm.checkServerTrusted(arrayOf(cert), "RSA", fakeEngine)
        assertEquals(2, socketCalls)
        assertEquals(2, engineCalls)
    }
}
