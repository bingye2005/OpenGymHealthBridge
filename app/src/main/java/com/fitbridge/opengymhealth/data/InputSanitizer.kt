package com.fitbridge.opengymhealth.data

/**
 * Sanitizes pasted credentials and URLs so stray newlines, whitespace, or non-ASCII text
 * never enter SharedPreferences or OkHttp HTTP headers (which reject control/non-ASCII chars).
 */
object InputSanitizer {

    private val HEX_64_REGEX = Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{64}(?![0-9a-fA-F])")

    fun sanitizeSyncToken(raw: String): String {
        if (raw.isBlank()) return ""
        if (raw.any { it.code !in 0x21..0x7E }) {
            val hexMatch = HEX_64_REGEX.find(raw)?.value
            if (hexMatch != null) return hexMatch
        }
        return firstVisibleAsciiSegment(raw)
    }

    fun sanitizeHeaderSecret(raw: String): String {
        return firstVisibleAsciiSegment(raw)
    }

    fun sanitizeUrl(raw: String, defaultValue: String = ""): String {
        val cleaned = firstVisibleAsciiSegment(raw).trimEnd('/')
        return cleaned.ifBlank { defaultValue }
    }

    private fun firstVisibleAsciiSegment(raw: String): String {
        val firstLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        val firstToken = firstLine.split(Regex("\\s+")).firstOrNull().orEmpty()
        return firstToken.filter { it.code in 0x21..0x7E }
    }
}
