package com.openmusicguessr.app.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePathsTest {

    @Test
    fun `sanitizeSegment keeps readable names and removes path separators`() {
        assertEquals("AC-DC", OfflinePaths.sanitizeSegment("AC/DC", "Unknown"))
        assertEquals("Beyoncé", OfflinePaths.sanitizeSegment("  Beyoncé  ", "Unknown"))
        assertEquals("Unknown Artist", OfflinePaths.sanitizeSegment("   ", OfflinePaths.UNKNOWN_ARTIST))
        assertEquals("Daft Punk", OfflinePaths.sanitizeSegment("Daft   Punk", "Unknown"))
        assertEquals("What", OfflinePaths.sanitizeSegment("What?", "Unknown"))
    }

    @Test
    fun `sanitizeSegment never returns dot segments`() {
        assertEquals("Unknown", OfflinePaths.sanitizeSegment("..", "Unknown"))
        assertEquals("Unknown", OfflinePaths.sanitizeSegment(".", "Unknown"))
    }

    @Test
    fun `sanitizeSegment truncates on code points and keeps emoji intact`() {
        val value = "a".repeat(79) + "😀"
        val sanitized = OfflinePaths.sanitizeSegment(value, "Unknown")
        assertEquals(80, sanitized.codePointCount(0, sanitized.length))
        assertTrue(sanitized.endsWith("😀"))
    }

    @Test
    fun `temporary file name keeps the real extension`() {
        val temp = OfflinePaths.temporaryFileName("Artist - Title.flac")
        assertTrue(temp.startsWith("Artist - Title.omg-tmp-"))
        assertTrue(temp.endsWith(".flac"))
    }

    @Test
    fun `relativeFolder uses artist and album below Music`() {
        assertEquals(
            "Music/AC-DC/Back in Black",
            OfflinePaths.relativeFolder("AC/DC", "Back in Black"),
        )
        assertEquals(
            "Music/Unknown Artist/Unknown Album",
            OfflinePaths.relativeFolder(null, null),
        )
    }

    @Test
    fun `mediaStore folder normalizes the trailing slash MediaProvider expects`() {
        assertEquals(
            "Music/AC-DC/Back in Black/",
            OfflinePaths.mediaStoreFolder("Music/AC-DC/Back in Black/file.mp3"),
        )
        assertEquals(
            "Music/AC-DC/Back in Black/",
            OfflinePaths.mediaStoreFolder("Music/AC-DC/Back in Black/"),
        )
        assertEquals(null, OfflinePaths.mediaStoreFolder("file.mp3"))
        assertEquals(null, OfflinePaths.mediaStoreFolder(""))
    }

    @Test
    fun `fileName includes artist title and mime extension`() {
        assertEquals(
            "AC-DC - Hells Bells.mp3",
            OfflinePaths.fileName("AC/DC", "Hells Bells", "audio/mpeg"),
        )
        assertEquals(
            "Prince - Purple Rain.flac",
            OfflinePaths.fileName("Prince", "Purple Rain", "audio/flac; charset=binary"),
        )
        assertTrue(
            OfflinePaths.fileName("", "", null).endsWith(".mp3"),
        )
    }

    @Test
    fun `extension mapping covers common audio mime types`() {
        assertEquals("mp3", OfflinePaths.extensionForMime("audio/mpeg"))
        assertEquals("m4a", OfflinePaths.extensionForMime("audio/mp4"))
        assertEquals("m4a", OfflinePaths.extensionForMime("audio/x-m4a"))
        assertEquals("flac", OfflinePaths.extensionForMime("audio/flac"))
        assertEquals("ogg", OfflinePaths.extensionForMime("application/ogg"))
        assertEquals("opus", OfflinePaths.extensionForMime("audio/opus"))
        assertEquals("wav", OfflinePaths.extensionForMime("audio/x-wav"))
        assertEquals("mp3", OfflinePaths.extensionForMime(null))
        assertEquals("mp3", OfflinePaths.extensionForMime("application/octet-stream"))
    }

    @Test
    fun `file name prefers the container or header extension`() {
        assertEquals(
            "AC-DC - Hells Bells.flac",
            OfflinePaths.fileName("AC/DC", "Hells Bells", "application/octet-stream", "flac"),
        )
        assertEquals(
            "AC-DC - Hells Bells.m4a",
            OfflinePaths.fileName("AC/DC", "Hells Bells", "audio/mpeg", "m4a"),
        )
        assertEquals(
            "AC-DC - Hells Bells.mp3",
            OfflinePaths.fileName("AC/DC", "Hells Bells", "audio/mpeg", "../../evil"),
        )
        assertEquals("flac", OfflinePaths.extensionForContainer("flac"))
        assertEquals("m4a", OfflinePaths.extensionForContainer("alac"))
        assertEquals(null, OfflinePaths.extensionForContainer("mp4a.40.2"))
        assertEquals("audio/flac", OfflinePaths.mimeTypeForExtension("flac"))
        assertEquals("audio/mp4", OfflinePaths.mimeTypeForExtension("m4a"))
        assertEquals("audio/mpeg", OfflinePaths.mimeTypeForExtension(null))
        assertEquals(
            "flac",
            OfflinePaths.extensionFromContentDisposition(
                "attachment; filename=\"AC-DC - Hells Bells.flac\"",
            ),
        )
        assertEquals(null, OfflinePaths.extensionFromContentDisposition(null))
    }

    @Test
    fun `audio content type detection rejects html and json`() {
        assertTrue(OfflinePaths.isLikelyAudioContentType("audio/mpeg"))
        assertTrue(OfflinePaths.isLikelyAudioContentType("application/ogg"))
        assertTrue(OfflinePaths.isLikelyAudioContentType("application/octet-stream"))
        assertTrue(OfflinePaths.isLikelyAudioContentType(null))
        assertEquals(false, OfflinePaths.isLikelyAudioContentType("text/html; charset=utf-8"))
        assertEquals(false, OfflinePaths.isLikelyAudioContentType("application/json"))
    }

    @Test
    fun `magic bytes detect the real container`() {
        assertEquals("flac", OfflinePaths.detectExtensionFromMagic("fLaC".toByteArray()))
        assertEquals("ogg", OfflinePaths.detectExtensionFromMagic("OggS".toByteArray()))
        assertEquals("mp3", OfflinePaths.detectExtensionFromMagic("ID3".toByteArray()))
        assertEquals(
            "mp3",
            OfflinePaths.detectExtensionFromMagic(
                byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte()),
            ),
        )
        assertEquals(
            "wav",
            OfflinePaths.detectExtensionFromMagic(
                "RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray(),
            ),
        )
        assertEquals(
            "m4a",
            OfflinePaths.detectExtensionFromMagic(
                byteArrayOf(0, 0, 0, 0x20) + "ftyp".toByteArray(),
            ),
        )
        assertEquals(
            "webm",
            OfflinePaths.detectExtensionFromMagic(
                byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()),
            ),
        )
        assertEquals(null, OfflinePaths.detectExtensionFromMagic("hello".toByteArray()))
        assertEquals(null, OfflinePaths.detectExtensionFromMagic(ByteArray(0)))
    }

    @Test
    fun `download quality names round-trip and fall back safely`() {
        assertEquals(
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.MP3_192,
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.fromNameOrDefault("MP3_192"),
        )
        assertEquals(
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.ORIGINAL,
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.fromNameOrDefault("nope"),
        )
        assertEquals(
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.ORIGINAL,
            com.openmusicguessr.app.core.model.OfflineDownloadQuality.fromNameOrDefault(null),
        )
    }

    @Test
    fun `normalizeMimeType keeps audio types and rejects binary junk`() {
        assertEquals("audio/flac", OfflinePaths.normalizeMimeType("audio/flac"))
        assertEquals("audio/mpeg", OfflinePaths.normalizeMimeType("audio/mpeg; charset=utf-8"))
        assertEquals("audio/mpeg", OfflinePaths.normalizeMimeType("application/octet-stream"))
        assertEquals("audio/mpeg", OfflinePaths.normalizeMimeType(null))
    }
}
