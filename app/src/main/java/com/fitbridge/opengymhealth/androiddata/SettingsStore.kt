package com.fitbridge.opengymhealth.androiddata

import android.content.Context
import com.fitbridge.opengymhealth.data.InputSanitizer
import com.fitbridge.opengymhealth.model.AppSettings
import com.fitbridge.opengymhealth.model.SavedAiReport
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("opengym_health_bridge_prefs", Context.MODE_PRIVATE)
    private val reportsFile = File(context.filesDir, "ai_reports.json")

    fun loadSettings(): AppSettings {
        val rawApiKey = prefs.getString("api_key", "") ?: ""
        val rawBaseUrl = prefs.getString("base_url", "https://generativelanguage.googleapis.com")
            ?: "https://generativelanguage.googleapis.com"
        val rawSyncUrl = prefs.getString("sync_url", "") ?: ""
        val rawSyncToken = prefs.getString("sync_token", "") ?: ""
        val rawMirrorPrefix = prefs.getString("update_mirror_prefix", "") ?: ""

        val cleanApiKey = InputSanitizer.sanitizeHeaderSecret(rawApiKey)
        val cleanBaseUrl = InputSanitizer.sanitizeUrl(rawBaseUrl, "https://generativelanguage.googleapis.com")
        val cleanSyncUrl = InputSanitizer.sanitizeUrl(rawSyncUrl, "")
        val cleanSyncToken = InputSanitizer.sanitizeSyncToken(rawSyncToken)
        val cleanMirrorPrefix = InputSanitizer.sanitizeUrl(rawMirrorPrefix, "")

        if (cleanApiKey != rawApiKey ||
            cleanBaseUrl != rawBaseUrl ||
            cleanSyncUrl != rawSyncUrl ||
            cleanSyncToken != rawSyncToken ||
            cleanMirrorPrefix != rawMirrorPrefix
        ) {
            prefs.edit()
                .putString("api_key", cleanApiKey)
                .putString("base_url", cleanBaseUrl)
                .putString("sync_url", cleanSyncUrl)
                .putString("sync_token", cleanSyncToken)
                .putString("update_mirror_prefix", cleanMirrorPrefix)
                .apply()
        }

        return AppSettings(
            apiKey = cleanApiKey,
            baseUrl = cleanBaseUrl,
            model = prefs.getString("model", "gemini-4-hydrogen") ?: "gemini-4-hydrogen",
            maxHr = prefs.getInt("max_hr", 192),
            age = prefs.getInt("age", 25),
            weightUnit = prefs.getString("weight_unit", "kg") ?: "kg",
            openGymFolderUri = prefs.getString("opengym_folder_uri", "") ?: "",
            openGymFolderLabel = prefs.getString("opengym_folder_label", "") ?: "",
            openGymFileUri = prefs.getString("opengym_file_uri", "") ?: "",
            openGymFileLabel = prefs.getString("opengym_file_label", "") ?: "",
            demoMode = prefs.getBoolean("demo_mode", false),
            syncUrl = cleanSyncUrl,
            syncToken = cleanSyncToken,
            autoSyncOnRefresh = prefs.getBoolean("auto_sync_on_refresh", true),
            autoCheckUpdates = prefs.getBoolean("auto_check_updates", true),
            ignoredUpdateTag = prefs.getString("ignored_update_tag", "") ?: "",
            updateMirrorPrefix = cleanMirrorPrefix
        )
    }

    fun saveSettings(s: AppSettings) {
        val cleanApiKey = InputSanitizer.sanitizeHeaderSecret(s.apiKey)
        val cleanBaseUrl = InputSanitizer.sanitizeUrl(s.baseUrl, "https://generativelanguage.googleapis.com")
        val cleanSyncUrl = InputSanitizer.sanitizeUrl(s.syncUrl, "")
        val cleanSyncToken = InputSanitizer.sanitizeSyncToken(s.syncToken)
        val cleanMirrorPrefix = InputSanitizer.sanitizeUrl(s.updateMirrorPrefix, "")

        prefs.edit()
            .putString("api_key", cleanApiKey)
            .putString("base_url", cleanBaseUrl)
            .putString("model", s.model)
            .putInt("max_hr", s.maxHr)
            .putInt("age", s.age)
            .putString("weight_unit", s.weightUnit)
            .putString("opengym_folder_uri", s.openGymFolderUri)
            .putString("opengym_folder_label", s.openGymFolderLabel)
            .putString("opengym_file_uri", s.openGymFileUri)
            .putString("opengym_file_label", s.openGymFileLabel)
            .putBoolean("demo_mode", s.demoMode)
            .putString("sync_url", cleanSyncUrl)
            .putString("sync_token", cleanSyncToken)
            .putBoolean("auto_sync_on_refresh", s.autoSyncOnRefresh)
            .putBoolean("auto_check_updates", s.autoCheckUpdates)
            .putString("ignored_update_tag", s.ignoredUpdateTag.trim())
            .putString("update_mirror_prefix", cleanMirrorPrefix)
            .apply()
    }

    fun getLastUpdateCheckMs(): Long = prefs.getLong("last_update_check_ms", 0L)

    fun setLastUpdateCheckMs(ms: Long) {
        prefs.edit().putLong("last_update_check_ms", ms).apply()
    }

    fun loadReports(): List<SavedAiReport> {
        if (!reportsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(reportsFile.readText(StandardCharsets.UTF_8))
            val out = ArrayList<SavedAiReport>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    SavedAiReport(
                        id = o.optString("id"),
                        createdAtMs = o.optLong("createdAtMs"),
                        presetTitle = o.optString("presetTitle"),
                        rangeDays = o.optInt("rangeDays", 14),
                        model = o.optString("model"),
                        customQuestion = o.optString("customQuestion"),
                        markdownContent = o.optString("markdownContent")
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveReports(reports: List<SavedAiReport>) {
        val arr = JSONArray()
        reports.take(30).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("createdAtMs", r.createdAtMs)
                    put("presetTitle", r.presetTitle)
                    put("rangeDays", r.rangeDays)
                    put("model", r.model)
                    put("customQuestion", r.customQuestion)
                    put("markdownContent", r.markdownContent)
                }
            )
        }
        runCatching {
            reportsFile.writeText(arr.toString(), StandardCharsets.UTF_8)
        }
    }
}
