package com.kruaai.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.kruaai.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class KruaReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val isUpdateAvailable: Boolean
)

sealed class UpdateCheckResult {
    data class Available(val release: KruaReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Token-free direct OTA Updater via Public GitHub Releases (oatzilla/KruaAI).
 * Users can tap "อัปเดตทันที" in-app with zero token setup.
 */
object KruaGitHubUpdater {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = BuildConfig.GITHUB_REPO
        val url = "https://api.github.com/repos/$repo/releases/latest"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "KruaAI-Android/${BuildConfig.VERSION_NAME}")
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub ตอบกลับ HTTP ${resp.code}")
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val tag = json.optString("tag_name", "")
                val cleanVer = tag.removePrefix("v").removePrefix("V").trim()
                val title = json.optString("name", tag).ifBlank { "KruaAI $tag" }
                val body = json.optString("body", "อัปเดตฟีเจอร์ใหม่และปรับปรุงประสิทธิภาพ")
                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                var apkName = "KruaAI-$cleanVer.apk"
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            apkName = name
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                if (cleanVer.isBlank() || apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
                val newer = isNewerVersion(BuildConfig.VERSION_NAME, cleanVer)
                if (newer) {
                    UpdateCheckResult.Available(
                        KruaReleaseInfo(
                            tagName = tag,
                            versionName = cleanVer,
                            title = title,
                            changelog = body,
                            apkUrl = apkUrl,
                            apkFileName = apkName,
                            apkSizeBytes = apkSize,
                            isUpdateAvailable = true
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("เชื่อมต่อ GitHub ไม่ได้: ${e.message ?: "ตรวจสอบอินเทอร์เน็ต"}")
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: KruaReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val outFile = File(dir, release.apkFileName)

            val req = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", "KruaAI-Android/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("ดาวน์โหลดไม่สำเร็จ (HTTP ${resp.code})")
                val body = resp.body ?: error("ไฟล์ APK ว่างเปล่า")
                val total = if (body.contentLength() > 0) body.contentLength() else release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            onProgress(1f)
            outFile
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    fun isNewerVersion(current: String, latest: String): Boolean {
        val curParts = current.removePrefix("v").split(".", "-", "+").mapNotNull { it.toIntOrNull() }
        val latParts = latest.removePrefix("v").split(".", "-", "+").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(curParts.size, latParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val l = latParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
