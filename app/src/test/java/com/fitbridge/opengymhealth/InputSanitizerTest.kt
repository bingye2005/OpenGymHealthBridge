package com.fitbridge.opengymhealth

import com.fitbridge.opengymhealth.data.InputSanitizer
import org.junit.Assert.assertEquals
import org.junit.Test

class InputSanitizerTest {

    @Test
    fun `sanitizeSyncToken extracts 64-hex token from pasted multiline Chinese text`() {
        val dirty = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90\n\n  \n\n手机端 30 秒配置："
        assertEquals(
            "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
            InputSanitizer.sanitizeSyncToken(dirty)
        )
    }

    @Test
    fun `sanitizeSyncToken extracts 64-hex token surrounded by adjacent Chinese characters`() {
        val dirty = "密钥：a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90手机端30秒"
        assertEquals(
            "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
            InputSanitizer.sanitizeSyncToken(dirty)
        )
    }

    @Test
    fun `sanitizeSyncToken preserves custom ASCII token`() {
        assertEquals("my-token_123", InputSanitizer.sanitizeSyncToken("my-token_123"))
    }

    @Test
    fun `sanitizeSyncToken returns empty string for pure Chinese text`() {
        assertEquals("", InputSanitizer.sanitizeSyncToken("手机端 30 秒配置："))
    }

    @Test
    fun `sanitizeUrl removes whitespace trailing slash and extra lines`() {
        assertEquals(
            "https://sync.example.com",
            InputSanitizer.sanitizeUrl(" https://sync.example.com/\n其他文字 ", "")
        )
    }
}
