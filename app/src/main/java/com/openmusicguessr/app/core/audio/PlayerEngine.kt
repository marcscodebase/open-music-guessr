package com.openmusicguessr.app.core.audio

import kotlinx.coroutines.flow.StateFlow

data class AudioSnapshot(
    val isPlaying: Boolean = false,
    val isPrepared: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val clipFinished: Boolean = false,
    val error: String? = null,
)

/**
 * Small abstraction over the in-app ExoPlayer so the player state machine is unit-testable
 * without Android framework classes.
 */
interface PlayerEngine {
    val snapshot: StateFlow<AudioSnapshot>

    fun prepare(uri: String, headers: Map<String, String>, startPositionMs: Long)
    fun play()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)
    fun restart(startPositionMs: Long)
    fun setRevealedMetadata(title: String, artist: String, artworkUrl: String?)
    fun setClip(clipDurationMs: Long?)
}

interface PreviewEngine {
    fun play(uri: String, headers: Map<String, String>)
    fun stop()
}
