package com.openmusicguessr.app.core.audio

import android.content.Context
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.network.wireguard.WireGuardTunnelManager
import com.openmusicguessr.app.di.MediaServerClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-app v1 playback engine: ExoPlayer + OkHttpDataSource (WireGuard-routed client) and an
 * in-process MediaSession whose metadata is anonymized until [setRevealedMetadata] is called.
 * No MediaSessionService/foreground service is used, keeping v1 permission-free.
 */
@androidx.media3.common.util.UnstableApi
@Singleton
class HitsterAudioPlayer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:MediaServerClient private val mediaServerClient: OkHttpClient,
    private val wireGuardTunnelManager: WireGuardTunnelManager,
    @param:Dispatcher(AppDispatcher.MAIN) mainDispatcher: CoroutineDispatcher,
) : PlayerEngine {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val okHttpDataSourceFactory = OkHttpDataSource.Factory(mediaServerClient)
    private val dataSourceFactory = DefaultDataSource.Factory(context, okHttpDataSourceFactory)

    /**
     * ExoPlayer merges container tags (album, year, embedded art) into its metadata. Downloaded
     * files are fully tagged, so the session must never fall back to those values before reveal.
     */
    private val defaultHiddenMetadata: MediaMetadata = MediaMetadata.Builder()
        .setTitle(context.getString(R.string.session_hidden_title))
        .setArtist(context.getString(R.string.session_hidden_artist))
        .build()

    private val metadataOverlay = MetadataOverlay(defaultHiddenMetadata)

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setLooper(Looper.getMainLooper())
        .build()

    private val wrappedListeners = ConcurrentHashMap<Player.Listener, Player.Listener>()

    /**
     * MediaSession-facing view of the player. The underlying ExoPlayer item stays anonymized
     * forever; after an explicit reveal this overlay exposes real metadata without replacing the
     * media item (which would re-open the stream and interrupt playback).
     */
    private val sessionPlayer = object : ForwardingPlayer(player) {
        override fun addListener(listener: Player.Listener) {
            // MediaSession forwards push events with the original payload, so the listener must
            // be wrapped; overriding only the getters is not enough.
            if (wrappedListeners.containsKey(listener)) return
            val sanitizing = SanitizingPlayerListener(listener, metadataOverlay)
            wrappedListeners[listener] = sanitizing
            super.addListener(sanitizing)
        }

        override fun removeListener(listener: Player.Listener) {
            val sanitizing = wrappedListeners.remove(listener) ?: return
            super.removeListener(sanitizing)
        }

        override fun getMediaMetadata(): MediaMetadata = metadataOverlay.current()

        override fun getCurrentTracks(): Tracks =
            sanitizeSessionTracks(super.getCurrentTracks(), metadataOverlay.isRevealed())

        override fun getCurrentMediaItem(): MediaItem? {
            val current = super.getCurrentMediaItem() ?: return null
            return sanitizeSessionMediaItem(current, metadataOverlay.current())
        }

        override fun getMediaItemAt(index: Int): MediaItem =
            sanitizeSessionMediaItem(super.getMediaItemAt(index), metadataOverlay.current())
    }

    private val mediaSession: MediaSession = MediaSession.Builder(context, sessionPlayer).build()

    private val _snapshot = MutableStateFlow(AudioSnapshot())
    override val snapshot: StateFlow<AudioSnapshot> = _snapshot.asStateFlow()

    private var clipDurationMs: Long? = null
    private var clipStartPositionMs: Long = 0L
    private var clipJob: Job? = null
    private var lastError: String? = null
    private var lastUri: String? = null
    private var lastHeaders: Map<String, String> = emptyMap()
    private var revealedTitle: String? = null
    private var revealedArtist: String? = null
    private var revealedArtwork: String? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            publish()
            if (isPlaying) startClipWatcher() else clipJob?.cancel()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _snapshot.value = _snapshot.value.copy(
                    isPrepared = true,
                    isBuffering = false,
                    durationMs = player.duration.coerceAtLeast(0L),
                )
            } else if (playbackState == Player.STATE_BUFFERING) {
                _snapshot.value = _snapshot.value.copy(isBuffering = true)
            } else if (playbackState == Player.STATE_ENDED) {
                clipJob?.cancel()
                _snapshot.value = _snapshot.value.copy(
                    clipFinished = true,
                    isPlaying = false,
                    positionMs = player.currentPosition,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            lastError = error.message
            _snapshot.value = _snapshot.value.copy(
                isPlaying = false,
                isBuffering = false,
                error = error.message ?: "Playback failed",
            )
        }
    }

    init {
        player.addListener(listener)
        scope.launch {
            wireGuardTunnelManager.routingReadyGeneration.drop(1).collect {
                recoverAfterRouteChange()
            }
        }
        scope.launch {
            while (isActive) {
                if (player.isPlaying) {
                    _snapshot.value = _snapshot.value.copy(
                        positionMs = player.currentPosition,
                        durationMs = player.duration.coerceAtLeast(0L),
                        isPrepared = player.playbackState == Player.STATE_READY,
                        clipFinished = false,
                    )
                }
                delay(100L)
            }
        }
    }

    override fun prepare(uri: String, headers: Map<String, String>, startPositionMs: Long) {
        lastError = null
        lastUri = uri
        lastHeaders = headers
        revealedTitle = null
        revealedArtist = null
        revealedArtwork = null
        metadataOverlay.setRevealed(null)
        player.volume = 1f
        // ExoPlayer keeps playWhenReady across stop()/setMediaItem(). Always arm a new item in a
        // paused state so trigger modes (e.g. flip-to-play) decide when playback actually starts.
        player.playWhenReady = false
        okHttpDataSourceFactory.setDefaultRequestProperties(headers)
        val metadata = MediaMetadata.Builder()
            .setTitle(context.getString(R.string.session_hidden_title))
            .setArtist(context.getString(R.string.session_hidden_artist))
            .build()
        metadataOverlay.setHidden(metadata)
        val item = MediaItem.Builder()
            .setMediaId("omg_hidden")
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
        player.setMediaItem(item)
        player.prepare()
        if (startPositionMs > 0L) player.seekTo(startPositionMs)
        clipStartPositionMs = startPositionMs
        _snapshot.value = AudioSnapshot(
            positionMs = startPositionMs,
            isPrepared = false,
            isBuffering = true,
        )
    }

    override fun play() {
        if (lastError != null) return
        player.play()
        publish()
    }

    override fun pause() {
        player.pause()
        publish()
    }

    override fun stop() {
        clipJob?.cancel()
        clipJob = null
        player.volume = 1f
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        okHttpDataSourceFactory.setDefaultRequestProperties(emptyMap())
        metadataOverlay.setHidden(defaultHiddenMetadata)
        metadataOverlay.setRevealed(null)
        revealedTitle = null
        revealedArtist = null
        revealedArtwork = null
        _snapshot.value = AudioSnapshot()
    }

    override fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        player.seekTo(target)
        player.volume = 1f
        _snapshot.value = _snapshot.value.copy(
            positionMs = target,
            clipFinished = false,
        )
    }

    override fun restart(startPositionMs: Long) {
        clipStartPositionMs = startPositionMs
        seekTo(startPositionMs)
        player.play()
    }

    override fun setRevealedMetadata(title: String, artist: String, artworkUrl: String?) {
        revealedTitle = title
        revealedArtist = artist
        revealedArtwork = artworkUrl
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(artworkUrl?.toUri())
            .build()
        metadataOverlay.setRevealed(metadata)
        // Republish through the sanitizing listeners without touching the prepared media item, so
        // playback continues seamlessly while the lockscreen/AVRCP/controller metadata updates.
        wrappedListeners.values.forEach { listener ->
            runCatching { listener.onMediaMetadataChanged(metadata) }
        }
    }

    override fun setClip(clipDurationMs: Long?) {
        this.clipDurationMs = clipDurationMs
    }

    private fun startClipWatcher() {
        clipJob?.cancel()
        val clip = clipDurationMs ?: return
        clipJob = scope.launch {
            while (isActive) {
                if (player.isPlaying) {
                    val elapsed = (player.currentPosition - clipStartPositionMs).coerceAtLeast(0L)
                    val remaining = clip - elapsed
                    if (remaining <= FADE_DURATION_MS && remaining > 0L) {
                                        player.volume = (remaining.toFloat() / FADE_DURATION_MS.toFloat())
                            .coerceIn(0f, 1f)
                    }
                    if (remaining <= 0L) {
                        player.pause()
                        player.volume = 1f
                                        _snapshot.value = _snapshot.value.copy(
                            isPlaying = false,
                            clipFinished = true,
                            positionMs = player.currentPosition,
                        )
                        break
                    }
                }
                delay(50L)
            }
        }
    }

    /**
     * Rebinds an active stream after a Wi-Fi/cellular or LAN/tunnel routing change, preserving
     * playback position and clip timing.
     */
    private fun recoverAfterRouteChange() {
        val uri = lastUri ?: return
        if (player.mediaItemCount == 0) return
        val wasPlaying = player.isPlaying
        val position = player.currentPosition
        val originalClipStart = clipStartPositionMs
        val savedTitle = revealedTitle
        val savedArtist = revealedArtist
        val savedArtwork = revealedArtwork
        prepare(uri, lastHeaders, position)
        clipStartPositionMs = originalClipStart
        if (savedTitle != null) {
            setRevealedMetadata(savedTitle, savedArtist.orEmpty(), savedArtwork)
        }
        if (wasPlaying) play()
    }

    private fun publish() {
        _snapshot.value = _snapshot.value.copy(
            isPlaying = player.isPlaying,
            isPrepared = player.playbackState == Player.STATE_READY,
            positionMs = player.currentPosition,
            durationMs = player.duration.coerceAtLeast(0L),
        )
    }

    private companion object {
        const val FADE_DURATION_MS = 1_500L
    }
}
