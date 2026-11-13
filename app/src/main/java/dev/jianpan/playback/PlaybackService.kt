package dev.jianpan.playback

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.jianpan.CloudApp
import dev.jianpan.core.MediaCallFactory
import dev.jianpan.core.Pan115Api
import dev.jianpan.core.PanApi

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var recorder: PlaybackRecorder? = null

    override fun onCreate() {
        super.onCreate()
        activeService = this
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
                        OkHttpDataSource.Factory(
                                MediaCallFactory(
                                    app.http,
                                    app.mediaAuths.get(
                                        mediaItem.requestMetadata.extras?.getString("mediaAuthId")
                                    ),
                                )
                            )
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
            ExoPlayer.Builder(
                    this,
                    if (app.is115)
                        HdrRenderersFactory(
                            this,
                            HdrMode.parse(
                                getSharedPreferences("settings", 0).getString("hdrMode", null)
                            ),
                        )
                    else DefaultRenderersFactory(this).setEnableDecoderFallback(true),
                )
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .setMediaSourceFactory(factory)
                .setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(50_000, 120_000, 800, 3_000)
                        .setBackBuffer(10_000, true)
                        .build()
                )
                .build()
        recorder = PlaybackRecorder(player, app.playbackHistory)
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        if (app.is115) {
            VideoDiagnostics.reset()
            player.addAnalyticsListener(
                object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long,
                    ) {
                        VideoDiagnostics.state.value =
                            VideoDiagnostics.state.value.copy(decoder = decoderName)
                    }

                    override fun onRenderedFirstFrame(
                        eventTime: AnalyticsListener.EventTime,
                        output: Any,
                        renderTimeMs: Long,
                    ) {
                        VideoDiagnostics.state.value =
                            VideoDiagnostics.state.value.copy(rendered = true)
                    }

                    override fun onVideoCodecError(
                        eventTime: AnalyticsListener.EventTime,
                        videoCodecError: Exception,
                    ) {
                        VideoDiagnostics.state.value =
                            VideoDiagnostics.state.value.copy(
                                codecError =
                                    VideoDiagnostics.failure(videoCodecError).ifBlank {
                                        videoCodecError.javaClass.simpleName
                                    }
                            )
                    }
                }
            )
        }
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        // Notification artwork uses the same authenticated profile as file thumbnails.
        // Media3 loads it asynchronously, independently of media preparation.
        val artworkHttp =
            OkHttpDataSource.Factory(app.http)
                .setUserAgent(if (app.is115) Pan115Api.UA else PanApi.DESKTOP_UA)
                .setDefaultRequestProperties(
                    mapOf("Referer" to if (app.is115) Pan115Api.REFERER else PanApi.MEDIA_REFERER)
                )
        val artworkLoader =
            DataSourceBitmapLoader.Builder(this)
                .setDataSourceFactory(DefaultDataSource.Factory(this, artworkHttp))
                .setMaximumOutputDimension(512)
                .build()
        session =
            MediaSession.Builder(this, player)
                .setBitmapLoader(CacheBitmapLoader(artworkLoader))
                .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.let {
            if (!it.playWhenReady || it.playbackState == androidx.media3.common.Player.STATE_ENDED)
                endPlayback(this)
        }
    }

    override fun onDestroy() {
        recorder?.close()
        recorder = null
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var activeService: PlaybackService? = null

        fun endPlayback(context: Context) {
            val appContext = context.applicationContext
            val stop = {
                activeService?.let { service ->
                    service.recorder?.close()
                    service.recorder = null
                    service.session?.let { current ->
                        val player = current.player
                        player.playWhenReady = false
                        player.stop()
                        player.clearMediaItems()
                        service.removeSession(current)
                        current.release()
                        player.release()
                        service.session = null
                    }
                    service.stopForeground(STOP_FOREGROUND_REMOVE)
                }
                appContext.stopService(Intent(appContext, PlaybackService::class.java))
            }
            if (Looper.myLooper() == Looper.getMainLooper()) stop()
            else Handler(Looper.getMainLooper()).post { stop() }
        }
    }
}
