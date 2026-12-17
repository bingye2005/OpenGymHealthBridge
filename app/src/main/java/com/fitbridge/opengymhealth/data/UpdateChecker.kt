package com.fitbridge.opengymhealth.data

import org.json.JSONObject

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSizeBytes: Long,
    val publishedAtIso: String
)

object UpdateChecker {

    const val GITHUB_OWNER = "bingye2005"
    const val GITHUB_REPO = "OpenGymHealthBridge"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val rClean = normalizeVersion(remoteTag)
        val cClean = normalizeVersion(currentVersion)
        if (rClean.isBlank() || cClean.isBlank()) return false

        val rParts = parseVersionParts(rClean)
        val cParts = parseVersionParts(cClean)
        val maxLen = maxOf(rParts.numbers.size, cParts.numbers.size)
        for (i in 0 until maxLen) {
            val rv = rParts.numbers.getOrElse(i) { 0 }
            val cv = cParts.numbers.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return !rParts.isPrerelease && cParts.isPrerelease
    }

    fun parseLatestReleaseJson(json: String, currentVersion: String): AppReleaseInfo? {
        val root = JSONObject(json)
        if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
            return null
        }
        val tag = root.optString("tag_name", "").trim()
        if (tag.isEmpty() || !isNewerVersion(tag, currentVersion)) {
            return null
        }

        var fallbackAsset: JSONObject? = null
        var preferredAsset: JSONObject? = null
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "").trim()
                val url = asset.optString("browser_download_url", "").trim()
                if (url.isEmpty()) continue
                if (name.endsWith("-public.apk", ignoreCase = true)) {
                    preferredAsset = asset
                    break
                } else if (fallbackAsset == null && name.endsWith(".apk", ignoreCase = true)) {
                    fallbackAsset = asset
                }
            }
        }
        val chosen = preferredAsset ?: fallbackAsset

        return AppReleaseInfo(
            tagName = tag,
            versionName = normalizeVersion(tag),
            title = root.optString("name", "").trim().ifBlank { tag },
            releaseNotes = root.optString("body", "").trim(),
            htmlUrl = root.optString("html_url", "").trim().ifBlank { RELEASES_PAGE_URL },
            assetName = chosen?.optString("name", "")?.trim().orEmpty(),
            downloadUrl = chosen?.optString("browser_download_url", "")?.trim().orEmpty(),
            assetSizeBytes = chosen?.optLong("size", 0L)?.coerceAtLeast(0L) ?: 0L,
            publishedAtIso = root.optString("published_at", "").trim()
        )
    }

    fun buildDownloadUrl(rawUrl: String, mirrorPrefix: String): String {
        val url = rawUrl.trim()
        if (url.isEmpty()) return ""
        val prefix = InputSanitizer.sanitizeUrl(mirrorPrefix)
        return if (prefix.startsWith("http://") || prefix.startsWith("https://")) {
            "$prefix/$url"
        } else {
            url
        }
    }

    private data class VersionParts(val numbers: List<Int>, val isPrerelease: Boolean)

    private fun parseVersionParts(cleanVersion: String): VersionParts {
        val buildFree = cleanVersion.substringBefore('+')
        val hasPre = buildFree.contains('-')
        val core = buildFree.substringBefore('-')
        val nums = core.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
        return VersionParts(nums, hasPre)
    }
}
