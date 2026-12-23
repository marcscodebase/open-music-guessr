package com.openmusicguessr.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ErrorSanitizerTest {

    @Test
    fun `redacts stream urls and credential query parameters`() {
        val raw = "Source error: https://media.example.com/Audio/1/stream?static=true&api_key=secret-token " +
            "t=abcdef s=012345 failed"
        val sanitized = ErrorSanitizer.sanitize(raw).orEmpty()
        assertFalse(sanitized.contains("secret-token"))
        assertFalse(sanitized.contains("abcdef"))
        assertFalse(sanitized.contains("https://media.example.com"))
        assertTrue(sanitized.contains("[stream]"))
        assertTrue(sanitized.contains("t=[redacted]"))
    }

    @Test
    fun `keeps short non sensitive errors`() {
        assertEquals("HTTP 404", ErrorSanitizer.sanitize("HTTP 404"))
        assertEquals(null, ErrorSanitizer.sanitize(null))
        assertEquals(null, ErrorSanitizer.sanitize("  "))
    }

    @Test
    fun `truncates very long errors`() {
        val sanitized = ErrorSanitizer.sanitize("x".repeat(1_000)).orEmpty()
        assertEquals(240, sanitized.length)
    }

    private fun assertTrue(value: Boolean) {
        org.junit.Assert.assertTrue(value)
    }
}
