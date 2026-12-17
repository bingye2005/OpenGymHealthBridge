package com.fitbridge.opengymhealth.androiddata

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.fitbridge.opengymhealth.data.AppReleaseInfo
import com.fitbridge.opengymhealth.data.UpdateChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class AppUpdateManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkForUpdate(currentVersion: String): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(UpdateChecker.LATEST_RELEASE_API_URL)
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "OpenGymHealthBridge/$currentVersion")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                when {
                    resp.code == 404 -> null
                    resp.code == 403 || resp.code == 429 ->
                        throw IOException("GitHub 接口请求受限 (HTTP ${resp.code})，请稍后重试")
                    !resp.isSuccessful ->
                        throw IOException("检查更新失败 HTTP ${resp.code}")
                    else -> {
                        val raw = resp.body?.string().orEmpty()
                        if (raw.isBlank()) null
                        else UpdateChecker.parseLatestReleaseJson(raw, currentVersion)
                    }
                }
            }
        }
    }

    suspend fun downloadApk(
        release: AppReleaseInfo,
        mirrorPrefix: String = "",
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val targetUrl = UpdateChecker.buildDownloadUrl(release.downloadUrl, mirrorPrefix)
        if (targetUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("该版本暂未附带 APK 文件，请点击「浏览器打开」下载")
            )
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile && (old.name.endsWith(".apk") || old.name.endsWith(".tmp"))) {
                old.delete()
            }
        }

        val safeName = release.assetName
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "OpenGymHealthBridge-${release.versionName}.apk" }
        val tmpFile = File(updatesDir, "$safeName.tmp")
        val finalFile = File(updatesDir, safeName)

        try {
            val req = Request.Builder()
                .url(targetUrl)
                .addHeader("User-Agent", "OpenGymHealthBridge-Updater/${release.versionName}")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("下载安装包失败 HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IOException("下载响应体为空")
                val headerLen = body.contentLength()
                val totalBytes = when {
                    headerLen > 0L -> headerLen
                    release.assetSizeBytes > 0L -> release.assetSizeBytes
                    else -> 0L
                }

                var downloaded = 0L
                var lastNotifyMs = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n == -1) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs >= 120L) {
                                lastNotifyMs = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(downloaded, totalBytes)

                if (tmpFile.length() <= 1024L) {
                    throw IOException("安装包下载不完整（文件过小）")
                }
                if (headerLen > 0L && tmpFile.length() != headerLen) {
                    throw IOException("安装包下载未完成（${tmpFile.length()}/$headerLen 字节）")
                }
                if (!hasZipMagicHeader(tmpFile)) {
                    throw IOException("下载的文件不是有效 APK（可能被网络劫持或镜像返回错误页），请尝试切换镜像或浏览器下载")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            Result.success(finalFile)
        } catch (e: CancellationException) {
            tmpFile.delete()
            throw e
        } catch (t: Throwable) {
            tmpFile.delete()
            Result.failure(t)
        }
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        if (file.length() < 4L) return false
        return runCatching {
            val magic = ByteArray(4)
            FileInputStream(file).use { it.read(magic) == 4 } &&
                magic[0] == 0x50.toByte() &&
                magic[1] == 0x4B.toByte() &&
                magic[2] == 0x03.toByte() &&
                magic[3] == 0x04.toByte()
        }.getOrDefault(false)
    }
}
