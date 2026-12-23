package com.openmusicguessr.app.core.source.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaStoreFolderFilterTest {

    @Test
    fun `relative path on API 29 and newer matches Music prefix`() {
        assertTrue(matchesFolderFilter("Music/ACDC/Back in Black/01 Hells Bells.mp3", "Music/", true))
        assertTrue(matchesFolderFilter("Music/", "Music/", true))
        assertFalse(matchesFolderFilter("Podcasts/episode.mp3", "Music/", true))
        assertFalse(matchesFolderFilter("Music2/song.mp3", "Music/", true))
    }

    @Test
    fun `absolute DATA path on API 26 to 28 matches Music prefix`() {
        assertTrue(
            matchesFolderFilter(
                "/storage/emulated/0/Music/ACDC/Back in Black/01 Hells Bells.mp3",
                "Music/",
                false,
            ),
        )
        assertFalse(
            matchesFolderFilter(
                "/storage/emulated/0/Download/song.mp3",
                "Music/",
                false,
            ),
        )
        assertFalse(
            matchesFolderFilter(
                "/storage/emulated/0/Music2/song.mp3",
                "Music/",
                false,
            ),
        )
    }

    @Test
    fun `null or blank prefix means all audio files`() {
        assertTrue(matchesFolderFilter("/storage/emulated/0/Anything/song.mp3", null, false))
        assertTrue(matchesFolderFilter("Anything/song.mp3", "", true))
    }

    @Test
    fun `blank path is rejected when a folder filter is configured`() {
        assertFalse(matchesFolderFilter("", "Music/", true))
        assertFalse(matchesFolderFilter("   ", "Music/", false))
    }

    @Test
    fun `custom nested folder prefix works on both APIs`() {
        assertTrue(matchesFolderFilter("Music/Hitster/rock.mp3", "Music/Hitster/", true))
        assertTrue(
            matchesFolderFilter("/storage/emulated/0/Music/Hitster/rock.mp3", "Music/Hitster/", false),
        )
    }
}
