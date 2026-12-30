package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

enum class ModUrlKind {
    DIRECT_ARCHIVE,
    GITHUB_REPO
}

data class ResolvedModUrl(
    val kind: ModUrlKind,
    val normalizedUrl: String,
    val githubOwner: String = "",
    val githubRepo: String = "",
    val githubRef: String = ""
)

data class UrlInstallResult(
    val resolvedDownloadUrl: String,
    val bytesDownloaded: Long,
    val installedManifests: List<ModManifest>
)

object ModUrlDownloader {
    private const val USER_AGENT = "PvZ-Mod-Launcher/1.5 (Android; SMAPI)"
    private const val MAX_REDIRECTS = 5
    const val DEFAULT_MAX_BYTES: Long = 64L * 1024L * 1024L // 64 MB

    /**
     * Validates and classifies a user-provided mod URL:
     * - Direct .pvzmod / .zip links (https:// or http://)
     * - GitHub blob URLs -> rewritten to raw.githubusercontent.com
     * - GitHub repo / releases URLs -> resolved via Releases API or zipball
     */
    fun classifyUrl(rawInput: String): Result<ResolvedModUrl> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Lütfen geçerli bir URL veya GitHub bağlantısı gir."))
        }
        val candidate = if (!trimmed.contains("://") &&
            (trimmed.startsWith("github.com/", ignoreCase = true) || trimmed.startsWith("www.github.com/", ignoreCase = true))
        ) {
            "https://$trimmed"
        } else {
            trimmed
        }

        val uri = runCatching { URI(candidate) }.getOrElse {
            return Result.failure(IllegalArgumentException("Geçersiz URL biçimi: ${it.message}"))
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") {
            return Result.failure(IllegalArgumentException("Güvenlik nedeniyle yalnızca https:// veya http:// bağlantıları desteklenir."))
        }
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) {
            return Result.failure(IllegalArgumentException("URL'de sunucu adı (domain) eksik."))
        }

        if (host == "github.com" || host == "www.github.com") {
            val parts = uri.path.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                val owner = parts[0]
                val repo = parts[1].removeSuffix(".git")

                // Direct release download link: /owner/repo/releases/download/tag/file.pvzmod
                if (parts.size >= 6 && parts[2] == "releases" && parts[3] == "download") {
                    return Result.success(ResolvedModUrl(ModUrlKind.DIRECT_ARCHIVE, candidate))
                }
                // Archive download link: /owner/repo/archive/...
                if (parts.size >= 4 && parts[2] == "archive") {
                    return Result.success(ResolvedModUrl(ModUrlKind.DIRECT_ARCHIVE, candidate))
                }
                // Blob link to an archive file: /owner/repo/blob/main/path/mod.pvzmod
                if (parts.size >= 5 && parts[2] == "blob") {
                    val ref = parts[3]
                    val filePath = parts.drop(4).joinToString("/")
                    val rawUrl = "https://raw.githubusercontent.com/$owner/$repo/$ref/$filePath"
                    return Result.success(ResolvedModUrl(ModUrlKind.DIRECT_ARCHIVE, rawUrl))
                }
                // Repo root, /releases, /releases/latest, /tree/branch
                val branchRef = if (parts.size >= 4 && parts[2] == "tree") parts[3] else ""
                return Result.success(
                    ResolvedModUrl(
                        kind = ModUrlKind.GITHUB_REPO,
                        normalizedUrl = "https://github.com/$owner/$repo",
                        githubOwner = owner,
                        githubRepo = repo,
                        githubRef = branchRef
                    )
                )
            }
        }

        return Result.success(ResolvedModUrl(ModUrlKind.DIRECT_ARCHIVE, candidate))
    }

    /**
     * Picks the best downloadable mod archive URL from a GitHub Release JSON payload.
     * Preference order: .pvzmod asset -> .zip asset -> zipball_url.
     */
    fun pickBestReleaseAssetUrl(releaseJson: String): String? {
        val root = runCatching { Json.parseToJsonElement(releaseJson).jsonObject }.getOrNull() ?: return null
        val assets = root["assets"]?.jsonArray.orEmpty()
        var zipCandidate: String? = null
        for (item in assets) {
            val obj = runCatching { item.jsonObject }.getOrNull() ?: continue
            val name = obj["name"]?.jsonPrimitive?.content?.lowercase().orEmpty()
            val dlUrl = obj["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
            if (dlUrl.isBlank()) continue
            if (name.endsWith(".pvzmod")) return dlUrl
            if (name.endsWith(".zip") && zipCandidate == null) zipCandidate = dlUrl
        }
        if (zipCandidate != null) return zipCandidate
        return root["zipball_url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }

    fun downloadAndInstall(
        rawUrl: String,
        storage: ModStorageManager,
        tempDir: File,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        onStatus: (String) -> Unit = {}
    ): Result<UrlInstallResult> = runCatching {
        val resolved = classifyUrl(rawUrl).getOrThrow()
        val finalUrl = when (resolved.kind) {
            ModUrlKind.DIRECT_ARCHIVE -> resolved.normalizedUrl
            ModUrlKind.GITHUB_REPO -> resolveGitHubDownloadUrl(resolved, onStatus)
        }

        onStatus("Mod arşivi indiriliyor...")
        tempDir.mkdirs()
        val tmpFile = File.createTempFile("pvz_dl_", ".zip", tempDir)
        try {
            val bytes = downloadWithRedirects(finalUrl, tmpFile, maxBytes, onStatus)
            if (bytes < 4L || !hasZipMagic(tmpFile)) {
                throw IllegalStateException("İndirilen dosya geçerli bir .pvzmod veya .zip arşivi değil (bağlantıyı kontrol et).")
            }
            onStatus("Arşiv doğrulanıyor ve kuruluyor...")
            val installed = FileInputStream(tmpFile).use { fis ->
                storage.installModsFromZip(fis).getOrThrow()
            }
            UrlInstallResult(
                resolvedDownloadUrl = finalUrl,
                bytesDownloaded = bytes,
                installedManifests = installed
            )
        } finally {
            tmpFile.delete()
        }
    }

    private fun resolveGitHubDownloadUrl(resolved: ResolvedModUrl, onStatus: (String) -> Unit): String {
        val owner = resolved.githubOwner
        val repo = resolved.githubRepo
        if (resolved.githubRef.isNotBlank()) {
            return "https://codeload.github.com/$owner/$repo/zip/refs/heads/${resolved.githubRef}"
        }
        onStatus("GitHub son sürüm (Release) kontrol ediliyor...")
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val jsonText = runCatching { fetchText(apiUrl) }.getOrNull()
        if (!jsonText.isNullOrBlank()) {
            val picked = pickBestReleaseAssetUrl(jsonText)
            if (!picked.isNullOrBlank()) return picked
        }
        // Fallback: default branch zipball via GitHub API
        return "https://api.github.com/repos/$owner/$repo/zipball"
    }

    private fun fetchText(urlStr: String): String {
        val conn = openConnection(urlStr)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadWithRedirects(
        startUrl: String,
        destFile: File,
        maxBytes: Long,
        onStatus: (String) -> Unit
    ): Long {
        var currentUrl = startUrl
        var redirects = 0
        while (true) {
            val uri = URI(currentUrl)
            val scheme = uri.scheme?.lowercase().orEmpty()
            require(scheme == "https" || scheme == "http") { "Desteklenmeyen yönlendirme protokolü: $scheme" }

            val conn = openConnection(currentUrl)
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Yönlendirme hedefi eksik (HTTP $code)")
                    if (++redirects > MAX_REDIRECTS) {
                        throw IllegalStateException("Çok fazla yönlendirme (>$MAX_REDIRECTS)")
                    }
                    currentUrl = uri.resolve(loc).toString()
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("İndirme başarısız (HTTP $code)")
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > maxBytes) {
                    throw IllegalStateException("Dosya çok büyük (${contentLength / (1024 * 1024)} MB > ${maxBytes / (1024 * 1024)} MB)")
                }

                var total = 0L
                val buf = ByteArray(16384)
                var lastReportMb = -1L
                conn.inputStream.use { input ->
                    BufferedOutputStream(FileOutputStream(destFile)).use { bos ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IllegalStateException("İndirme boyut sınırını (${maxBytes / (1024 * 1024)} MB) aştı.")
                            }
                            bos.write(buf, 0, read)
                            val mb = total / (1024 * 1024)
                            if (mb != lastReportMb && total >= 256 * 1024) {
                                lastReportMb = mb
                                if (contentLength > 0) {
                                    val pct = ((total * 100) / contentLength).coerceIn(0, 100)
                                    onStatus("İndiriliyor... %$pct (${total / 1024} KB)")
                                } else {
                                    onStatus("İndiriliyor... ${total / 1024} KB")
                                }
                            }
                        }
                    }
                }
                return total
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun openConnection(urlStr: String): HttpURLConnection {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        return conn
    }

    private fun hasZipMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        val hdr = ByteArray(4)
        FileInputStream(file).use { fis ->
            if (fis.read(hdr) != 4) return false
        }
        return hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte() &&
            (hdr[2] == 0x03.toByte() || hdr[2] == 0x05.toByte() || hdr[2] == 0x07.toByte())
    }
}
