package com.openmusicguessr.app.core.source.navidrome

import java.security.MessageDigest
import java.security.SecureRandom

data class SubsonicCredentials(
    val username: String,
    val token: String,
    val salt: String,
)

/**
 * Subsonic API 1.16.1 salted-MD5 authentication. A fresh random salt must be used for every
 * request; the plaintext password is never sent over the wire.
 */
object SubsonicAuth {

    fun generateSalt(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun create(
        username: String,
        password: String,
        salt: String = generateSalt(),
    ): SubsonicCredentials = SubsonicCredentials(
        username = username,
        token = md5Hex(password + salt),
        salt = salt,
    )

    fun authParams(credentials: SubsonicCredentials): Map<String, String> = mapOf(
        "u" to credentials.username,
        "t" to credentials.token,
        "s" to credentials.salt,
        "v" to "1.16.1",
        "c" to "OpenMusicGuessr",
        "f" to "json",
    )

    fun md5Hex(value: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
