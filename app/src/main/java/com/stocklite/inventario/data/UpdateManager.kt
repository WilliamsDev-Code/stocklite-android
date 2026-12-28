package com.stocklite.inventario.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.stocklite.inventario.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class ReleaseInfo(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object UpdateManager {

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private val REPO_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    /**
     * Normalizes inputs such as:
     * - "usuario/stocklite"
     * - "https://github.com/usuario/stocklite"
     * - "github.com/usuario/stocklite.git"
     * into "usuario/stocklite", or returns null if invalid.
     */
    fun normalizeRepo(raw: String): String? {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return null

        cleaned = cleaned
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")

        val parts = cleaned.split("/").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val candidate = "${parts[0]}/${parts[1]}"
        return if (REPO_REGEX.matches(candidate)) candidate else null
    }

    fun cleanVersion(tag: String): String {
        return tag.trim().removePrefix("v").removePrefix("V").trim()
    }

    /**
     * Compares semantic versions numerically (e.g. "1.10.0" > "1.2.0", "v1.0.1" > "1.0.0").
     */
    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersion)
        if (remoteParts.isEmpty()) return false

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val main = cleanVersion(raw).substringBefore('-').substringBefore('+')
        if (main.isBlank()) return emptyList()
        return main.split('.').mapNotNull { it.trim().toIntOrNull() }
    }

    fun parseReleaseJson(jsonText: String): ReleaseInfo {
        val root = JSONObject(jsonText)
        val tag = root.optString("tag_name", "").trim()
        val version = cleanVersion(tag)
        val title = root.optString("name", "").trim().ifEmpty { "Versión $version" }
        val notes = root.optString("body", "").trim()
        val htmlUrl = root.optString("html_url", "").trim()

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L

        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkName = name
                    apkUrl = asset.optString("browser_download_url", "").ifBlank { null }
                    apkSize = asset.optLong("size", 0L)
                    break
                }
            }
        }

        return ReleaseInfo(
            tagName = tag,
            version = version,
            title = title,
            notes = notes,
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize
        )
    }

    fun checkLatestRelease(
        rawRepo: String,
        currentVersion: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult {
        val repo = normalizeRepo(rawRepo)
            ?: return UpdateCheckResult.Error("Formato inválido. Usa usuario/repositorio.")

        val url = URL("https://api.github.com/repos/$repo/releases/latest")
        var conn: HttpURLConnection? = null
        return try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "StockLite-Android/$currentVersion")
            }

            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val release = parseReleaseJson(body)
                    if (release.version.isEmpty()) {
                        UpdateCheckResult.Error("El release en GitHub no tiene una etiqueta de versión válida.")
                    } else if (isNewerVersion(release.version, currentVersion)) {
                        UpdateCheckResult.UpdateAvailable(release)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersion)
                    }
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    UpdateCheckResult.Error("No se encontró ningún Release publicado en $repo.")
                }
                HttpURLConnection.HTTP_FORBIDDEN -> {
                    UpdateCheckResult.Error("Límite de consultas de GitHub alcanzado. Intenta en unos minutos.")
                }
                else -> {
                    UpdateCheckResult.Error("Error al consultar GitHub (HTTP $code).")
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Sin conexión o error de red: ${e.message ?: "revisa tu internet"}")
        } catch (e: Exception) {
            UpdateCheckResult.Error("No se pudo comprobar actualizaciones: ${e.message ?: "error inesperado"}")
        } finally {
            conn?.disconnect()
        }
    }

    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean
    ): File {
        val downloadUrl = release.apkDownloadUrl
            ?: throw IOException("Este release no incluye un archivo .apk.")

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean previous APKs to keep storage footprint tiny
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeFileName = (release.apkFileName ?: "StockLite-${release.version}.apk")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeFileName)

        var currentUrl = downloadUrl
        var redirects = 0
        var conn: HttpURLConnection? = null

        try {
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "StockLite-Android/${BuildConfig.VERSION_NAME}")
                }
                val status = conn.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("Redirección sin destino.")
                    conn.disconnect()
                    currentUrl = location
                    if (++redirects > 5) throw IOException("Demasiadas redirecciones.")
                    continue
                }
                if (status != HttpURLConnection.HTTP_OK) {
                    throw IOException("Error al descargar APK (HTTP $status).")
                }
                break
            }

            val total = conn!!.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            targetFile.delete()
                            throw IOException("Descarga cancelada")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                    output.flush()
                }
            }
            return targetFile
        } catch (e: Exception) {
            targetFile.delete()
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
    }
}
