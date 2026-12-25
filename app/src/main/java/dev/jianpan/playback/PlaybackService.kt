package dev.jianpan.playback

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var recorder: PlaybackRecorder? = null
    private var sampleDiagnostics: (() -> Unit)? = null
    private val diagnosticsHandler = Handler(Looper.getMainLooper())
    private val diagnosticsTick =
        object : Runnable {
            override fun run() {
                sampleDiagnostics?.invoke()
                diagnosticsHandler.postDelayed(this, 1000)
            }
        }

    internal class SleepTimer(val deadline: Long, val taskId: Int) {
        fun remainingMs() = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    }

    // The music screen may have been collapsed or the app backgrounded by the deadline.
    private val pauseAtDeadline = Runnable {
        val timer = timerState.value ?: return@Runnable
        session?.player?.pause()
        endPlayback(this)
        getSystemService(ActivityManager::class.java).appTasks
            .firstOrNull { it.taskInfo?.taskId == timer.taskId }
            ?.finishAndRemoveTask()
    }

    private fun setSleep(delayMs: Long, taskId: Int = -1) {
        diagnosticsHandler.removeCallbacks(pauseAtDeadline)
        timerState.value = if (delayMs > 0) SleepTimer(SystemClock.elapsedRealtime() + delayMs, taskId) else null
        if (delayMs > 0) diagnosticsHandler.postDelayed(pauseAtDeadline, delayMs)
    }

    private fun configurePlayback(player: ExoPlayer) {
        fun audioType(type: Int) {
            player.setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(type).build(), true
            )
        }
        audioType(C.AUDIO_CONTENT_TYPE_MOVIE)
        player.addListener(object : Player.Listener {
            private var music = false

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val nextMusic = mediaItem.musicTrack != null
                if (music == nextMusic) return
                music = nextMusic
                setSleep(0)
                audioType(if (music) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
                if (music) {
                    val intent = Intent(this@PlaybackService, MusicActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    session?.setSessionActivity(PendingIntent.getActivity(
                        this@PlaybackService, 0, intent, PendingIntent.FLAG_IMMUTABLE
                    ))
                } else {
                    session?.setSessionActivity(null)
                    player.repeatMode = Player.REPEAT_MODE_OFF
                    player.shuffleModeEnabled = false
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val item = player.currentMediaItem ?: return
                if (item.musicTrack == null) return
                val tags = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                    .flatMap { group -> (0 until group.length).mapNotNull { group.getTrackFormat(it).metadata } }
                val title = MediaMetadata.Builder().populateFromMetadata(tags).build().title
                if (title.isNullOrBlank() || title == item.mediaMetadata.title) return
                val metadata = item.mediaMetadata.buildUpon().setTitle(title).build()
                player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
            }
        })
    }

    override fun onCreate() {
        super.onCreate()
        activeService = this
        val app = application as CloudApp
        val player = createPlayer()
        recorder = PlaybackRecorder(player, app.playbackHistory)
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
        playerFlow.value = player
        diagnosticsHandler.post(diagnosticsTick)
    }

    private fun createPlayer(): ExoPlayer {
        val app = application as CloudApp
        val diagnosticsId = if (app.is115) VideoDiagnostics.reset() else -1L
        val cadence = VideoCadence()
        val delegate = DefaultMediaSourceFactory(this)
        // HLS manifests, segments and keys inherit the same profile and CookieJar.
        val factory =
            object : MediaSource.Factory by delegate {
                override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                    mediaItem.musicTrack?.let { return it.source(app, mediaItem) }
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
                            diagnosticsId,
                            cadence,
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
        configurePlayback(player)
        if (app.is115) {
            var counters: DecoderCounters? = null
            var droppedBaseline = 0
            val outputRate = OutputFrameRate()
            fun sample() {
                if (session?.player !== player) return
                val current = player.videoDecoderCounters
                current?.ensureUpdated()
                if (current !== counters) {
                    counters = current
                    droppedBaseline = 0
                    outputRate.reset()
                }
                VideoDiagnostics.sample(
                    diagnosticsId,
                    player.videoFormat?.frameRate ?: -1f,
                    (current?.droppedBufferCount ?: 0) - droppedBaseline,
                    player.totalBufferedDuration,
                    player.playbackState,
                    player.isPlaying,
                    cadence.frameRate(),
                    outputRate.sample(
                        current?.renderedOutputBufferCount ?: 0,
                        System.nanoTime(),
                        player.isPlaying,
                    ),
                )
            }
            sampleDiagnostics = ::sample
            player.addAnalyticsListener(
                object : AnalyticsListener {
                    override fun onMediaItemTransition(
                        eventTime: AnalyticsListener.EventTime,
                        mediaItem: MediaItem?,
                        reason: Int,
                    ) {
                        counters = player.videoDecoderCounters
                        counters?.ensureUpdated()
                        droppedBaseline = counters?.droppedBufferCount ?: 0
                        cadence.reset()
                        outputRate.reset()
                        VideoDiagnostics.update(diagnosticsId) {
                            it.copy(
                                droppedFrames = 0,
                                bufferedMs = 0,
                                frameRate = -1f,
                                timestampFrameRate = -1f,
                                outputFrameRate = -1f,
                                rendered = false,
                            )
                        }
                        sample()
                    }

                    override fun onVideoInputFormatChanged(
                        eventTime: AnalyticsListener.EventTime,
                        format: Format,
                        decoderReuseEvaluation: DecoderReuseEvaluation?,
                    ) {
                        VideoDiagnostics.update(diagnosticsId) {
                            it.copy(frameRate = format.frameRate)
                        }
                        sample()
                    }

                    override fun onEvents(player: Player, events: AnalyticsListener.Events) {
                        sample()
                    }

                    override fun onVideoDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long,
                    ) {
                        VideoDiagnostics.update(diagnosticsId) {
                            it.copy(
                                decoder = decoderName,
                                decoderType = VideoDiagnostics.decoderType(decoderName),
                            )
                        }
                    }

                    override fun onRenderedFirstFrame(
                        eventTime: AnalyticsListener.EventTime,
                        output: Any,
                        renderTimeMs: Long,
                    ) {
                        VideoDiagnostics.update(diagnosticsId) { it.copy(rendered = true) }
                    }

                    override fun onVideoCodecError(
                        eventTime: AnalyticsListener.EventTime,
                        videoCodecError: Exception,
                    ) {
                        VideoDiagnostics.update(diagnosticsId) {
                            it.copy(
                                codecError =
                                    VideoDiagnostics.failure(videoCodecError).ifBlank {
                                        videoCodecError.javaClass.simpleName
                                    }
                            )
                        }
                    }
                }
            )
        } else sampleDiagnostics = null
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        return player
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.let {
            if (!it.playWhenReady || it.playbackState == androidx.media3.common.Player.STATE_ENDED)
                endPlayback(this)
        }
    }

    override fun onDestroy() {
        setSleep(0)
        diagnosticsHandler.removeCallbacks(diagnosticsTick)
        sampleDiagnostics = null
        recorder?.close()
        recorder = null
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        if (activeService === this) {
            activeService = null
            playerFlow.value = null
        }
        super.onDestroy()
    }

    companion object {
        @Volatile private var activeService: PlaybackService? = null
        private val playerFlow = MutableStateFlow<Player?>(null)
        internal val activePlayer: StateFlow<Player?> = playerFlow.asStateFlow()

        internal fun musicPlayer() = activeService?.session?.player

        private val timerState = MutableStateFlow<SleepTimer?>(null)
        internal val sleepTimer = timerState.asStateFlow()

        internal fun sleepRemainingMs() = timerState.value?.remainingMs() ?: 0L

        internal fun setSleepTimer(delayMs: Long, taskId: Int) {
            activeService?.setSleep(delayMs, taskId)
        }

        fun endPlayback(context: Context) {
            val appContext = context.applicationContext
            val stop = {
                activeService?.let { service ->
                    service.setSleep(0)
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
                    playerFlow.value = null
                    service.stopForeground(STOP_FOREGROUND_REMOVE)
                }
                appContext.stopService(Intent(appContext, PlaybackService::class.java))
            }
            if (Looper.myLooper() == Looper.getMainLooper()) stop()
            else Handler(Looper.getMainLooper()).post { stop() }
        }
    }
}
