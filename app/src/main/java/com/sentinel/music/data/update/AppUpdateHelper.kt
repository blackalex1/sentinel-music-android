package com.sentinel.music.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.google.gson.JsonParser
import com.sentinel.music.data.model.safeJsonArray
import com.sentinel.music.data.model.safeString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Помощник для безопасной проверки, загрузки и криптографической верификации обновлений APK с GitHub.
 */
object AppUpdateHelper {
    const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/blackalex1/sentinel-music-android/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL =
        "https://github.com/blackalex1/sentinel-music-android/releases"

    private val SHA256_HEX_REGEX = Regex("^[a-f0-9]{64}$")
    private const val MAX_REDIRECTS = 5

    data class GithubReleaseInfo(
        val version: String,
        val htmlUrl: String,
        val apkUrl: String?,
        val apkFileName: String?,
        val expectedSha256: String?,
        val sha256AssetUrl: String?
    )

    fun isTrustedGithubUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        val host = parsed.host.lowercase()
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".github.com") ||
            host.endsWith(".githubusercontent.com")
    }

    fun normalizeSha256Hex(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()
        return cleaned.takeIf { SHA256_HEX_REGEX.matches(it) }
    }

    fun parseSha256FromText(content: String, expectedFileName: String? = null): String? {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        if (lines.isEmpty()) return null

        if (!expectedFileName.isNullOrBlank()) {
            val targetBase = expectedFileName.substringAfterLast('/').lowercase()
            for (line in lines) {
                val parts = line.split(Regex("\\s+"), limit = 2)
                val hash = normalizeSha256Hex(parts.firstOrNull()) ?: continue
                if (parts.size == 2) {
                    val fileToken = parts[1].trim().removePrefix("*").substringAfterLast('/').lowercase()
                    if (fileToken == targetBase) return hash
                }
            }
            if (lines.size > 1) return null
        }

        if (lines.size == 1) {
            val firstToken = lines.first().split(Regex("\\s+"), limit = 2).firstOrNull()
            return normalizeSha256Hex(firstToken)
        }
        return null
    }

    fun parseGithubReleaseJson(jsonBody: String): GithubReleaseInfo {
        val rootEl = JsonParser.parseString(jsonBody)
        if (rootEl == null || !rootEl.isJsonObject) {
            return GithubReleaseInfo("", GITHUB_RELEASES_PAGE_URL, null, null, null, null)
        }
        val json = rootEl.asJsonObject
        val tagName = (json.safeString("tag_name") ?: "").removePrefix("v").removePrefix("V").trim()
        val rawHtmlUrl = json.safeString("html_url") ?: GITHUB_RELEASES_PAGE_URL
        val htmlUrl = if (isTrustedGithubUrl(rawHtmlUrl)) rawHtmlUrl else GITHUB_RELEASES_PAGE_URL

        var apkUrl: String? = null
        var apkName: String? = null
        var expectedSha256: String? = null
        var sha256AssetUrl: String? = null

        val assets = json.safeJsonArray("assets")
        if (assets != null) {
            for (i in 0 until assets.size()) {
                val el = assets[i]
                if (!el.isJsonObject) continue
                val asset = el.asJsonObject
                val name = asset.safeString("name") ?: ""
                val downloadUrl = asset.safeString("browser_download_url") ?: ""
                if (name.endsWith(".apk", ignoreCase = true) && isTrustedGithubUrl(downloadUrl)) {
                    apkUrl = downloadUrl
                    apkName = name
                    expectedSha256 = normalizeSha256Hex(asset.safeString("digest"))
                    break
                }
            }
            if (expectedSha256 == null && !apkName.isNullOrBlank()) {
                val preferredNames = listOf(
                    "$apkName.sha256",
                    "$apkName.sha256.txt",
                    "sha256sums.txt",
                    "sha256sums"
                )
                for (preferred in preferredNames) {
                    for (i in 0 until assets.size()) {
                        val el = assets[i]
                        if (!el.isJsonObject) continue
                        val asset = el.asJsonObject
                        val name = asset.safeString("name") ?: ""
                        val url = asset.safeString("browser_download_url") ?: ""
                        if (name.equals(preferred, ignoreCase = true) && isTrustedGithubUrl(url)) {
                            sha256AssetUrl = url
                            break
                        }
                    }
                    if (sha256AssetUrl != null) break
                }
            }
        }

        return GithubReleaseInfo(
            version = tagName,
            htmlUrl = htmlUrl,
            apkUrl = apkUrl,
            apkFileName = apkName,
            expectedSha256 = expectedSha256,
            sha256AssetUrl = sha256AssetUrl
        )
    }

    /**
     * Открывает HTTP-соединение с ручной проверкой всех редиректов (strictly https + GitHub hosts).
     * Вызывающая сторона обязана вызвать disconnect() у возвращённого HttpURLConnection.
     */
    @Throws(IOException::class)
    fun openPinnedGithubConnection(
        initialUrl: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 20000
    ): HttpURLConnection {
        if (!isTrustedGithubUrl(initialUrl)) {
            throw IOException("Недоверенный URL обновления: отклонён")
        }
        var currentUrl = initialUrl
        var redirectCount = 0

        while (true) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                for ((k, v) in headers) {
                    setRequestProperty(k, v)
                }
            }
            try {
                val code = conn.responseCode
                if (code in 301..308) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        throw IOException("Пустой заголовок редиректа (HTTP $code)")
                    }
                    redirectCount++
                    if (redirectCount > MAX_REDIRECTS) {
                        throw IOException("Превышено число редиректов при загрузке обновления")
                    }
                    val resolvedUrl = URL(URL(currentUrl), location).toString()
                    if (!isTrustedGithubUrl(resolvedUrl)) {
                        throw IOException("Редирект на недоверенный домен заблокирован")
                    }
                    currentUrl = resolvedUrl
                    continue
                }
                return conn
            } catch (e: Exception) {
                conn.disconnect()
                if (e is IOException) throw e
                throw IOException("Ошибка соединения с GitHub: ${e.message}", e)
            }
        }
    }

    fun fetchPinnedText(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = openPinnedGithubConnection(
            initialUrl = url,
            headers = headers,
            connectTimeoutMs = 8000,
            readTimeoutMs = 8000
        )
        return try {
            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                ""
            }
            code to text
        } finally {
            conn.disconnect()
        }
    }

    fun isNewerAppVersion(latest: String, current: String): Boolean {
        val cleanLatest = latest.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = current.trim().removePrefix("v").removePrefix("V")
        if (cleanLatest.isBlank() || cleanCurrent.isBlank()) return false
        val latestParts = cleanLatest.split(".").mapNotNull { it.substringBefore("-").trim().toIntOrNull() }
        val currentParts = cleanCurrent.split(".").mapNotNull { it.substringBefore("-").trim().toIntOrNull() }
        if (latestParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    fun sha256BytesHex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyApkFileAndSignatures(
        context: Context,
        apkFile: File,
        expectedSha256: String?
    ): String? {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return "Скачанный файл обновления пуст"
        }
        val cleanExpected = normalizeSha256Hex(expectedSha256)
            ?: return "Отсутствует обязательная контрольная сумма SHA-256 релиза. Установка отклонена."

        val digest = MessageDigest.getInstance("SHA-256")
        apkFile.inputStream().use { input ->
            val buf = ByteArray(16384)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
        if (actualHex != cleanExpected) {
            return "Контрольная сумма SHA-256 обновления не совпадает"
        }

        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val archiveInfo = pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES
            ) ?: return "Повреждённый пакет APK"
            val installedInfo = pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val newSigs = archiveInfo.signingInfo?.apkContentsSigners
                ?.map { sha256BytesHex(it.toByteArray()) }
                ?.toSet()
                .orEmpty()
            val curSigs = installedInfo.signingInfo?.apkContentsSigners
                ?.map { sha256BytesHex(it.toByteArray()) }
                ?.toSet()
                .orEmpty()
            if (newSigs.isEmpty() || curSigs.isEmpty() || newSigs != curSigs) {
                return "Подпись APK обновления не совпадает с установленным приложением"
            }
        } else {
            @Suppress("DEPRECATION")
            val archiveInfo = pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.GET_SIGNATURES
            ) ?: return "Повреждённый пакет APK"
            @Suppress("DEPRECATION")
            val installedInfo = pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNATURES
            )
            @Suppress("DEPRECATION")
            val newSigs = archiveInfo.signatures
                ?.map { sha256BytesHex(it.toByteArray()) }
                ?.toSet()
                .orEmpty()
            @Suppress("DEPRECATION")
            val curSigs = installedInfo.signatures
                ?.map { sha256BytesHex(it.toByteArray()) }
                ?.toSet()
                .orEmpty()
            if (newSigs.isEmpty() || curSigs.isEmpty() || newSigs != curSigs) {
                return "Подпись APK обновления не совпадает с установленным приложением"
            }
        }
        return null
    }
}
