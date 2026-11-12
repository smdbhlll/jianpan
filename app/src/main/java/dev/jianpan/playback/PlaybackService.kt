package dev.jianpan.playback

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.jianpan.CloudApp
import dev.jianpan.core.PanApi

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as CloudApp
        val delegate = DefaultMediaSourceFactory(this)
        // HLS manifests, segments and keys inherit the same profile and CookieJar.
        val factory =
            object : MediaSource.Factory by delegate {
                override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                    val ua =
                        mediaItem.requestMetadata.extras?.getString("userAgent")
                            ?: PanApi.NETDISK_UA
                    val http =
                        OkHttpDataSource.Factory(app.http)
                            .setUserAgent(ua)
                            .setDefaultRequestProperties(
                                mapOf(
                                    "Referer" to
                                        (mediaItem.requestMetadata.extras?.getString("referer")
                                            ?: PanApi.MEDIA_REFERER)
                                )
                            )
                    return DefaultMediaSourceFactory(
                            DefaultDataSource.Factory(this@PlaybackService, http)
                        )
                        .createMediaSource(mediaItem)
                }
            }
        val player =
            ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .setMediaSourceFactory(factory)
                .build()
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.let { if (!it.playWhenReady) stopSelf() }
    }

    override fun onDestroy() {
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        super.onDestroy()
    }
}
