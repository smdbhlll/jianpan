package dev.jianpan.playback

import dev.jianpan.*
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.basic.Text
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.*
import androidx.media3.common.util.Util
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import dev.jianpan.CloudInlineLoadingDots
import dev.jianpan.cloudLoadingEdge
import dev.jianpan.CloudApp
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuLink
import dev.jianpan.CloudMenuNote
import dev.jianpan.R
import dev.jianpan.core.Node
import dev.jianpan.core.PlaybackProgress
import dev.jianpan.core.PlaybackResolver
import dev.jianpan.core.PlaybackRoute
import dev.jianpan.core.cloudIo
import dev.jianpan.core.requestError
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : PrivacyActivity(themed = false) {
    private var controller: MediaController? = null
    private lateinit var future: ListenableFuture<MediaController>
    private var playerView: GesturePlayerView? = null
    private var background by mutableStateOf(false)
    private var audioOnly by mutableStateOf(false)
    // Audio-only temporarily enables background playback without overwriting the preference.
    private val backgroundPlayback
        get() = background || audioOnly

    private var locked by mutableStateOf(false)

    private enum class TapSide(val gravity: Int, val alignment: Alignment) {
        LEFT(Gravity.LEFT, AbsoluteAlignment.CenterLeft),
        RIGHT(Gravity.RIGHT, AbsoluteAlignment.CenterRight),
    }

    private var unlockSide by mutableStateOf<TapSide?>(null)
    private var ready by mutableStateOf(false)
    private var inPip by mutableStateOf(false)
    private var hint by mutableStateOf("")
    private var error by mutableStateOf("")
    private var panels by mutableStateOf(emptyList<Panel>())
    private val options by lazy { getSharedPreferences("player_controls", MODE_PRIVATE) }
    private val danmakuSession by lazy {
        DanmakuSession(application as CloudApp, lifecycleScope, playbackOwner, getSharedPreferences("danmaku", MODE_PRIVATE))
    }
    private var portraitPlayer by mutableStateOf(true)
    private var danmakuFor: String? = null
    private val danmakuPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (danmakuFor == itemKey() && !exitRequested) {
            if (uri != null) danmakuSession.load(uri)
            if (resumeAfterPicker && (playerVisible || backgroundPlayback)) controller?.play()
        }
        resumeAfterPicker = false
        danmakuFor = null
    }
    private var resizeMode by
        mutableIntStateOf(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT)
    private var zoom by mutableFloatStateOf(1f)
    private var zonedTap by mutableStateOf(false)
    private var muted by mutableStateOf(false)
    private var repeating by mutableStateOf(false)
    private var sequence by mutableStateOf(false)
    private var subtitleSize by mutableFloatStateOf(1f)
    private var subtitle: MediaItem.SubtitleConfiguration? = null
    private var selectSubtitle = false
    private var subtitleFor: String? = null
    private var baseItem: MediaItem? = null
    private var restoreJob: Job? = null
    private val document =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) loadSubtitle(uri, subtitleFor) else finishSubtitlePicker()
        }
    private var tracks by mutableStateOf(Tracks.EMPTY)
    private var selection by mutableStateOf(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT)
    private var canSelectTracks by mutableStateOf(false)
    private var manualOrientation = false
    private var cloudNode by mutableStateOf<Node?>(null)
    private val prepared by lazy { intent.getStringExtra("prepared")?.let(::JSONObject) }
    private val playbackOwner by lazy {
        intent.getStringExtra("owner") ?: (application as CloudApp).session.accountId()
    }
    private val queue by lazy {
        val app = application as CloudApp
        app.browsePlaybackQueue
            ?.takeIf {
                it.token == intent.getStringExtra("queueToken") &&
                    it.profile == app.profile.id &&
                    it.owner == playbackOwner
            }
            ?.items ?: listOfNotNull(cloudNode)
    }
    private val queueIndex
        get() = queue.indexOfFirst { it.path == cloudNode?.path }

    private var defaultRoutes: List<PlaybackRoute> = emptyList()
    private var resumeAfterRoute = true
    private var forcedRoutes: List<PlaybackRoute>? = null
    private val routes
        get() = forcedRoutes ?: defaultRoutes

    private var speed by mutableFloatStateOf(1f)
    private var routeIndex by mutableIntStateOf(-1)
    private var resolving by mutableStateOf(false)
    private var buffering by mutableStateOf(false)
    private var resolveJob: Job? = null
    private var resolveVersion = 0
    private var refreshedRoute = -1
    private var refreshedAt = 0L
    private var playerVisible by mutableStateOf(false)
    private var exitRequested = false
    private var resumePosition = 0L
    private var resolvedSource: dev.jianpan.core.MediaSource? = null
    private var historySession: PlaybackHistory.Session? = null
    private val controllerReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    private var playbackStarted = false
    private var userSought = false
    private var pendingResume by mutableStateOf<PlaybackProgress?>(null)
    private val routeErrors = mutableListOf<String>()
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private fun openPage(page: Panel) {
        panels = listOf(page)
        playerView?.hideController()
    }

    private fun go(page: Panel) {
        panels = panels + page
    }

    private fun closePanel() {
        panels = emptyList()
    }

    private fun backPanel() {
        panels = panels.dropLast(1)
    }

    private fun beginHistory() {
        defaultRoutes =
            cloudNode
                ?.let {
                    (application as CloudApp)
                        .playbackHints
                        .order(
                            playbackOwner,
                            it,
                            intent.getBooleanExtra("compatible", false),
                        )
                }
                .orEmpty()
        cloudNode?.let { node ->
            historySession = (application as CloudApp).playbackHistory.open(playbackOwner, node)
            val history = historySession
            val initial = history?.local
            resumePosition = initial?.resumePosition() ?: 0L
            if (history != null) {
                history.beginRestore()
                restoreJob = lifecycleScope.launch {
                    val restored = withContext(Dispatchers.IO) { history.restore() }
                    controllerReady.await()
                    if (
                        exitRequested ||
                            isFinishing ||
                            historySession !== history ||
                            !history.belongsToCurrentProfile()
                    )
                        return@launch
                    if (
                        restored != null && (restored != initial || history.pendingResume != null)
                    ) {
                        val position = restored.resumePosition()
                        if (!playbackStarted && !userSought) {
                            resumePosition = position
                            history.finishRestore()
                            controller
                                ?.takeIf {
                                    it.currentMediaItem
                                        ?.requestMetadata
                                        ?.extras
                                        ?.getString("historyId") == history.id
                                }
                                ?.seekTo(position)
                        } else if (
                            position > 0 &&
                                abs(position - (controller?.currentPosition ?: 0)) > 5000
                        ) {
                            history.offerResume(restored)
                            pendingResume = restored
                        } else history.finishRestore()
                    } else history.finishRestore()
                }
            }
        }
    }

    override fun createContent(savedInstanceState: Bundle?) {
        cloudNode =
            (savedInstanceState?.getString("currentNode") ?: intent.getStringExtra("node"))?.let {
                Node.from(JSONObject(it))
            }
        playbackOwner
        if (!dev.jianpan.BuildConfig.DEBUG && cloudNode == null) {
            finish()
            return
        }
        pins =
            options
                .getString("pins", "0,1,2")
                .orEmpty()
                .split(",")
                .mapNotNull { it.toIntOrNull() }
                .filter { it in pinIds.indices }
                .distinct()
                .take(3)
        zonedTap = options.getBoolean("zonedTap", false)
        resizeMode = options.getInt("resizeMode", resizeMode)
        subtitleSize = options.getFloat("subtitleSize", 1f)
        sequence = options.getBoolean("sequence", false)
        resumeAfterPicker = savedInstanceState?.getBoolean("resumeAfterPicker") ?: false
        danmakuFor = savedInstanceState?.getString("danmakuFor")
        danmakuSession.select(cloudNode, savedInstanceState?.getString("danmakuUri")?.let(Uri::parse))
        subtitleFor = savedInstanceState?.getString("subtitleFor")
        savedInstanceState?.getString("subtitleUri")?.let { uri ->
            subtitle =
                subtitleConfig(
                    Uri.parse(uri),
                    savedInstanceState.getString("subtitleName").orEmpty(),
                    savedInstanceState.getString("subtitleMime") ?: return@let,
                )
        }
        beginHistory()
        manualOrientation = savedInstanceState?.getBoolean("manualOrientation") ?: false
        if (manualOrientation) {
            requestedOrientation =
                savedInstanceState?.getInt("orientation")
                    ?: ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            val width = prepared?.optInt("width") ?: 0
            val height = prepared?.optInt("height") ?: 0
            requestedOrientation =
                when {
                    width > 0 && height > 0 && width <= height ->
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    width > 0 && height > 0 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    // Keep the opening orientation until Media3 reports the actual recording size.
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
        }
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        background =
            savedInstanceState?.getBoolean("background")
                ?: intent.getBooleanExtra("background", false)
        audioOnly = savedInstanceState?.getBoolean("audio") ?: false
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        future = MediaController.Builder(this, token).buildAsync()
        future.addListener(
            {
                runCatching {
                    val c = future.get()
                    controller = c
                    speed = c.playbackParameters.speed
                    muted = c.volume == 0f
                    repeating = c.repeatMode == Player.REPEAT_MODE_ONE
                    tracks = c.currentTracks
                    selection = c.trackSelectionParameters
                    canSelectTracks =
                        c.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)
                    ready = true
                    if (
                        exitRequested ||
                            isFinishing ||
                            cloudNode != null &&
                                (application as CloudApp).session.accountId() != playbackOwner
                    ) {
                        exitPlayback()
                        return@runCatching
                    }
                    c.addListener(
                        object : Player.Listener {
                            override fun onRenderedFirstFrame() {
                                val app = application as CloudApp
                                val node = cloudNode
                                val route = routes.getOrNull(routeIndex)
                                val source = resolvedSource
                                if (
                                    node != null &&
                                        route != null &&
                                        source != null &&
                                        app.session.accountId() == playbackOwner
                                )
                                    app.playbackHints.remember(
                                        playbackOwner,
                                        node,
                                        route,
                                        source.userAgent,
                                    )
                            }

                            override fun onRepeatModeChanged(repeatMode: Int) {
                                repeating = repeatMode == Player.REPEAT_MODE_ONE
                            }

                            override fun onVolumeChanged(volume: Float) {
                                muted = volume == 0f
                            }

                            override fun onPlaybackStateChanged(playbackState: Int) {
                                buffering = playbackState == Player.STATE_BUFFERING
                                playerView?.let { updateRemainingTime(it, c.currentPosition.coerceAtLeast(0L)) }
                                if (
                                    playbackState == Player.STATE_ENDED &&
                                        c.playWhenReady &&
                                        sequence &&
                                        !repeating &&
                                        !resolving &&
                                        !exitRequested &&
                                        (playerVisible || backgroundPlayback) &&
                                        c.currentMediaItem
                                            ?.requestMetadata
                                            ?.extras
                                            ?.getString("cloudPath") == cloudNode?.path
                                )
                                    switchTo(queueIndex + 1)
                            }

                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                if (isPlaying) playbackStarted = true
                                playerView?.keepScreenOn = isPlaying && playerVisible && !audioOnly
                            }

                            override fun onPositionDiscontinuity(
                                oldPosition: Player.PositionInfo,
                                newPosition: Player.PositionInfo,
                                reason: Int,
                            ) {
                                if (reason == Player.DISCONTINUITY_REASON_SEEK) userSought = true
                                playerView?.let { updateRemainingTime(it, newPosition.positionMs.coerceAtLeast(0L)) }
                            }

                            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                                playerView?.let { updateRemainingTime(it, c.currentPosition.coerceAtLeast(0L)) }
                            }

                            override fun onPlaybackParametersChanged(
                                parameters: PlaybackParameters
                            ) {
                                speed = parameters.speed
                            }

                            override fun onVideoSizeChanged(videoSize: VideoSize) {
                                orient(videoSize)
                            }

                            override fun onTracksChanged(tracks: Tracks) {
                                this@PlayerActivity.tracks = tracks
                                if (selectSubtitle) {
                                    tracks.groups
                                        .filter { it.type == C.TRACK_TYPE_TEXT }
                                        .forEach { g ->
                                            val i =
                                                (0 until g.length).firstOrNull {
                                                    g.getTrackFormat(it).label == subtitle?.label
                                                }
                                            if (i != null && g.isTrackSupported(i)) {
                                                selectSubtitle = false
                                                selectTrack(C.TRACK_TYPE_TEXT, g, i)
                                                return@forEach
                                            }
                                        }
                                }
                                // Track metadata arrives before the first decoded frame, including
                                // when the media is still buffering.
                                tracks.groups
                                    .filter { it.type == C.TRACK_TYPE_VIDEO }
                                    .forEach { group ->
                                        for (i in 0 until group.length) if (
                                            group.isTrackSelected(i)
                                        ) {
                                            val f = group.getTrackFormat(i)
                                            if (f.width > 0 && f.height > 0) {
                                                val rotated =
                                                    f.rotationDegrees == 90 ||
                                                        f.rotationDegrees == 270
                                                val width =
                                                    (f.width * f.pixelWidthHeightRatio).roundToInt()
                                                orient(
                                                    if (rotated) VideoSize(f.height, width)
                                                    else VideoSize(width, f.height)
                                                )
                                                return
                                            }
                                        }
                                    }
                            }

                            override fun onTrackSelectionParametersChanged(
                                parameters: TrackSelectionParameters
                            ) {
                                selection = parameters
                            }

                            override fun onAvailableCommandsChanged(
                                availableCommands: Player.Commands
                            ) {
                                canSelectTracks =
                                    availableCommands.contains(
                                        Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS
                                    )
                            }

                            override fun onPlayerError(e: PlaybackException) {
                                cloudNode?.let {
                                    (application as CloudApp)
                                        .playbackHints
                                        .forget(playbackOwner, it)
                                }
                                val http =
                                    generateSequence<Throwable>(e) { it.cause }
                                        .filterIsInstance<
                                            HttpDataSource.InvalidResponseCodeException
                                        >()
                                        .firstOrNull()
                                val detail =
                                    if (http != null) "HTTP ${http.responseCode}"
                                    else
                                        e.errorCodeName +
                                            VideoDiagnostics.failure(e)
                                                .takeIf { it.isNotBlank() }
                                                ?.let { "（$it）" }
                                                .orEmpty()
                                if (cloudNode != null && !resolving) {
                                    resumePosition = c.currentPosition.coerceAtLeast(0)
                                    resumeAfterRoute = c.playWhenReady
                                    // IO errors (2xxx) are often an expired link or a brief network
                                    // drop: fetch a fresh URL for the same route once per minute
                                    // before falling back to a lower-quality route.
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    if (
                                        e.errorCode in 2000..2999 &&
                                            (refreshedRoute != routeIndex ||
                                                now - refreshedAt > 60_000)
                                    ) {
                                        refreshedRoute = routeIndex
                                        refreshedAt = now
                                        resolveRoute(routeIndex)
                                        return
                                    }
                                    routeErrors.add(
                                        "${routes.getOrNull(routeIndex)?.label ?: "播放"}：$detail"
                                    )
                                    if (routeIndex + 1 < routes.size) resolveRoute(routeIndex + 1)
                                    else
                                        error =
                                            "播放线路均不可用。\n${routeErrors.joinToString("\n")}\n可刷新线路重试，或在网盘官方页面检查文件与登录状态。"
                                } else if (cloudNode == null) error = "播放失败：$detail"
                            }
                        }
                    )
                    if (cloudNode != null) {
                        val current = c.currentMediaItem
                        val restored =
                            current?.requestMetadata?.extras?.getString("cloudPath") ==
                                cloudNode!!.path &&
                                current.requestMetadata.extras?.getLong("cloudFileId", -1L) ==
                                    cloudNode!!.id &&
                                current.requestMetadata.extras?.getString("owner") ==
                                    playbackOwner &&
                                c.playbackState != Player.STATE_IDLE
                        if (restored) {
                            playbackStarted = true
                            val extras = current!!.requestMetadata.extras!!
                            forcedRoutes =
                                extras.getStringArray("routes")?.map { PlaybackRoute.valueOf(it) }
                            routeIndex = extras.getInt("routeIndex", 0)
                            baseItem = current
                            orient(c.videoSize)
                        } else {
                            c.pause() // Flush the previous file before replacing its media item.
                            if (
                                prepared != null &&
                                    cloudNode?.path ==
                                        intent.getStringExtra("node")?.let {
                                            Node.from(JSONObject(it)).path
                                        }
                            )
                                playPrepared(c, prepared!!)
                            else resolveRoute(0)
                        }
                    } else if (dev.jianpan.BuildConfig.DEBUG) {
                        // Private activity test fixtures exercise the decoder; no local-file picker
                        // or exported entry exists.
                        intent.getStringExtra("url")?.let { url ->
                            val item =
                                MediaItem.Builder()
                                    .setUri(url)
                                    .setMediaId(url)
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(intent.getStringExtra("title"))
                                            .build()
                                    )
                                    .build()
                            baseItem = item
                            c.setMediaItem(withSubtitle(item))
                            c.prepare()
                            c.play()
                        }
                    }
                    applyAudioOnly(audioOnly)
                    controllerReady.complete(Unit)
                }
                    .onFailure { error = "无法连接播放器：${it.message}" }
            },
            ContextCompat.getMainExecutor(this),
        )
        setContent {
            LaunchedEffect(ready) {
                if ((application as CloudApp).is115 && ready) {
                    while (true) {
                        val current = VideoDiagnostics.state.value
                        VideoDiagnostics.update(current.sessionId) {
                            it.copy(
                                displayRefreshRate = window.decorView.display?.refreshRate ?: -1f
                            )
                        }
                        delay(1000)
                    }
                }
            }
            dev.jianpan.CloudTheme(mode = dev.jianpan.ThemeMode.DARK) {
                BackHandler(enabled = true) {
                    when {
                        panels.isNotEmpty() -> backPanel()
                        locked -> if (unlockSide == null) unlockSide = TapSide.RIGHT
                        else -> exitPlayback()
                    }
                }
                Box(
                    Modifier.fillMaxSize()
                        .background(FixedColor.black)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .cloudLoadingEdge(
                            active = (!ready || resolving || buffering) && !inPip,
                            thickness = CloudSpacing.tiny,
                            onDark = true,
                        )
                ) {
                    if (ready)
                        AndroidView(
                            factory = { context ->
                                (LayoutInflater.from(context).inflate(R.layout.cloud_player, null)
                                        as GesturePlayerView)
                                    .apply {
                                        player = controller
                                        subtitleView?.apply {
                                            setApplyEmbeddedStyles(false)
                                            setStyle(
                                                CaptionStyleCompat(
                                                    android.graphics.Color.WHITE,
                                                    android.graphics.Color.TRANSPARENT,
                                                    android.graphics.Color.TRANSPARENT,
                                                    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                                    android.graphics.Color.BLACK,
                                                    null,
                                                )
                                            )
                                        }
                                        keepScreenOn = playerVisible && !audioOnly && controller?.isPlaying == true
                                        videoGesture = PlayerGestures(this)
                                        playerView = this
                                        bindActions(this)
                                    }
                            },
                            onRelease = { view ->
                                view.danmaku.bind(null)
                                (view.videoGesture as? PlayerGestures)?.release()
                                view.videoGesture = null
                            },
                            update = { view ->
                                view.player = controller
                                view.danmaku.bind(controller)
                                view.keepScreenOn = playerVisible && !audioOnly && controller?.isPlaying == true
                                view.controlsLocked = locked
                                view.useController = !locked && !inPip
                                updateActions(view)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    if (audioOnly && !inPip)
                        Column(
                            Modifier.align(Alignment.Center).padding(bottom = CloudSpacing.smallPanel),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "♫",
                                style = CloudType.headlineLarge.copy(fontSize = 52.sp, lineHeight = 60.sp),
                                color = CloudBlue,
                            )
                            Text(
                                "正在听视频",
                                style = CloudType.titleMedium,
                                color = FixedColor.white,
                            )
                        }
                    if (locked && !inPip)
                        unlockSide?.let { side ->
                            val timeout =
                                LocalAccessibilityManager.current
                                    ?.calculateRecommendedTimeoutMillis(
                                        originalTimeoutMillis = 3000L,
                                        containsIcons = true,
                                        containsControls = true,
                                    ) ?: 3000L
                            LaunchedEffect(side, timeout) {
                                delay(timeout)
                                unlockSide = null
                            }
                            AndroidView(
                                factory = { context ->
                                    ImageButton(context).apply {
                                        id = R.id.player_unlock
                                        setImageResource(R.drawable.ic_player_unlock)
                                        setBackgroundResource(R.drawable.player_button)
                                        val inset =
                                            (12 * resources.displayMetrics.density).roundToInt()
                                        setPadding(inset, inset, inset, inset)
                                        contentDescription = "解锁"
                                        setOnClickListener { unlockControls() }
                                    }
                                },
                                modifier =
                                    Modifier.align(side.alignment)
                                        .padding(horizontal = CloudSpacing.lg)
                                        .size(CloudSpacing.touch),
                            )
                        }
                    if (hint.isNotBlank() && !inPip)
                        Text(
                            hint,
                            Modifier.align(Alignment.TopCenter)
                                .padding(top = CloudSpacing.illustration)
                                .background(FixedColor.black.copy(.75f), CloudShape.task)
                                .padding(horizontal = CloudSpacing.inset, vertical = CloudSpacing.md),
                            color = FixedColor.white,
                        )
                    pendingResume
                        ?.takeIf { !inPip && !locked }
                        ?.let { progress ->
                            Row(
                                Modifier.align(Alignment.TopCenter)
                                    .padding(top = CloudSpacing.illustration)
                                    .background(dev.jianpan.CloudColors.sheet.copy(.90f), CloudShape.task)
                            ) {
                                val seconds = progress.resumePosition() / 1000
                                CloudTextButton(
                                    onClick = {
                                        historySession?.finishRestore()
                                        controller?.seekTo(progress.resumePosition())
                                        pendingResume = null
                                    }
                                ) {
                                    Text(
                                        "继续上次播放 ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                                    )
                                }
                                CloudTextButton(
                                    onClick = {
                                        historySession?.finishRestore()
                                        controller?.let {
                                            historySession?.record(
                                                it.currentPosition,
                                                it.duration,
                                                false,
                                                true,
                                            )
                                        }
                                        pendingResume = null
                                    },
                                    color = CloudMuted,
                                ) {
                                    Text("忽略")
                                }
                            }
                        }
                    if ((!ready || resolving) && !inPip)
                        Row(
                            Modifier.align(Alignment.TopCenter)
                                .padding(top = CloudSpacing.md)
                                .background(dev.jianpan.CloudColors.sheet.copy(.80f), CloudShape.pill)
                                .padding(horizontal = CloudSpacing.control, vertical = CloudSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            CloudInlineLoadingDots(
                                color = dev.jianpan.CloudBlue,
                                dotSize = CloudSpacing.xs,
                            )
                            Text(
                                if (ready) "正在连接播放线路" else "正在加载播放器",
                                color = FixedColor.white,
                                style = CloudType.labelMedium,
                            )
                        }
                    panels
                        .lastOrNull()
                        ?.takeUnless { inPip }
                        ?.let { page ->
                            PlayerPanel(page, panels.size > 1, ::backPanel, ::closePanel) {
                                PanelContent(page)
                            }
                        }
                }
                if (error.isNotEmpty())
                    dev.jianpan.CloudDialog(
                        onDismissRequest = { error = "" },
                        title = { Text("播放提示", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = {
                            Text(
                                error,
                                Modifier.heightIn(max = CloudSpacing.menuMax)
                                    .verticalScroll(rememberScrollState()),
                                style = CloudType.bodyMedium,
                                color = CloudColors.primary,
                            )
                        },
                        confirmButton = {
                            ActionButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    error = ""
                                    routeErrors.clear()
                                    if (cloudNode != null) resolveRoute(0)
                                    else controller?.prepare()
                                },
                            ) {
                                Text("刷新重试")
                            }
                        },
                        dismissButton = {
                            ActionButton(
                                modifier = Modifier.fillMaxWidth(),
                                secondary = true,
                                onClick = { error = "" },
                            ) {
                                Text("关闭")
                            }
                        },
                    )
                if (!inPip) SleepExitDialog()
                LaunchedEffect(hint) {
                    if (hint.isNotBlank()) {
                        delay(1600)
                        hint = ""
                    }
                }
            }
        }
    }

    private fun toggleBackground() {
        if (audioOnly) hint = "仅音频模式需要后台播放"
        else background = !background
    }

    private fun autoOrient() {
        manualOrientation = false
        controller?.let { orient(it.videoSize) }
    }

    private fun placeLockButton(side: TapSide) {
        val holder =
            playerView?.findViewById<FrameLayout>(androidx.media3.ui.R.id.exo_center_controls)
                ?: return
        val params = holder.layoutParams as FrameLayout.LayoutParams
        val gravity = Gravity.CENTER_VERTICAL or side.gravity
        if (params.gravity != gravity) {
            params.gravity = gravity
            holder.layoutParams = params
        }
    }

    private fun lockControls() {
        unlockSide = null
        locked = true
        playerView?.hideController()
    }

    private fun unlockControls() {
        val side = unlockSide ?: return
        unlockSide = null
        locked = false
        hint = ""
        placeLockButton(side)
        playerView?.apply {
            useController = true
            showController()
        }
    }

    private fun bindActions(view: GesturePlayerView) =
        with(view) {
            fun click(id: Int, action: () -> Unit) =
                findViewById<View>(id).setOnClickListener { action() }
            click(R.id.player_back, ::exitPlayback)
            click(R.id.player_background, ::toggleBackground)
            click(R.id.player_audio) { applyAudioOnly(!audioOnly) }
            click(R.id.player_auto, ::autoOrient)
            click(R.id.player_pip, ::pip)
            click(R.id.player_info) { openPage(Panel.INFO) }
            click(R.id.player_more) { openPage(Panel.MENU) }
            click(R.id.player_speed) { openPage(Panel.SPEED) }
            click(R.id.player_tracks) { openPage(Panel.TRACKS) }
            click(R.id.player_danmaku) {
                if (danmakuSession.enabled && danmakuSession.comments.isEmpty()) openPage(Panel.DANMAKU)
                else danmakuSession.show(!danmakuSession.enabled)
            }
            findViewById<View>(R.id.player_danmaku).setOnLongClickListener {
                openPage(Panel.DANMAKU)
                true
            }
            click(R.id.player_quality) { openPage(Panel.ROUTE) }
            click(R.id.player_queue) { openPage(Panel.QUEUE) }
            click(R.id.player_previous) { switchTo(queueIndex - 1) }
            click(R.id.player_next) { switchTo(queueIndex + 1) }
            click(R.id.player_lock, ::lockControls)
            click(R.id.player_rotate, ::rotate)
            updateRemainingTime(this, controller?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            findViewById<androidx.media3.ui.PlayerControlView>(
                    androidx.media3.ui.R.id.exo_controller
                )
                .setProgressUpdateListener { ms, _ -> updateRemainingTime(this, ms) }
            findViewById<androidx.media3.ui.DefaultTimeBar>(
                    androidx.media3.ui.R.id.exo_progress
                )
                ?.addListener(
                    object : androidx.media3.ui.TimeBar.OnScrubListener {
                        override fun onScrubStart(
                            timeBar: androidx.media3.ui.TimeBar,
                            position: Long,
                        ) {
                            updateRemainingTime(this@with, position)
                        }

                        override fun onScrubMove(
                            timeBar: androidx.media3.ui.TimeBar,
                            position: Long,
                        ) {
                            updateRemainingTime(this@with, position)
                        }

                        override fun onScrubStop(
                            timeBar: androidx.media3.ui.TimeBar,
                            position: Long,
                            canceled: Boolean,
                        ) {
                            updateRemainingTime(
                                this@with,
                                if (canceled) controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
                                else position,
                            )
                        }
                    }
                )
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, _, oldRight, _ ->
                portraitPlayer = bottom - top >= right - left
                if (right - left != oldRight - oldLeft) adaptToolbar(view)
            }
        }

    private fun updateRemainingTime(view: PlayerView, positionMs: Long) {
        val remainingView = view.findViewById<TextView>(R.id.player_remaining) ?: return
        val total = controller?.duration ?: C.TIME_UNSET
        remainingView.text =
            if (total > 0L) "-" + playbackClock((total - positionMs).coerceAtLeast(0L))
            else "--:--"
    }

    private fun adaptToolbar(view: GesturePlayerView) =
        with(view) {
            val dp = width / resources.displayMetrics.density
            fun show(id: Int, yes: Boolean) {
                findViewById<View>(id).visibility = if (yes) View.VISIBLE else View.GONE
            }
            // Pin up to three optional actions on wide windows, one on a phone in portrait.
            val slots = if (dp >= 600) 3 else if (dp >= 320) 1 else 0
            val visiblePins = pins.take(slots)
            for ((index, id) in pinIds.withIndex()) show(id, index in visiblePins)
            val hasQueue = queue.size > 1
            show(R.id.player_danmaku, dp >= 270)
            show(R.id.player_previous, hasQueue && dp >= 420)
            show(R.id.player_next, hasQueue && dp >= 420)
            show(R.id.player_queue, hasQueue)
            show(R.id.player_quality, cloudNode != null && (dp >= 350 || !hasQueue))
            show(R.id.player_rotate, dp >= 320)
            show(R.id.player_speed, dp >= 245)
            for ((id, enabled) in
                listOf(
                    R.id.player_previous to (queueIndex > 0),
                    R.id.player_next to (queueIndex in 0 until queue.lastIndex),
                )) {
                findViewById<View>(id).apply {
                    isEnabled = enabled
                    alpha = if (enabled) 1f else .35f
                }
            }
        }

    private fun updateActions(view: GesturePlayerView) =
        with(view) {
            findViewById<TextView>(R.id.player_title).text =
                cloudNode?.name ?: intent.getStringExtra("title") ?: "音视频播放"
            findViewById<TextView>(R.id.player_speed).text = speedLabel(speed)
            val session = danmakuSession
            val enabled = session.enabled
            val loaded = session.comments.isNotEmpty()
            findViewById<TextView>(R.id.player_danmaku).apply {
                setTextColor(if (enabled && loaded) 0xFFA5BCFF.toInt() else android.graphics.Color.WHITE)
                alpha = if (enabled && loaded) 1f else .7f
                contentDescription = when {
                    !enabled -> "开启弹幕"
                    loaded -> "关闭弹幕"
                    else -> "弹幕设置"
                }
            }
            danmaku.update(
                session.comments, session.style, session.offsetMs,
                playerVisible && enabled && !audioOnly && (!inPip || session.style.inPip),
            )
            updateRemainingTime(this, controller?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            fun toggle(id: Int, on: Boolean) {
                findViewById<ImageButton>(id).apply {
                    isSelected = on
                    setColorFilter(if (on) 0xFFA5BCFF.toInt() else android.graphics.Color.WHITE)
                }
            }
            toggle(R.id.player_background, backgroundPlayback)
            toggle(R.id.player_audio, audioOnly)
            findViewById<View>(R.id.player_audio).contentDescription =
                if (audioOnly) "恢复视频" else "仅音频"
            view.resizeMode = this@PlayerActivity.resizeMode
            findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)?.apply {
                scaleX = if (inPip) 1f else zoom
                scaleY = if (inPip) 1f else zoom
            }
            subtitleView?.setFractionalTextSize(
                androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleSize
            )
            adaptToolbar(view)
        }

    private fun switchTo(index: Int) {
        val node = queue.getOrNull(index) ?: return
        val c = controller ?: return
        if (node.path == cloudNode?.path || exitRequested) return
        if ((application as CloudApp).session.accountId() != playbackOwner) {
            exitPlayback()
            return
        }
        val old = historySession
        if (
            c.currentMediaItem?.requestMetadata?.extras?.getString("historyId") == old?.id &&
                c.duration > 0
        )
            old?.record(c.currentPosition, c.duration, c.playbackState == Player.STATE_ENDED, true)
        restoreJob?.cancel()
        resumeAfterRoute = true
        c.pause()
        c.stop()
        c.clearMediaItems()
        closePanel()
        forcedRoutes = null
        refreshedRoute = -1
        routeErrors.clear()
        routeIndex = -1
        error = ""
        resolvedSource = null
        baseItem = null
        subtitle = null
        selectSubtitle = false
        pendingResume = null
        resumePosition = 0
        userSought = false
        playbackStarted = false
        zoom = 1f
        cloudNode = node
        danmakuSession.select(node)
        beginHistory()
        resolveRoute(0)
    }

    private fun withSubtitle(item: MediaItem): MediaItem =
        subtitle?.let { item.buildUpon().setSubtitleConfigurations(listOf(it)).build() } ?: item

    private fun subtitleConfig(uri: Uri, label: String, mime: String) =
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLabel(label)
            .setId("user-caption")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()

    private fun itemKey() = cloudNode?.path ?: intent.getStringExtra("url")

    private fun finishSubtitlePicker() {
        if (
            resumeAfterPicker &&
                subtitleFor == itemKey() &&
                (playerVisible || backgroundPlayback) &&
                !exitRequested
        )
            controller?.play()
        resumeAfterPicker = false
    }

    private fun loadSubtitle(uri: Uri, key: String?) {
        if (uri.scheme != "content" || key == null || key != itemKey()) {
            finishSubtitlePicker()
            return
        }
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val name =
                        contentResolver
                            .query(
                                uri,
                                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                                null,
                                null,
                                null,
                            )
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                            .orEmpty()
                    val mime =
                        when (name.substringAfterLast('.').lowercase(java.util.Locale.ROOT)) {
                            "srt" -> MimeTypes.APPLICATION_SUBRIP
                            "vtt" -> MimeTypes.TEXT_VTT
                            "ssa",
                            "ass" -> MimeTypes.TEXT_SSA
                            "ttml",
                            "dfxp" -> MimeTypes.APPLICATION_TTML
                            else -> error("请选择 SRT、VTT、SSA、ASS 或 TTML 字幕")
                        }
                    require(contentResolver.openInputStream(uri)?.use { it.read() != -1 } == true) {
                        "无法读取字幕文件"
                    }
                    subtitleConfig(uri, name, mime)
                }
            }
            if (key != itemKey() || exitRequested) return@launch
            val config = result.getOrElse {
                hint = it.message ?: "无法读取字幕文件"
                finishSubtitlePicker()
                return@launch
            }
            val c = controller ?: return@launch
            val base =
                baseItem
                    ?: run {
                        finishSubtitlePicker()
                        return@launch
                    }
            if (base.localConfiguration == null || resolving) {
                hint = "请在线路就绪后重新选择字幕"
                finishSubtitlePicker()
                return@launch
            }
            subtitle = config
            selectSubtitle = true
            val resume = c.playWhenReady || resumeAfterPicker
            resumeAfterPicker = false
            c.trackSelectionParameters =
                c.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            c.setMediaItem(withSubtitle(base), c.currentPosition.coerceAtLeast(0))
            c.prepare()
            c.playWhenReady = resume && (playerVisible || backgroundPlayback)
            closePanel()
        }
    }

    private var resumeAfterPicker = false

    private fun pickSubtitle() {
        subtitleFor = itemKey()
        resumeAfterPicker = controller?.playWhenReady == true
        runCatching { document.launch(arrayOf("*/*")) }.onFailure { hint = "当前设备没有文件选择器" }
    }

    private val pinIds =
        listOf(
            R.id.player_tracks,
            R.id.player_pip,
            R.id.player_audio,
            R.id.player_background,
            R.id.player_auto,
            R.id.player_info,
        )
    private val pinLabels = listOf("音轨与字幕", "画中画", "仅音频", "后台播放", "自动方向", "视频信息")
    private var pins by mutableStateOf(listOf(0, 1, 2))

    @Composable
    private fun PanelContent(page: Panel) {
        val c = controller
        when (page) {
            Panel.MENU -> {
                fun link(label: String, icon: Int, dest: Panel) =
                    PlayerTile(label, icon) { go(dest) }
                fun action(label: String, icon: Int, active: Boolean = false, run: () -> Unit) =
                    PlayerTile(label, icon, active) {
                        closePanel()
                        run()
                    }
                PlayerTiles(
                    buildList {
                        add(link("播放速度", R.drawable.ic_player_speed, Panel.SPEED))
                        add(link("画面比例", R.drawable.ic_player_scale, Panel.SIZE))
                        add(link("音轨与字幕", R.drawable.ic_player_tracks, Panel.TRACKS))
                        add(link("弹幕设置", R.drawable.ic_player_danmaku, Panel.DANMAKU))
                        if (cloudNode != null)
                            add(link("画质与线路", R.drawable.ic_player_quality, Panel.ROUTE))
                        if (queue.size > 1)
                            add(link("播放列表", R.drawable.ic_player_queue, Panel.QUEUE))
                        if (cloudNode != null)
                            add(link("播放标记", R.drawable.ic_player_mark, Panel.MARKS))
                        add(link("播放方式", R.drawable.ic_player_repeat, Panel.MODE))
                        add(link("睡眠定时", R.drawable.ic_player_timer, Panel.TIMER))
                        add(action("画中画", R.drawable.ic_player_pip, run = ::pip))
                        add(
                            action(
                                if (audioOnly) "恢复视频" else "仅音频",
                                R.drawable.ic_player_audio,
                                audioOnly,
                            ) {
                                applyAudioOnly(!audioOnly)
                            }
                        )
                        add(
                            action(
                                "后台播放",
                                R.drawable.ic_player_background,
                                backgroundPlayback,
                                ::toggleBackground,
                            )
                        )
                        add(
                            action(if (muted) "取消静音" else "静音", R.drawable.ic_player_mute, muted) {
                                c?.volume = if (muted) 1f else 0f
                            }
                        )
                        add(action("旋转", R.drawable.ic_player_rotate, run = ::rotate))
                        add(
                            action(
                                "自动方向",
                                R.drawable.ic_player_auto,
                                !manualOrientation,
                                ::autoOrient,
                            )
                        )
                        add(action("锁定", R.drawable.ic_player_lock, run = ::lockControls))
                        if (c?.isCurrentMediaItemSeekable == true) {
                            add(action("快退 10 秒", R.drawable.ic_player_rewind) { c.seekBack() })
                            add(action("快进 10 秒", R.drawable.ic_player_forward) { c.seekForward() })
                        }
                        add(link("手势设置", R.drawable.ic_player_gesture, Panel.GESTURES))
                        add(link("快捷按钮", R.drawable.ic_player_more, Panel.PINS))
                        add(link("视频信息", R.drawable.ic_player_info, Panel.INFO))
                    }
                )
            }
            Panel.DANMAKU -> DanmakuPanel(danmakuSession, portraitPlayer) {
                danmakuFor = itemKey()
                resumeAfterPicker = controller?.playWhenReady == true
                runCatching { danmakuPicker.launch(arrayOf("*/*")) }.onFailure {
                    danmakuFor = null
                    resumeAfterPicker = false
                    hint = "当前设备没有文件选择器"
                }
            }
            Panel.SPEED -> {
                for (row in
                    listOf(.25f, .5f, .75f, 1f, 1.2f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
                        .chunked(3)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                    ) {
                        for (value in row) CloudChip(
                            label = speedLabel(value),
                            selected = abs(speed - value) < .01,
                            modifier = Modifier.weight(1f),
                        ) {
                            c?.setPlaybackSpeed(value)
                            closePanel()
                        }
                    }
                }
                CloudMenuNote("长按画面临时加速，松手恢复原速")
            }
            Panel.ROUTE -> {
                CloudMenuChoice("自动", forcedRoutes == null, "优先原画，失败时尝试流畅转码") { selectRoutes(null) }
                val originals = defaultRoutes.filter { !it.transcode }
                if (originals.isNotEmpty())
                    CloudMenuChoice("仅原画", forcedRoutes == originals, "依次尝试原文件接口") {
                        selectRoutes(originals)
                    }
                defaultRoutes.forEach { r ->
                    CloudMenuChoice(r.label, forcedRoutes == listOf(r)) { selectRoutes(listOf(r)) }
                }
            }
            Panel.TRACKS -> {
                CloudMenuLink("音轨") { go(Panel.AUDIO) }
                CloudMenuLink("字幕") { go(Panel.SUBTITLE) }
            }
            Panel.AUDIO,
            Panel.SUBTITLE -> {
                TrackChoices(
                    tracks,
                    selection,
                    canSelectTracks,
                    if (page == Panel.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT,
                    ::selectTrack,
                )
                if (page == Panel.SUBTITLE) {
                    CloudInsetDivider()
                    CloudMenuLink("打开外挂字幕", subtitle?.label ?: "SRT、VTT、SSA、ASS、TTML") {
                        pickSubtitle()
                    }
                    CloudMenuNote("字幕字号")
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        listOf("小" to .8f, "标准" to 1f, "大" to 1.35f).forEach { (label, size) ->
                            CloudChip(
                                label = label,
                                selected = subtitleSize == size,
                            ) {
                                subtitleSize = size
                                options.edit().putFloat("subtitleSize", size).apply()
                            }
                        }
                    }
                }
            }
            Panel.SIZE -> {
                for ((label, mode) in listOf("适应屏幕" to 0, "裁剪铺满" to 4, "拉伸填满" to 3)) {
                    CloudMenuChoice(label, resizeMode == mode && zoom == 1f) {
                        resizeMode = mode
                        zoom = 1f
                        options.edit().putInt("resizeMode", mode).apply()
                        closePanel()
                    }
                }
                CloudMenuNote("双指捏合可自由缩放；选择比例可重置缩放")
            }
            Panel.MODE -> {
                fun change(loop: Boolean, next: Boolean) {
                    c?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    sequence = next
                    options.edit().putBoolean("sequence", next).apply()
                    closePanel()
                }
                CloudMenuChoice("播完停止", !repeating && (!sequence || queue.size < 2)) {
                    change(false, false)
                }
                CloudMenuChoice("单集循环", repeating) { change(true, false) }
                CloudMenuChoice(
                    "顺序连播",
                    !repeating && sequence && queue.size > 1,
                    "按列表顺序播放，到最后一集停止",
                    enabled = queue.size > 1,
                ) {
                    change(false, true)
                }
            }
            Panel.TIMER -> SleepTimerOptions(sleepTimeLeft(), ::closePanel)
            Panel.QUEUE -> {
                // Only compose nearby entries even when a paged cloud folder contains thousands of
                // videos.
                val current = queueIndex
                var start by
                    remember(current) { mutableIntStateOf(current.coerceAtLeast(0) / 30 * 30) }
                if (start > 0) CloudMenuLink("前 30 项") { start -= 30 }
                queue.drop(start).take(30).forEachIndexed { n, item ->
                    CloudMenuChoice(
                        item.name,
                        start + n == current,
                        if (start + n == current) "正在播放" else "",
                    ) {
                        if (current == start + n) closePanel() else switchTo(start + n)
                    }
                }
                if (start + 30 < queue.size) CloudMenuLink("后 30 项") { start += 30 }
            }
            Panel.GESTURES -> {
                CloudMenuNote("双击画面")
                listOf("全屏暂停或继续" to false, "两侧跳转 10 秒，中间暂停" to true).forEach { (label, zones) ->
                    CloudMenuChoice(label, zonedTap == zones) {
                        zonedTap = zones
                        options.edit().putBoolean("zonedTap", zones).apply()
                    }
                }
                CloudMenuNote("左右滑动跳转进度；左侧上下滑动调亮度，右侧调音量。长按临时倍速，双指捏合缩放画面。")
            }
            Panel.PINS -> {
                CloudMenuNote("按选择顺序排列。窄屏显示第一个，宽屏最多显示三个。")
                pinLabels.forEachIndexed { i, label ->
                    CloudMenuChoice(
                        label,
                        i in pins,
                        if (i in pins) "第 ${pins.indexOf(i) + 1} 位" else "",
                        enabled = i in pins || pins.size < 3,
                    ) {
                        pins = if (i in pins) pins - i else pins + i
                        options.edit().putString("pins", pins.joinToString(",")).apply()
                    }
                }
            }
            Panel.MARKS -> PlaybackMarks(playbackOwner, cloudNode, c, ::closePanel)
            Panel.INFO -> VideoInfo()
        }
    }

    private fun speedLabel(value: Float) = "${value.toString().removeSuffix(".0")}×"

    @Composable
    private fun VideoInfo() {
        val diagnostics by VideoDiagnostics.state.collectAsState()
        val c = controller
        val v = c?.videoSize
        val tracks =
            c?.currentTracks
                ?.groups
                ?.flatMap { g ->
                    (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) }
                }
                .orEmpty()
        Column(
            Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.smallIcon),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            if ((application as CloudApp).is115) {
                Text(
                    VideoDiagnostics.describe(
                        this@PlayerActivity,
                        HdrMode.parse(
                            getSharedPreferences("settings", 0).getString("hdrMode", null)
                        ),
                        diagnostics,
                    ),
                    style = CloudType.bodyMedium,
                    color = FixedColor.white,
                )
                CloudInsetDivider()
            }
            Text(
                "名称：${cloudNode?.name ?: intent.getStringExtra("title")}\n线路：${routes.getOrNull(routeIndex)?.label ?: "播放"}\n分辨率：${v?.width ?: 0} × ${v?.height ?: 0}\n时长：${(c?.duration ?: 0).coerceAtLeast(0) / 1000} 秒\n进度记录：${historySession?.status ?: "本次播放"}\n${tracks.joinToString("\n") { "${it.sampleMimeType.orEmpty()}  ${it.codecs.orEmpty()}" }}",
                style = CloudType.bodyMedium,
                color = FixedColor.white,
            )
        }
    }

    private fun selectRoutes(selected: List<PlaybackRoute>?) {
        closePanel()
        resumePosition = controller?.currentPosition?.coerceAtLeast(0) ?: 0
        if (!resolving) resumeAfterRoute = controller?.playWhenReady ?: true
        controller?.pause()
        forcedRoutes = selected
        routeErrors.clear()
        resolveRoute(0)
    }

    private fun selectTrack(
        type: Int,
        group: Tracks.Group? = null,
        index: Int = 0,
        disabled: Boolean = false,
    ) {
        val c = controller ?: return
        if (!c.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return
        if (group != null && (group !in c.currentTracks.groups || !group.isTrackSupported(index))) {
            hint = "轨道已更新或不受支持，请重新选择"
            return
        }
        val builder =
            c.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(type)
                .setTrackTypeDisabled(type, disabled)
        if (group != null)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        c.trackSelectionParameters = builder.build()
        selection = c.trackSelectionParameters
        closePanel()
    }

    private fun playPrepared(c: MediaController, data: JSONObject) {
        val route = PlaybackRoute.valueOf(data.getString("route"))
        routeIndex = routes.indexOf(route).coerceAtLeast(0)
        val extras =
            Bundle().apply {
                putString("historyId", historySession?.id)
                putString("userAgent", data.getString("userAgent"))
                putString("referer", data.getString("referer"))
                putString("mediaAuthId", data.optString("mediaAuthId"))
                putStringArray("routes", routes.map { it.name }.toTypedArray())
                putString("cloudPath", cloudNode!!.path)
                putLong("cloudFileId", cloudNode!!.id)
                putString(
                    "owner",
                    playbackOwner,
                )
                putInt("routeIndex", routeIndex)
            }
        val item =
            MediaItem.Builder()
                .setUri(data.getString("url"))
                .setMimeType(data.optString("mime").takeIf { it.isNotBlank() && it != "null" })
                .setMediaId(cloudNode!!.path + ":" + route.name)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(extras).build())
                .setMediaMetadata(mediaMetadata(cloudNode!!))
                .build()
        baseItem = item
        c.setMediaItem(withSubtitle(item), resumePosition)
        c.prepare()
        c.playWhenReady = playerVisible || backgroundPlayback
    }

    private fun mediaMetadata(node: Node) =
        MediaMetadata.Builder()
            .setTitle(node.name)
            .setArtworkUri(node.thumbnail.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .build()

    private fun rotate() {
        manualOrientation = true
        requestedOrientation =
            if (resources.configuration.orientation == 2)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun resolveRoute(start: Int) {
        val node = cloudNode ?: return
        val version = ++resolveVersion
        resolveJob?.cancel()
        resolving = true
        error = ""
        val app = application as CloudApp
        val playbackHttp =
            app.http
                .newBuilder()
                .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        val api = app.api.withClient(playbackHttp)
        resolveJob = lifecycleScope.launch {
            try {
                val choice = cloudIo {
                    PlaybackResolver(playbackHttp).resolve(routes, start) { route ->
                        check(app.session.accountId() == playbackOwner) {
                            "账号已切换，请重新打开文件"
                        }
                        val source = api.playbackSource(node, route)
                        val preferred = app.playbackHints.userAgent(playbackOwner, node, route)
                        if (preferred != null && !source.fixedUserAgent)
                            source.copy(userAgent = preferred)
                        else source
                    }
                }
                routeErrors.addAll(choice.failures)
                routeIndex = choice.index
                val source = choice.source
                resolvedSource = source
                check((application as CloudApp).session.accountId() == playbackOwner) {
                    "账号已切换，请重新打开文件"
                }
                val extras =
                    Bundle().apply {
                        putString("historyId", historySession?.id)
                        putString("userAgent", source.userAgent)
                        putString("referer", source.referer)
                        putString("mediaAuthId", app.mediaAuths.put(source.mediaAuth))
                        putStringArray("routes", routes.map { it.name }.toTypedArray())
                        putString("cloudPath", node.path)
                        putLong("cloudFileId", node.id)
                        putString(
                            "owner",
                            playbackOwner,
                        )
                        putInt("routeIndex", routeIndex)
                    }
                val item =
                    MediaItem.Builder()
                        .setUri(source.url)
                        .setMimeType(source.mime)
                        .setMediaId(node.path + ":" + routes[routeIndex].name)
                        .setRequestMetadata(
                            MediaItem.RequestMetadata.Builder().setExtras(extras).build()
                        )
                        .setMediaMetadata(mediaMetadata(node))
                        .build()
                controller?.let { c ->
                    baseItem = item
                    c.setMediaItem(withSubtitle(item), resumePosition)
                    c.prepare()
                    c.playWhenReady = resumeAfterRoute && (playerVisible || backgroundPlayback)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (version == resolveVersion) error = requestError(e, "无法获取播放线路")
            } finally {
                if (version == resolveVersion) resolving = false
            }
        }
    }

    override fun onStart() {
        super.onStart()
        playerVisible = true
        playerView?.keepScreenOn = !audioOnly && controller?.isPlaying == true
        if (cloudNode != null && (application as CloudApp).session.accountId() != playbackOwner)
            exitPlayback()
    }

    private fun applyAudioOnly(enabled: Boolean) {
        audioOnly = enabled
        controller?.let { c ->
            c.trackSelectionParameters =
                c.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
                    .build()
        }
    }

    private fun orient(size: VideoSize) {
        if (manualOrientation || isInPictureInPictureMode || size.width <= 0 || size.height <= 0)
            return
        // Large Android 16 windows may ignore orientation requests; the video still fits the
        // window.
        requestedOrientation =
            if (size.width * size.pixelWidthHeightRatio > size.height)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }

    private fun exitPlayback() {
        exitRequested = true
        ++resolveVersion
        resolveJob?.cancel()
        PlaybackService.endPlayback(this)
        finish()
    }

    private fun pip() {
        if (audioOnly) {
            hint = "恢复视频后可进入画中画"
            return
        }
        val v = controller?.videoSize
        val ratio =
            if (v != null && v.width > 0 && v.height > 0)
                (v.width.toFloat() / v.height).coerceIn(.42f, 2.38f)
            else 16f / 9
        runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
                    .build()
            )
        }
            .onFailure { hint = "当前设备暂不支持画中画" }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (inPip) closePanel()
    }

    override fun onStop() {
        super.onStop()
        playerVisible = false
        playerView?.keepScreenOn = false
        if (!backgroundPlayback && !isInPictureInPictureMode) controller?.pause()
    }

    override fun saveContent(outState: Bundle) {
        outState.putString("currentNode", cloudNode?.json()?.toString())
        outState.putBoolean("resumeAfterPicker", resumeAfterPicker)
        outState.putString("danmakuFor", danmakuFor)
        outState.putString("danmakuUri", danmakuSession.manualUri?.toString())
        outState.putString("subtitleFor", subtitleFor)
        subtitle?.let {
            outState.putString("subtitleUri", it.uri.toString())
            outState.putString("subtitleName", it.label)
            outState.putString("subtitleMime", it.mimeType)
        }
        outState.putBoolean("background", background)
        outState.putBoolean("audio", audioOnly)
        outState.putBoolean("manualOrientation", manualOrientation)
        outState.putInt("orientation", requestedOrientation)
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        playerView?.danmaku?.bind(null)
        playerView?.player = null
        if (::future.isInitialized) MediaController.releaseFuture(future)
        if (isFinishing && !backgroundPlayback) PlaybackService.endPlayback(this)
        super.onDestroy()
    }

    private inner class PlayerGestures(private val view: View) : View.OnTouchListener {
        private var x = 0f
        private var y = 0f
        private var boosting = false
        private var moving = false
        private var horizontal = false
        private var seekStart = 0L
        private var seekDuration = 0L
        private var seekTarget: Long? = null
        private val touchSlop = ViewConfiguration.get(this@PlayerActivity).scaledTouchSlop
        private var prior = 1f
        private var initialVolume = 0
        private var initialBrightness = .5f
        private val handler = android.os.Handler(mainLooper)
        private val holdDelayMs = 350L

        private fun acceptsTaps() = playerVisible && !inPip && panels.isEmpty() && view.isAttachedToWindow

        private val taps =
            GestureDetector(
                    this@PlayerActivity,
                    object : GestureDetector.SimpleOnGestureListener() {
                        override fun onDown(e: MotionEvent) = true

                        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                            if (!acceptsTaps()) return false
                            val side = if (e.x < view.width / 2f) TapSide.LEFT else TapSide.RIGHT
                            if (locked) {
                                unlockSide = if (unlockSide == side) null else side
                                return true
                            }
                            if (playerView?.isControllerFullyVisible == false) placeLockButton(side)
                            return view.performClick()
                        }

                        override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                            if (locked || e.actionMasked != MotionEvent.ACTION_UP || !acceptsTaps())
                                return false
                            val player = controller ?: return false
                            if (zonedTap && (e.x < view.width * .33f || e.x > view.width * .67f)) {
                                if (!player.isCurrentMediaItemSeekable) {
                                    hint = "当前视频不支持跳转"
                                    return true
                                }
                                if (e.x < view.width / 2) {
                                    player.seekBack()
                                    hint = "快退 10 秒"
                                } else {
                                    player.seekForward()
                                    hint = "快进 10 秒"
                                }
                                return true
                            }
                            return Util.handlePlayPauseButtonAction(player)
                        }
                    },
                )
                .apply { setIsLongpressEnabled(false) }

        private fun cancelTaps(event: MotionEvent? = null) {
            val time = SystemClock.uptimeMillis()
            val cancel =
                if (event == null)
                    MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                else MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            taps.onTouchEvent(cancel)
            cancel.recycle()
        }

        private var multiple = false
        private val scale =
            ScaleGestureDetector(
                    this@PlayerActivity,
                    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        override fun onScale(detector: ScaleGestureDetector): Boolean {
                            zoom = (zoom * detector.scaleFactor).coerceIn(.5f, 3f)
                            hint = "缩放 ${(zoom * 100).roundToInt()}%"
                            return true
                        }
                    },
                )
                .apply { isQuickScaleEnabled = false }

        fun release() {
            if (boosting) controller?.setPlaybackSpeed(prior)
            boosting = false
            handler.removeCallbacks(boost)
            cancelTaps()
        }

        private val boost = Runnable {
            if (!locked && !moving) {
                prior = controller?.playbackParameters?.speed ?: 1f
                boosting = true
                playerView?.hideController()
                controller?.setPlaybackSpeed(2f)
                hint = "2.0×"
            }
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            if (inPip || panels.isNotEmpty()) return true
            if (locked) {
                // Only confirmed taps may reveal the unlock action. Discard holds and pinches.
                if (
                    e.pointerCount > 1 ||
                        e.actionMasked == MotionEvent.ACTION_UP &&
                            e.eventTime - e.downTime >= holdDelayMs
                )
                    cancelTaps(e)
                else taps.onTouchEvent(e)
                return true
            }
            if (e.actionMasked == MotionEvent.ACTION_DOWN) multiple = false
            if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                multiple = true
                release()
                seekTarget = null
                playerView?.hideController()
            }
            scale.onTouchEvent(e)
            if (multiple) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    taps.onTouchEvent(e)
                    x = e.x
                    y = e.y
                    moving = false
                    boosting = false
                    horizontal = false
                    seekTarget = null
                    seekStart = controller?.currentPosition?.coerceAtLeast(0) ?: 0L
                    seekDuration = controller?.duration ?: C.TIME_UNSET
                    initialVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    initialBrightness = window.attributes.screenBrightness.takeIf { it >= 0 } ?: .5f
                    handler.postDelayed(boost, holdDelayMs)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    taps.onTouchEvent(e)
                    val dx = e.x - x
                    val dy = y - e.y
                    if (boosting) {
                        val speed =
                            gestureSpeed(dx, v.width.toFloat(), resources.displayMetrics.density)
                        controller?.setPlaybackSpeed(speed)
                        hint = String.format(java.util.Locale.ROOT, "%.1f×", speed)
                    } else {
                        if (!moving && maxOf(abs(dx), abs(dy)) > touchSlop) {
                            moving = true
                            horizontal = abs(dx) > abs(dy)
                            handler.removeCallbacks(boost)
                            if (horizontal) playerView?.hideController()
                        }
                        if (!moving) return true
                        if (horizontal) {
                            if (
                                seekDuration > 0 && controller?.isCurrentMediaItemSeekable == true
                            ) {
                                val change =
                                    (dx / v.width.coerceAtLeast(1) * minOf(seekDuration, 120_000L))
                                        .roundToLong()
                                val target = (seekStart + change).coerceIn(0L, seekDuration)
                                seekTarget = target
                                val seconds = (target - seekStart) / 1000
                                hint =
                                    "${if (seconds >= 0) "快进 +" else "快退 "}${seconds}秒  " +
                                        "${formatPosition(target)} / ${formatPosition(seekDuration)}"
                            } else hint = "当前视频暂不支持拖动进度"
                        } else if (x < v.width / 2) {
                            val b = (initialBrightness + dy / v.height).coerceIn(.02f, 1f)
                            window.attributes = window.attributes.apply { screenBrightness = b }
                            hint = "亮度 ${(b*100).roundToInt()}%"
                        } else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val vol =
                                (initialVolume + dy / v.height * max).roundToInt().coerceIn(0, max)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
                            hint = "音量 ${vol*100/max.coerceAtLeast(1)}%"
                        }
                    }
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(boost)
                    if (boosting) {
                        controller?.setPlaybackSpeed(prior)
                        hint = ""
                    } else if (moving && horizontal) {
                        if (e.actionMasked == MotionEvent.ACTION_UP)
                            seekTarget?.let { controller?.seekTo(it) }
                        hint = ""
                    }
                    if (
                        !moving &&
                            !boosting &&
                            e.actionMasked == MotionEvent.ACTION_UP &&
                            e.eventTime - e.downTime < holdDelayMs
                    )
                        taps.onTouchEvent(e)
                    else cancelTaps(e)
                    boosting = false
                }
                else -> taps.onTouchEvent(e)
            }
            return true
        }

        private fun formatPosition(position: Long): String {
            val seconds = position / 1000
            return if (seconds >= 3600)
                String.format(
                    java.util.Locale.ROOT,
                    "%d:%02d:%02d",
                    seconds / 3600,
                    seconds / 60 % 60,
                    seconds % 60,
                )
            else String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TrackChoices(
    tracks: Tracks,
    selection: TrackSelectionParameters,
    available: Boolean,
    type: Int,
    select: (Int, Tracks.Group?, Int, Boolean) -> Unit,
) {
    val resources = LocalContext.current.resources
    val names = remember(resources) { DefaultTrackNameProvider(resources) }
    val label = if (type == C.TRACK_TYPE_AUDIO) "音轨" else "字幕"
    val groups = tracks.groups.filter { it.type == type }
    val disabled = selection.disabledTrackTypes.contains(type)
    val automatic = !disabled && selection.overrides.values.none { it.type == type }
    CloudMenuChoice("自动$label", automatic, enabled = available) {
        select(type, null, 0, false)
    }
    if (type == C.TRACK_TYPE_TEXT)
        CloudMenuChoice("关闭字幕", disabled, enabled = available) {
            select(type, null, 0, true)
        }
    var number = 0
    groups.forEach { group ->
        for (index in 0 until group.length) {
            number++
            val format = group.getTrackFormat(index)
            val supported = group.isTrackSupported(index)
            val language =
                format.language
                    ?.takeIf { it.isNotBlank() && it != "und" }
                    ?.let {
                        java.util.Locale.forLanguageTag(it)
                            .getDisplayLanguage(java.util.Locale.SIMPLIFIED_CHINESE)
                    }
                    .orEmpty()
            val description =
                listOf(language, format.label.orEmpty())
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            val title = "$label $number" + if (description.isBlank()) "" else " · $description"
            CloudMenuChoice(
                title,
                !disabled && group.isTrackSelected(index),
                names.getTrackName(format) + if (!supported) " · 当前设备不支持" else "",
                enabled = available && supported,
            ) {
                select(type, group, index, false)
            }
        }
    }
    if (groups.isEmpty())
        CloudMenuNote(if (type == C.TRACK_TYPE_TEXT) "当前线路没有提供内嵌字幕轨道" else "当前线路没有提供音频轨道")
}
