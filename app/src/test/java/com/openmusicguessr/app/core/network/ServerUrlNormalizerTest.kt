package com.openmusicguessr.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlNormalizerTest {

    @Test
    fun `adds https and strips trailing slashes`() {
        assertEquals("https://media.example.com", ServerUrlNormalizer.normalize(" media.example.com/ "))
        assertEquals("https://media.example.com/jellyfin", ServerUrlNormalizer.normalize("https://media.example.com/jellyfin/"))
    }

    @Test
    fun `preserves explicit http for lan servers`() {
        assertEquals("http://192.168.178.20:8096", ServerUrlNormalizer.normalize("http://192.168.178.20:8096/"))
    }

    @Test
    fun `rejects empty and non-http urls`() {
        assertNull(ServerUrlNormalizer.normalize(""))
        assertNull(ServerUrlNormalizer.normalize("   "))
        assertNull(ServerUrlNormalizer.normalize("ftp://example.com"))
        assertNull(ServerUrlNormalizer.normalize("https://"))
    }

    @Test
    fun `joins paths without duplicate slashes`() {
        assertEquals(
            "https://example.com/System/Info/Public",
            ServerUrlNormalizer.join("https://example.com/", "/System/Info/Public"),
        )
    }

    @Test
    fun `candidates probe https before http when no scheme is given`() {
        assertEquals(
            listOf("https://192.168.178.20:8096", "http://192.168.178.20:8096"),
            ServerUrlNormalizer.candidates("192.168.178.20:8096/"),
        )
    }

    @Test
    fun `candidates keep an explicit scheme and reject invalid input`() {
        assertEquals(
            listOf("http://media.example.com/jellyfin"),
            ServerUrlNormalizer.candidates("http://media.example.com/jellyfin"),
        )
        assertTrue(ServerUrlNormalizer.candidates("").isEmpty())
        assertTrue(ServerUrlNormalizer.candidates("ftp://example.com").isEmpty())
    }

    @Test
    fun `detects explicit schemes`() {
        assertTrue(ServerUrlNormalizer.hasExplicitScheme("https://example.com"))
        assertTrue(ServerUrlNormalizer.hasExplicitScheme(" http://example.com"))
        assertFalse(ServerUrlNormalizer.hasExplicitScheme("example.com:8096"))
    }
}
