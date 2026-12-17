package com.fitbridge.opengymhealth.androiddata

import com.fitbridge.opengymhealth.data.InputSanitizer
import com.fitbridge.opengymhealth.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generateAnalysis(
        settings: AppSettings,
        systemInstruction: String,
        userPrompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = InputSanitizer.sanitizeHeaderSecret(settings.apiKey)
        if (key.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("请先在「设置」中填写 Gemini API Key，或点击下方「复制提示词」免 Key 发送给 Gemini。")
            )
        }
        val baseUrl = normalizeBaseUrl(settings.baseUrl)
        val model = settings.model.trim().ifBlank { "gemini-4-hydrogen" }.removePrefix("models/")
        val url = "$baseUrl/v1beta/models/$model:generateContent"

        val bodyJson = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.35)
                    .put("maxOutputTokens", 4096)
            )
        }

        runCatching {
            val req = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", key)
                .addHeader("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(formatApiError(resp.code, raw, model))
                }
                val root = JSONObject(raw)
                val candidates = root.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason", "")
                    throw IllegalStateException("Gemini 未返回内容${if (!blockReason.isNullOrBlank()) "（原因：$blockReason）" else ""}")
                }
                val parts = candidates.getJSONObject(0)
                    .optJSONObject("content")
                    ?.optJSONArray("parts")
                val textBuilder = StringBuilder()
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text", "") ?: ""
                        if (t.isNotEmpty()) textBuilder.append(t)
                    }
                }
                val result = textBuilder.toString().trim()
                if (result.isEmpty()) throw IllegalStateException("Gemini 返回空文本")
                result
            }
        }.recoverCatching { err ->
            if (err is IOException && err.message?.startsWith("HTTP") != true) {
                throw IOException("网络连接失败：${err.message}。若在国内网络环境，请检查代理或在「设置」中填入可连通的 Gemini 中转 Base URL。", err)
            }
            throw err
        }
    }

    suspend fun listAvailableModels(settings: AppSettings): Result<List<String>> = withContext(Dispatchers.IO) {
        val key = InputSanitizer.sanitizeHeaderSecret(settings.apiKey)
        if (key.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("请先填写 Gemini API Key"))
        }
        val baseUrl = normalizeBaseUrl(settings.baseUrl)

        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/v1beta/models?pageSize=100")
                .addHeader("x-goog-api-key", key)
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(formatApiError(resp.code, raw, "models"))
                }
                val arr = JSONObject(raw).optJSONArray("models") ?: JSONArray()
                val out = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val name = m.optString("name", "").removePrefix("models/")
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var supportsGen = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") supportsGen = true
                        }
                    }
                    if (supportsGen && name.startsWith("gemini")) {
                        out.add(name)
                    }
                }
                out.distinct().sortedDescending()
            }
        }
    }

    private fun normalizeBaseUrl(raw: String): String {
        val cleaned = InputSanitizer.sanitizeUrl(raw, "https://generativelanguage.googleapis.com")
        return cleaned.removeSuffix("/v1beta")
    }

    private fun formatApiError(code: Int, body: String, model: String): String {
        val detail = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message", "") ?: ""
        }.getOrDefault("")
        val hint = when (code) {
            400 -> "请求参数或模型名 ($model) 无效"
            401, 403 -> "API Key 无效或无权访问"
            404 -> "模型 $model 不存在，可在设置里点击「测试并拉取可用模型」"
            429 -> "请求频率或配额超限，请稍后重试"
            else -> "接口返回错误"
        }
        return "HTTP $code ($hint)${if (detail.isNotBlank()) ": $detail" else ""}"
    }
}
