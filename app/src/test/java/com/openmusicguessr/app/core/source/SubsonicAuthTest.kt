package com.openmusicguessr.app.core.source

import com.openmusicguessr.app.core.source.navidrome.SubsonicAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicAuthTest {

    @Test
    fun `md5 hex matches known vector`() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", SubsonicAuth.md5Hex("abc"))
    }

    @Test
    fun `token is md5 of password plus salt`() {
        val credentials = SubsonicAuth.create("marc", "secret", salt = "0123456789abcdef")
        assertEquals("0123456789abcdef", credentials.salt)
        assertEquals(SubsonicAuth.md5Hex("secret0123456789abcdef"), credentials.token)
        assertEquals(32, credentials.token.length)
    }

    @Test
    fun `salt is 16 lowercase hex characters and random`() {
        val first = SubsonicAuth.generateSalt()
        val second = SubsonicAuth.generateSalt()
        assertTrue(first.matches(Regex("[0-9a-f]{16}")))
        assertNotEquals(first, second)
    }

    @Test
    fun `auth params contain required subsonic fields`() {
        val params = SubsonicAuth.authParams(
            SubsonicAuth.create("marc", "secret", salt = "abcdef0123456789"),
        )
        assertEquals("marc", params["u"])
        assertEquals("1.16.1", params["v"])
        assertEquals("OpenMusicGuessr", params["c"])
        assertEquals("json", params["f"])
        assertEquals("abcdef0123456789", params["s"])
        assertEquals(SubsonicAuth.md5Hex("secretabcdef0123456789"), params["t"])
        assertTrue("password" !in params.values)
    }
}
