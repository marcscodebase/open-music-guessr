package com.openmusicguessr.app.core.audio

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks

/**
 * Holds the anonymized metadata plus the optional revealed metadata. Session-facing code must
 * always expose [current] instead of the player's own metadata, because ExoPlayer merges ID3/Vorbis
 * container tags (album, year, embedded artwork) into the player metadata. Downloaded files are
 * fully tagged, so falling back to the player value would leak spoilers before an explicit reveal.
 */
internal class MetadataOverlay<T : Any>(initialHidden: T) {

    @Volatile
    private var hidden: T = initialHidden

    @Volatile
    private var revealed: T? = null

    fun setHidden(value: T) {
        hidden = value
    }

    fun setRevealed(value: T?) {
        revealed = value
    }

    fun current(): T = revealed ?: hidden

    fun isRevealed(): Boolean = revealed != null
}

/**
 * Strips container-derived metadata from everything a `MediaSession` client can observe. Polled
 * accessors are covered by the player overrides; this listener wrapper covers push events
 * (`onMediaMetadataChanged`, `onMediaItemTransition`, `onTracksChanged`). Media3 derives its
 * bundled timeline from the underlying player, so this wrapper is an anti-spoiler boundary for
 * metadata, not a credential boundary for stream/local URIs.
 */
internal class SanitizingPlayerListener(
    private val delegate: Player.Listener,
    private val overlay: MetadataOverlay<MediaMetadata>,
) : Player.Listener by delegate {

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        delegate.onMediaMetadataChanged(overlay.current())
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        delegate.onMediaItemTransition(
            mediaItem?.let { sanitizeSessionMediaItem(it, overlay.current()) },
            reason,
        )
    }

    override fun onTracksChanged(tracks: Tracks) {
        delegate.onTracksChanged(sanitizeSessionTracks(tracks, overlay.isRevealed()))
    }
}

/** Session-safe copy used by the item getters: neutral ID, no local URI, overlaid metadata. */
internal fun sanitizeSessionMediaItem(item: MediaItem, metadata: MediaMetadata): MediaItem =
    item.buildUpon()
        .setMediaId("omg_hidden")
        .setUri(null as String?)
        .setMediaMetadata(metadata)
        .build()

/**
 * Hides track information until the explicit reveal. `Tracks` contains `Format.metadata` with the
 * container's ID3/Vorbis tags, and Media3 forwards both the getter and the event to controllers.
 * Returning an empty track list pre-reveal keeps album/year/artwork away from every client.
 */
internal fun sanitizeSessionTracks(tracks: Tracks, revealed: Boolean): Tracks =
    if (revealed) tracks else Tracks.EMPTY
