package com.openmusicguessr.app.core.datastore

import com.openmusicguessr.app.core.model.JellyfinAuthMode
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.di.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Removing the API-key auth mode must not wipe existing Jellyfin configurations: the stored JSON
 * still contains `"authMode":"API_KEY"`, which has to coerce to the password default while all
 * other settings survive.
 */
class JellyfinConfigMigrationTest {

    private val legacyConfigJson = """
        {"serverUrl":"http://10.0.0.5:8096","username":"marc","userId":"user1",
         "serverId":"srv-1","serverName":"Home Jellyfin","scopeId":"lib1","scopeName":"Music",
         "authMode":"API_KEY","quality":"MP3_192","deviceId":"device-1",
         "searchWholeServerFallback":true}
    """.trimIndent()

    @Test
    fun `legacy api key config keeps settings and falls back to password auth`() {
        val json = NetworkModule.provideJson()
        val config = json.decodeFromString(JellyfinConfig.serializer(), legacyConfigJson)

        assertEquals(JellyfinAuthMode.PASSWORD, config.authMode)
        assertEquals("http://10.0.0.5:8096", config.serverUrl)
        assertEquals("user1", config.userId)
        assertEquals("Home Jellyfin", config.serverName)
        assertEquals("lib1", config.scopeId)
        assertEquals(StreamingQuality.MP3_192, config.quality)
        assertEquals("device-1", config.deviceId)
        assertTrue(config.searchWholeServerFallback)
        assertTrue(config.isConfigured)
    }
}
