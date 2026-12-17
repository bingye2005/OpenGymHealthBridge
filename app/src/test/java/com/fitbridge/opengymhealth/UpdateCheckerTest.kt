package com.fitbridge.opengymhealth

import com.fitbridge.opengymhealth.data.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `isNewerVersion handles semver multi-digit and prerelease comparisons`() {
        assertTrue(UpdateChecker.isNewerVersion("v1.3.0", "1.2.1"))
        assertTrue(UpdateChecker.isNewerVersion("v1.10.0", "1.2.1"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "v1.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("v1.2.1", "1.2.1"))
        assertFalse(UpdateChecker.isNewerVersion("v1.2.0", "1.2.1"))
        assertTrue(UpdateChecker.isNewerVersion("v1.3.0", "1.3.0-beta"))
        assertFalse(UpdateChecker.isNewerVersion("v1.3.0-beta", "1.3.0"))
    }

    @Test
    fun `parseLatestReleaseJson prefers public apk ignores drafts and non-newer tags`() {
        val releaseJson = """
            {
              "tag_name": "v1.4.0",
              "name": "v1.4.0 - 新版本",
              "body": "- 新增自动更新\n- 修复若干问题",
              "html_url": "https://github.com/bingye2005/OpenGymHealthBridge/releases/tag/v1.4.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-18T10:00:00Z",
              "assets": [
                {
                  "name": "OpenGymHealthBridge-v1.4.0-debug.apk",
                  "size": 10000000,
                  "browser_download_url": "https://example.com/debug.apk"
                },
                {
                  "name": "OpenGymHealthBridge-v1.4.0-public.apk",
                  "size": 68896058,
                  "browser_download_url": "https://example.com/public.apk"
                }
              ]
            }
        """.trimIndent()

        val info = UpdateChecker.parseLatestReleaseJson(releaseJson, "1.3.0")
        assertNotNull(info)
        assertEquals("v1.4.0", info!!.tagName)
        assertEquals("1.4.0", info.versionName)
        assertEquals("OpenGymHealthBridge-v1.4.0-public.apk", info.assetName)
        assertEquals("https://example.com/public.apk", info.downloadUrl)
        assertEquals(68896058L, info.assetSizeBytes)

        // Same version -> null
        assertNull(UpdateChecker.parseLatestReleaseJson(releaseJson, "1.4.0"))

        // Draft or prerelease -> null
        assertNull(UpdateChecker.parseLatestReleaseJson(releaseJson.replace("\"draft\": false", "\"draft\": true"), "1.3.0"))
        assertNull(UpdateChecker.parseLatestReleaseJson(releaseJson.replace("\"prerelease\": false", "\"prerelease\": true"), "1.3.0"))
    }

    @Test
    fun `buildDownloadUrl handles empty and dirty mirror prefixes cleanly`() {
        val raw = "https://github.com/bingye2005/OpenGymHealthBridge/releases/download/v1.4.0/app.apk"
        assertEquals(raw, UpdateChecker.buildDownloadUrl(raw, ""))
        assertEquals(
            "https://ghproxy.example.com/$raw",
            UpdateChecker.buildDownloadUrl(raw, " https://ghproxy.example.com/\n额外中文说明 ")
        )
    }
}
