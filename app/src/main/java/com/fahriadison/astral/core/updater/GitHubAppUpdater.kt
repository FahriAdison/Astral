package com.fahriadison.astral.core.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.fahriadison.astral.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

@Immutable
data class GitHubReleaseInfo(
    val versionName: String,
    val tagName: String,
    val title: String,
    val changelog: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String? = null,
)

enum class AppUpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    NEEDS_INSTALL_PERMISSION,
    ERROR,
}

@Immutable
data class AppUpdaterUiState(
    val status: AppUpdateStatus = AppUpdateStatus.IDLE,
    val release: GitHubReleaseInfo? = null,
    val downloadProgress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val errorMessage: String? = null,
    val checkedAtEpochMs: Long? = null,
)

sealed interface ApkInstallLaunchResult {
    data class ReadyIntent(val intent: Intent) : ApkInstallLaunchResult
    data class NeedsUnknownSourcePermission(val settingsIntent: Intent) : ApkInstallLaunchResult
    data class Failure(val message: String) : ApkInstallLaunchResult
}

/**
 * Checks GitHub releases for FahriAdison/Astral using HttpURLConnection
 * and manages explicit user-triggered APK download and install handoff.
 */
class GitHubAppUpdater(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val json by lazy { Json { ignoreUnknownKeys = true } }

    private val _state = MutableStateFlow(AppUpdaterUiState())
    val state: StateFlow<AppUpdaterUiState> = _state.asStateFlow()

    @Volatile
    private var hasCheckedInSession = false

    suspend fun checkForUpdatesIfNeeded() {
        if (hasCheckedInSession && _state.value.status != AppUpdateStatus.ERROR) return
        checkForUpdates(force = false)
    }

    suspend fun checkForUpdates(force: Boolean = true) = withContext(Dispatchers.IO) {
        val current = _state.value
        if (current.status == AppUpdateStatus.DOWNLOADING ||
            current.status == AppUpdateStatus.CHECKING
        ) {
            return@withContext
        }
        if (!force && hasCheckedInSession) return@withContext

        _state.update {
            it.copy(
                status = AppUpdateStatus.CHECKING,
                errorMessage = null,
            )
        }
        try {
            val release = fetchLatestRelease()
            hasCheckedInSession = true
            val isNewer = isRemoteVersionNewer(
                remoteVersion = release.versionName,
                currentVersion = BuildConfig.VERSION_NAME,
            )
            val cached = if (isNewer) verifyCachedApk(release) else CachedApkVerification.Missing
            _state.update {
                when {
                    !isNewer -> AppUpdaterUiState(
                        status = AppUpdateStatus.UP_TO_DATE,
                        release = release,
                        checkedAtEpochMs = System.currentTimeMillis(),
                    )
                    cached is CachedApkVerification.Valid -> AppUpdaterUiState(
                        status = AppUpdateStatus.READY_TO_INSTALL,
                        release = release,
                        downloadProgress = 1f,
                        downloadedBytes = cached.file.length(),
                        totalBytes = cached.file.length(),
                        downloadedApkPath = cached.file.absolutePath,
                        checkedAtEpochMs = System.currentTimeMillis(),
                    )
                    cached is CachedApkVerification.Corrupt -> AppUpdaterUiState(
                        status = AppUpdateStatus.ERROR,
                        release = release,
                        errorMessage = cached.message,
                        checkedAtEpochMs = System.currentTimeMillis(),
                    )
                    else -> AppUpdaterUiState(
                        status = AppUpdateStatus.UPDATE_AVAILABLE,
                        release = release,
                        checkedAtEpochMs = System.currentTimeMillis(),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    status = AppUpdateStatus.ERROR,
                    errorMessage = e.message ?: "Gagal memeriksa pembaruan dari GitHub",
                    checkedAtEpochMs = System.currentTimeMillis(),
                )
            }
        }
    }

    suspend fun downloadReleaseApk() = withContext(Dispatchers.IO) {
        val release = _state.value.release ?: return@withContext
        val apkUrl = release.apkUrl
        if (apkUrl.isNullOrBlank() || !isTrustedDownloadUrl(apkUrl)) {
            _state.update {
                it.copy(
                    status = AppUpdateStatus.ERROR,
                    errorMessage = "Asset APK HTTPS tidak tersedia di rilis ini.",
                )
            }
            return@withContext
        }

        val updateDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val safeName = "Astral-${sanitizeFilename(release.versionName)}.apk"
        val finalFile = File(updateDir, safeName)
        val hashFile = sha256SidecarFor(finalFile)
        val partFile = File(updateDir, "$safeName.part")

        updateDir.listFiles()?.forEach { old ->
            if (old.name != finalFile.name && old.name != hashFile.name) {
                runCatching { old.delete() }
            }
        }
        when (val cached = verifyCachedApk(release)) {
            is CachedApkVerification.Valid -> {
                _state.update {
                    it.copy(
                        status = AppUpdateStatus.READY_TO_INSTALL,
                        downloadProgress = 1f,
                        downloadedBytes = cached.file.length(),
                        totalBytes = cached.file.length(),
                        downloadedApkPath = cached.file.absolutePath,
                        errorMessage = null,
                    )
                }
                return@withContext
            }
            is CachedApkVerification.Corrupt -> {
                _state.update {
                    it.copy(
                        status = AppUpdateStatus.ERROR,
                        downloadProgress = null,
                        downloadedApkPath = null,
                        errorMessage = cached.message,
                    )
                }
                return@withContext
            }
            CachedApkVerification.Missing -> Unit
        }

        _state.update {
            it.copy(
                status = AppUpdateStatus.DOWNLOADING,
                downloadProgress = 0f,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
                errorMessage = null,
            )
        }

        try {
            val conn = openSecureConnectionWithRedirects(
                initialUrl = apkUrl,
                accept = "application/octet-stream",
                connectTimeoutMs = 10_000,
                readTimeoutMs = 25_000,
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("Gagal mengunduh APK (HTTP $code)")
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16_384)
                var lastUiUpdateMs = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (currentCoroutineContext().isActive) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdateMs >= 140L || (contentLength > 0L && downloaded >= contentLength)) {
                                lastUiUpdateMs = now
                                val fraction = if (contentLength > 0L) {
                                    (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                _state.update {
                                    it.copy(
                                        status = AppUpdateStatus.DOWNLOADING,
                                        downloadProgress = fraction,
                                        downloadedBytes = downloaded,
                                        totalBytes = contentLength,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!currentCoroutineContext().isActive) {
                    partFile.delete()
                    throw CancellationException("Unduhan dibatalkan")
                }
                if (downloaded <= 0L) {
                    partFile.delete()
                    throw IOException("File APK kosong")
                }
                if (!isDownloadComplete(downloaded, contentLength)) {
                    partFile.delete()
                    throw IOException("Unduhan APK tidak lengkap ($downloaded/$contentLength byte)")
                }
                val shaAssetDeclared = !release.sha256AssetUrl.isNullOrBlank()
                val shaAssetText = release.sha256AssetUrl
                    ?.takeIf { isTrustedDownloadUrl(it) }
                    ?.let { shaUrl -> runCatching { fetchTextAsset(shaUrl) }.getOrNull() }
                val parsedAssetSha = parseSha256AssetText(shaAssetText)
                if (shaAssetDeclared && parsedAssetSha == null) {
                    runCatching {
                        partFile.delete()
                        finalFile.delete()
                        hashFile.delete()
                    }
                    throw IOException("Gagal mengunduh atau memverifikasi file checksum SHA-256 rilis")
                }
                val expectedSha = parsedAssetSha ?: extractExpectedSha256FromBody(release.changelog)
                val actualSha = computeSha256(partFile)
                if (!verifyChecksumWithPolicy(
                        actualSha = actualSha,
                        expectedSha = expectedSha,
                        shaAssetDeclared = shaAssetDeclared,
                        shaAssetParsed = parsedAssetSha != null,
                    )
                ) {
                    runCatching {
                        partFile.delete()
                        finalFile.delete()
                        hashFile.delete()
                    }
                    throw IOException("Verifikasi SHA-256 APK gagal: checksum tidak cocok")
                }
                if (expectedSha == null) {
                    Log.w(TAG, "SHA-256 checksum unavailable for ${release.tagName}; proceeding (fail-open)")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                writeSha256Sidecar(finalFile, actualSha)
                _state.update {
                    it.copy(
                        status = AppUpdateStatus.READY_TO_INSTALL,
                        downloadProgress = 1f,
                        downloadedBytes = finalFile.length(),
                        totalBytes = finalFile.length(),
                        downloadedApkPath = finalFile.absolutePath,
                        errorMessage = null,
                    )
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            runCatching { partFile.delete() }
            _state.update {
                it.copy(
                    status = AppUpdateStatus.UPDATE_AVAILABLE,
                    downloadProgress = null,
                )
            }
            throw e
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            _state.update {
                it.copy(
                    status = AppUpdateStatus.ERROR,
                    downloadProgress = null,
                    errorMessage = e.message ?: "Gagal mengunduh APK pembaruan",
                )
            }
        }
    }

    fun buildInstallLaunch(context: Context): ApkInstallLaunchResult {
        val path = _state.value.downloadedApkPath ?: return ApkInstallLaunchResult.Failure(
            "File APK belum diunduh.",
        )
        val apkFile = File(path)
        if (!apkFile.exists() || apkFile.length() <= 0L || !sha256SidecarFor(apkFile).exists()) {
            _state.update {
                it.copy(
                    status = AppUpdateStatus.UPDATE_AVAILABLE,
                    downloadedApkPath = null,
                )
            }
            return ApkInstallLaunchResult.Failure("File APK atau checksum tidak ditemukan. Silakan unduh ulang.")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            _state.update { it.copy(status = AppUpdateStatus.NEEDS_INSTALL_PERMISSION) }
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )
            return ApkInstallLaunchResult.NeedsUnknownSourcePermission(settingsIntent)
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            _state.update { it.copy(status = AppUpdateStatus.READY_TO_INSTALL) }
            ApkInstallLaunchResult.ReadyIntent(installIntent)
        }.getOrElse { err ->
            ApkInstallLaunchResult.Failure(err.message ?: "Gagal membuka installer APK")
        }
    }

    fun onInstallPermissionReturned() {
        val cur = _state.value
        if (cur.downloadedApkPath != null && File(cur.downloadedApkPath).exists()) {
            _state.update { it.copy(status = AppUpdateStatus.READY_TO_INSTALL) }
        }
    }

    private sealed interface CachedApkVerification {
        data class Valid(val file: File) : CachedApkVerification
        data class Corrupt(val message: String) : CachedApkVerification
        data object Missing : CachedApkVerification
    }

    private fun sha256SidecarFor(apkFile: File): File = File(apkFile.parentFile, "${apkFile.name}.sha256")

    private fun verifyCachedApk(release: GitHubReleaseInfo): CachedApkVerification {
        val updateDir = File(appContext.cacheDir, "updates")
        val candidate = File(updateDir, "Astral-${sanitizeFilename(release.versionName)}.apk")
        val sidecar = sha256SidecarFor(candidate)
        if (!candidate.exists() || candidate.length() <= 0L) {
            runCatching { sidecar.delete() }
            return CachedApkVerification.Missing
        }
        if (release.apkSizeBytes > 0L && candidate.length() != release.apkSizeBytes) {
            runCatching {
                candidate.delete()
                sidecar.delete()
            }
            return CachedApkVerification.Corrupt("Ukuran APK cache tidak cocok. File dihapus, silakan unduh ulang.")
        }
        val expectedHash = runCatching {
            if (sidecar.exists()) sidecar.readText(Charsets.UTF_8).trim().lowercase(Locale.US) else ""
        }.getOrDefault("")
        val bodyExpectedHash = extractExpectedSha256FromBody(release.changelog)
        if (expectedHash.length != 64 || !expectedHash.all { it in '0'..'9' || it in 'a'..'f' } ||
            (bodyExpectedHash != null && expectedHash != bodyExpectedHash)
        ) {
            runCatching {
                candidate.delete()
                sidecar.delete()
            }
            return CachedApkVerification.Corrupt("Checksum SHA-256 APK cache hilang atau rusak. Silakan unduh ulang.")
        }
        val actualHash = runCatching { computeSha256(candidate) }.getOrNull()
        if (actualHash == null || actualHash != expectedHash) {
            runCatching {
                candidate.delete()
                sidecar.delete()
            }
            return CachedApkVerification.Corrupt("Checksum SHA-256 APK cache tidak cocok. File dihapus, silakan unduh ulang.")
        }
        return CachedApkVerification.Valid(candidate)
    }

    private fun writeSha256Sidecar(apkFile: File, digestHex: String) {
        val sidecar = sha256SidecarFor(apkFile)
        val tmp = File(apkFile.parentFile, "${apkFile.name}.sha256.tmp")
        tmp.writeText(digestHex, Charsets.UTF_8)
        if (sidecar.exists()) sidecar.delete()
        if (!tmp.renameTo(sidecar)) {
            tmp.copyTo(sidecar, overwrite = true)
            tmp.delete()
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16_384)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().toHexLower()
    }

    private fun ByteArray.toHexLower(): String = joinToString("") { b ->
        "%02x".format(Locale.US, b)
    }

    private fun fetchLatestRelease(): GitHubReleaseInfo {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "Astral/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                if (code == 404) {
                    throw IOException("Belum ada rilis publik yang tersedia di GitHub.")
                }
                val msg = runCatching {
                    json.parseToJsonElement(raw).jsonObject["message"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                throw IOException(msg ?: "GitHub API HTTP $code")
            }
            val root = json.parseToJsonElement(raw)
            // /releases returns newest-first and includes prereleases (unlike /releases/latest).
            val releaseArray = (root as? JsonArray)?.takeIf { it.isNotEmpty() }
                ?: throw IOException("Belum ada rilis publik yang tersedia di GitHub.")
            val entry = releaseArray
                .mapNotNull { it as? JsonObject }
                .firstOrNull { obj -> obj["draft"]?.jsonPrimitive?.booleanOrNull != true }
                ?: throw IOException("Belum ada rilis publik yang tersedia di GitHub.")
            val tag = entry["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank {
                throw IOException("Tag rilis tidak ditemukan")
            }
            val cleanVersion = tag.trim().removePrefix("v").removePrefix("V")
            val name = entry["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { tag }
            val body = entry["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val publishedAt = entry["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val htmlUrl = entry["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .takeIf { it.startsWith("https://") }
                ?: "https://github.com/FahriAdison/Astral/releases"

            val assets = (entry["assets"] as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
            val apkAsset = assets
                .firstOrNull { obj ->
                    val assetName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val mime = obj["content_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val dlUrl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    (assetName.endsWith(".apk", ignoreCase = true) ||
                        mime.equals("application/vnd.android.package-archive", ignoreCase = true)) &&
                        isTrustedDownloadUrl(dlUrl)
                }
            val apkName = apkAsset?.get("name")?.jsonPrimitive?.contentOrNull
            val shaAsset = assets.firstOrNull { obj ->
                val assetName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val dlUrl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                apkName != null &&
                    assetName.equals("$apkName.sha256", ignoreCase = true) &&
                    isTrustedDownloadUrl(dlUrl)
            } ?: assets.firstOrNull { obj ->
                val assetName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val dlUrl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                (assetName.endsWith(".apk.sha256", ignoreCase = true) ||
                    assetName.endsWith(".sha256", ignoreCase = true)) &&
                    isTrustedDownloadUrl(dlUrl)
            }

            // Draft disembunyikan saat pemilihan entry di atas; prerelease tetap ditawarkan.

            GitHubReleaseInfo(
                versionName = cleanVersion,
                tagName = tag,
                title = name,
                changelog = body.ifBlank { "Tidak ada catatan perubahan pada rilis ini." },
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                apkUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull,
                apkName = apkName,
                apkSizeBytes = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L,
                sha256AssetUrl = shaAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchTextAsset(assetUrl: String): String? {
        val conn = openSecureConnectionWithRedirects(
            initialUrl = assetUrl,
            accept = "text/plain, application/octet-stream",
            connectTimeoutMs = 8_000,
            readTimeoutMs = 10_000,
        )
        return try {
            val code = conn.responseCode
            if (code !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readText().take(4096)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openSecureConnectionWithRedirects(
        initialUrl: String,
        accept: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(6) {
            if (!isTrustedDownloadUrl(currentUrl)) {
                throw IOException("Host unduhan tidak diizinkan")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "Astral/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isBlank()) throw IOException("Redirect kosong")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IOException("Terlalu banyak redirect unduhan APK")
    }

    private fun isTrustedDownloadUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".github.com") ||
            host.endsWith(".githubusercontent.com")
    }

    private fun sanitizeFilename(raw: String): String {
        return raw.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
    }

    companion object {
        private const val TAG = "GitHubAppUpdater"
        private const val LATEST_RELEASE_API =
            "https://api.github.com/repos/FahriAdison/Astral/releases?per_page=15"
        const val ERROR_RETRY_INTERVAL_MS = 5L * 60L * 1000L
        const val NORMAL_CHECK_INTERVAL_MS = 4L * 60L * 60L * 1000L
        private val SHA256_HEX_REGEX = Regex("""\b([A-Fa-f0-9]{64})\b""")
        private val BODY_SHA256_REGEX = Regex(
            """SHA-256\s*\(\s*APK\s*\)\s*:\s*`?([A-Fa-f0-9]{64})`?""",
            RegexOption.IGNORE_CASE,
        )

        internal fun isDownloadComplete(
            downloadedBytes: Long,
            expectedContentLength: Long,
        ): Boolean {
            if (downloadedBytes <= 0L) return false
            if (expectedContentLength > 0L && downloadedBytes != expectedContentLength) return false
            return true
        }

        internal fun parseSha256AssetText(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val match = SHA256_HEX_REGEX.find(trimmed) ?: return null
            return match.groupValues[1].lowercase(Locale.US)
        }

        internal fun extractExpectedSha256FromBody(body: String?): String? {
            if (body.isNullOrBlank()) return null
            val match = BODY_SHA256_REGEX.find(body) ?: return null
            return match.groupValues[1].lowercase(Locale.US)
        }

        internal fun resolveExpectedSha256(
            shaAssetText: String?,
            releaseBody: String?,
        ): String? = parseSha256AssetText(shaAssetText) ?: extractExpectedSha256FromBody(releaseBody)

        internal fun verifyChecksumOrFailOpen(
            actualSha: String,
            expectedSha: String?,
        ): Boolean {
            if (expectedSha == null) return true
            return actualSha.equals(expectedSha, ignoreCase = true)
        }

        internal fun verifyChecksumWithPolicy(
            actualSha: String,
            expectedSha: String?,
            shaAssetDeclared: Boolean,
            shaAssetParsed: Boolean,
        ): Boolean {
            if (shaAssetDeclared && !shaAssetParsed) return false
            return verifyChecksumOrFailOpen(actualSha, expectedSha)
        }

        fun nextAutoCheckDelayMs(status: AppUpdateStatus): Long =
            if (status == AppUpdateStatus.ERROR) ERROR_RETRY_INTERVAL_MS else NORMAL_CHECK_INTERVAL_MS

        fun isRemoteVersionNewer(remoteVersion: String, currentVersion: String): Boolean {
            return compareSemVer(remoteVersion, currentVersion) > 0
        }

        internal fun compareSemVer(a: String, b: String): Int {
            val cleanA = a.trim().removePrefix("v").removePrefix("V")
            val cleanB = b.trim().removePrefix("v").removePrefix("V")
            val noBuildA = cleanA.substringBefore('+')
            val noBuildB = cleanB.substringBefore('+')
            val coreStrA = noBuildA.substringBefore('-')
            val coreStrB = noBuildB.substringBefore('-')
            val preStrA = if ('-' in noBuildA) noBuildA.substringAfter('-').takeIf { it.isNotEmpty() } else null
            val preStrB = if ('-' in noBuildB) noBuildB.substringAfter('-').takeIf { it.isNotEmpty() } else null

            val segsA = coreStrA.split('.')
            val segsB = coreStrB.split('.')
            val maxCore = maxOf(segsA.size, segsB.size)
            for (i in 0 until maxCore) {
                val sa = segsA.getOrElse(i) { "0" }.trim()
                val sb = segsB.getOrElse(i) { "0" }.trim()
                val na = parseNumericSegment(sa)
                val nb = parseNumericSegment(sb)
                val cmp = when {
                    na != null && nb != null -> na.compareTo(nb)
                    na != null -> 1
                    nb != null -> -1
                    else -> sa.compareTo(sb)
                }
                if (cmp != 0) return cmp
            }

            if (preStrA == null && preStrB == null) return 0
            if (preStrA == null) return 1
            if (preStrB == null) return -1

            val idsA = preStrA.split('.')
            val idsB = preStrB.split('.')
            val minPre = minOf(idsA.size, idsB.size)
            for (i in 0 until minPre) {
                val idA = idsA[i]
                val idB = idsB[i]
                val numA = parseNumericSegment(idA)
                val numB = parseNumericSegment(idB)
                val cmp = when {
                    numA != null && numB != null -> numA.compareTo(numB)
                    // Per SemVer 2.0.0 section 11.4.3, numeric identifiers sort lower than non-numeric.
                    numA != null -> -1
                    numB != null -> 1
                    else -> idA.compareTo(idB)
                }
                if (cmp != 0) return cmp
            }
            return idsA.size.compareTo(idsB.size)
        }

        private fun parseNumericSegment(token: String) =
            if (token.isNotEmpty() && token.all { it in '0'..'9' }) {
                token.toBigIntegerOrNull()
            } else {
                null
            }
    }
}
