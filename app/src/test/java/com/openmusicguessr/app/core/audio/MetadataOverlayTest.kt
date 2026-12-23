package com.openmusicguessr.app.core.audio

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MetadataOverlayTest {

    @Test
    fun `hidden metadata is exposed until a reveal`() {
        val overlay = MetadataOverlay("Mystery track")
        assertEquals("Mystery track", overlay.current())
    }

    @Test
    fun `revealed metadata replaces the hidden value`() {
        val overlay = MetadataOverlay("Mystery track")
        overlay.setRevealed("Hells Bells")
        assertEquals("Hells Bells", overlay.current())
        overlay.setRevealed(null)
        assertEquals("Mystery track", overlay.current())
    }

    @Test
    fun `a new hidden value never replaces an active reveal`() {
        val overlay = MetadataOverlay("Mystery track")
        overlay.setRevealed("Hells Bells")
        overlay.setHidden("Open Music Guessr")
        assertEquals("Hells Bells", overlay.current())
    }

    @Test
    fun `metadata push events are sanitized until an explicit reveal`() {
        val hidden = mockk<MediaMetadata>()
        val revealed = mockk<MediaMetadata>()
        val leaked = mockk<MediaMetadata>()
        val overlay = MetadataOverlay(hidden)
        val delegate = mockk<Player.Listener>(relaxed = true)
        val listener = SanitizingPlayerListener(delegate, overlay)

        listener.onMediaMetadataChanged(leaked)
        verify(exactly = 1) { delegate.onMediaMetadataChanged(hidden) }

        overlay.setRevealed(revealed)
        listener.onMediaMetadataChanged(leaked)
        verify(exactly = 1) { delegate.onMediaMetadataChanged(revealed) }
        verify(exactly = 0) { delegate.onMediaMetadataChanged(leaked) }
    }

    @Test
    fun `track information stays hidden until the reveal`() {
        val tracks = mockk<Tracks>()
        assertSame(Tracks.EMPTY, sanitizeSessionTracks(tracks, revealed = false))
        assertSame(tracks, sanitizeSessionTracks(tracks, revealed = true))
    }

    @Test
    fun `media item transitions are sanitized before reaching controllers`() {
        val hidden = mockk<MediaMetadata>()
        val item = mockk<MediaItem>(relaxed = true)
        val sanitizedItem = mockk<MediaItem>(relaxed = true)
        val builder = mockk<MediaItem.Builder>(relaxed = true)
        every { item.buildUpon() } returns builder
        every { builder.setMediaId(any()) } returns builder
        every { builder.setUri(any<String>()) } returns builder
        every { builder.setMediaMetadata(any()) } returns builder
        every { builder.build() } returns sanitizedItem
        val delegate = mockk<Player.Listener>(relaxed = true)
        val listener = SanitizingPlayerListener(delegate, MetadataOverlay(hidden))

        listener.onMediaItemTransition(
            item,
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
        )

        verify { builder.setMediaId("omg_hidden") }
        verify { builder.setUri(null as String?) }
        verify { builder.setMediaMetadata(hidden) }
        verify {
            delegate.onMediaItemTransition(
                sanitizedItem,
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
            )
        }
    }
}
