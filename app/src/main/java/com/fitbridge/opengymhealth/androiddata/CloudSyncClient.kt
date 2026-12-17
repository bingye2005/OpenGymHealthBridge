package com.fitbridge.opengymhealth.androiddata

import com.fitbridge.opengymhealth.data.InputSanitizer
import com.fitbridge.opengymhealth.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class CloudSyncResult(
    val syncedAtIso: String,
    val bytes: Int
)

class CloudSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun uploadSnapshot(
        settings: AppSettings,
        payloadJson: String
    ): Result<CloudSyncResult> = withContext(Dispatchers.IO) {
        val baseUrl = InputSanitizer.sanitizeUrl(settings.syncUrl)
        val token = InputSanitizer.sanitizeSyncToken(settings.syncToken)
        if (baseUrl.isEmpty() || token.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("请先在设置中填写云同步地址和密钥 Token"))
        }
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("云同步地址必须以 https:// 或 http:// 开头"))
        }

        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/sync")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("User-Agent", "OpenGymHealthBridge/1.2.1")
                .post(payloadJson.toRequestBody(jsonMedia))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(raw).optString("error", "") }.getOrDefault("")
                    throw IOException("云同步失败 HTTP ${resp.code}${if (msg.isNotBlank()) ": $msg" else ""}")
                }
                val obj = JSONObject(raw)
                CloudSyncResult(
                    syncedAtIso = obj.optString("syncedAtIso", ""),
                    bytes = obj.optInt("bytes", payloadJson.length)
                )
            }
        }
    }

    suspend fun testConnection(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = InputSanitizer.sanitizeUrl(settings.syncUrl)
        val token = InputSanitizer.sanitizeSyncToken(settings.syncToken)
        if (baseUrl.isEmpty()) return@withContext Result.failure(IllegalStateException("云同步地址不能为空"))
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("云同步地址必须以 https:// 或 http:// 开头"))
        }

        runCatching {
            val healthReq = Request.Builder()
                .url("$baseUrl/health")
                .addHeader("User-Agent", "OpenGymHealthBridge/1.2.1")
                .get()
                .build()
            client.newCall(healthReq).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("健康检查失败 HTTP ${resp.code}")
            }

            if (token.isEmpty()) {
                return@runCatching "服务器连通正常（尚未填写密钥 Token）"
            }

            val metaReq = Request.Builder()
                .url("$baseUrl/latest/meta")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("User-Agent", "OpenGymHealthBridge/1.2.1")
                .get()
                .build()
            client.newCall(metaReq).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        "密钥验证通过！云端最新同步：${obj.optString("syncedAtIso", "未知")}"
                    }
                    404 -> "密钥验证通过！云端尚无数据，刷新一次即可自动上传。"
                    401 -> throw IOException("密钥 Token 错误 (401)")
                    else -> throw IOException("校验返回 HTTP ${resp.code}")
                }
            }
        }
    }
}
