package com.openmusicguessr.app.core.audio

import android.content.Context
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.openmusicguessr.app.di.MediaServerClient
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/** Short-lived preview player used in the track candidate sheet and edition verifier. */
@androidx.media3.common.util.UnstableApi
@Singleton
class PreviewAudioPlayer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:MediaServerClient private val mediaServerClient: OkHttpClient,
) : PreviewEngine {

    private val okHttpDataSourceFactory = OkHttpDataSource.Factory(mediaServerClient)
    private val dataSourceFactory = DefaultDataSource.Factory(context, okHttpDataSourceFactory)

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            false,
        )
        .setLooper(Looper.getMainLooper())
        .build()

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            stop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) stop()
        }
    }

    init {
        player.addListener(listener)
    }

    override fun play(uri: String, headers: Map<String, String>) {
        okHttpDataSourceFactory.setDefaultRequestProperties(headers)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    override fun stop() {
        player.stop()
        player.clearMediaItems()
        okHttpDataSourceFactory.setDefaultRequestProperties(emptyMap())
    }
}
