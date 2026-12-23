package com.openmusicguessr.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
