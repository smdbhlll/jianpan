package dev.jianpan.playback

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.util.Rational
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.*
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import dev.jianpan.CloudApp
import dev.jianpan.R
import dev.jianpan.core.Node
import dev.jianpan.core.PlaybackResolver
import dev.jianpan.core.PlaybackRoute
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private lateinit var future: ListenableFuture<MediaController>
    private var playerView: PlayerView? = null
    private var background by mutableStateOf(false)
    private var audioOnly by mutableStateOf(false)
    // Audio-only temporarily enables background playback without overwriting the preference.
    private val backgroundPlayback
        get() = background || audioOnly

    private var locked by mutableStateOf(false)
    private var ready by mutableStateOf(false)
    private var inPip by mutableStateOf(false)
    private var hint by mutableStateOf("")
    private var error by mutableStateOf("")
    private var information by mutableStateOf(false)
    private var trackMenu by mutableStateOf(false)
    private var tracks by mutableStateOf(Tracks.EMPTY)
    private var selection by mutableStateOf(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT)
    private var canSelectTracks by mutableStateOf(false)
    private var manualOrientation = false
    private val cloudNode by lazy {
        intent.getStringExtra("node")?.let { Node.from(JSONObject(it)) }
    }
    private val prepared by lazy { intent.getStringExtra("prepared")?.let(::JSONObject) }
    private val playbackOwner by lazy {
        intent.getStringExtra("owner") ?: (application as CloudApp).session.accountId()
    }
    private val defaultRoutes by lazy {
        cloudNode
            ?.let { PlaybackRoute.forFile(it, intent.getBooleanExtra("compatible", false)) }
            .orEmpty()
    }
    private var forcedRoutes: List<PlaybackRoute>? = null
    private val routes
        get() = forcedRoutes ?: defaultRoutes

    private var speedMenu by mutableStateOf(false)
    private var speed by mutableFloatStateOf(1f)
    private var routeIndex by mutableIntStateOf(-1)
    private var resolving by mutableStateOf(false)
    private var routeMenu by mutableStateOf(false)
    private var resolveJob: Job? = null
    private var resolveVersion = 0
    private var refreshedRoute = -1
    private var refreshedAt = 0L
    private var visible = false
    private var exitRequested = false
    private var resumePosition = 0L
    private val routeErrors = mutableListOf<String>()
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Freeze the owner before starting any asynchronous resolution or service connection.
        playbackOwner
        if (!dev.jianpan.BuildConfig.DEBUG && cloudNode == null) {
            finish()
            return
        }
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
                    cloudNode?.video == true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
                            val extras = current!!.requestMetadata.extras!!
                            forcedRoutes =
                                extras.getStringArray("routes")?.map { PlaybackRoute.valueOf(it) }
                            routeIndex = extras.getInt("routeIndex", 0)
                            orient(c.videoSize)
                        } else if (prepared != null) playPrepared(c, prepared!!)
                        else resolveRoute(0)
                    } else if (dev.jianpan.BuildConfig.DEBUG) {
                        // Private activity test fixtures exercise the decoder; no local-file picker
                        // or exported entry exists.
                        intent.getStringExtra("url")?.let { url ->
                            c.setMediaItem(
                                MediaItem.Builder()
                                    .setUri(url)
                                    .setMediaId(url)
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(intent.getStringExtra("title"))
                                            .build()
                                    )
                                    .build()
                            )
                            c.prepare()
                            c.play()
                        }
                    }
                    applyAudioOnly(audioOnly)
                }
                    .onFailure { error = "无法连接播放器：${it.message}" }
            },
            ContextCompat.getMainExecutor(this),
        )
        setContent {
            MaterialTheme(
                colorScheme =
                    darkColorScheme(primary = Color(0xFFA5BCFF), surface = Color(0xFF191C24))
            ) {
                BackHandler(enabled = true) {
                    if (locked) hint = "已锁定，请先解锁" else exitPlayback()
                }
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    if (ready)
                        AndroidView(
                            factory = { context ->
                                (LayoutInflater.from(context).inflate(R.layout.cloud_player, null)
                                        as GesturePlayerView)
                                    .apply {
                                        player = controller
                                        keepScreenOn = true
                                        videoGesture = PlayerGestures()
                                        playerView = this
                                        findViewById<View>(R.id.player_back).setOnClickListener {
                                            exitPlayback()
                                        }
                                        findViewById<View>(R.id.player_background)
                                            .setOnClickListener {
                                                if (audioOnly) hint = "仅音频模式需要后台播放"
                                                else {
                                                    this@PlayerActivity.background =
                                                        !this@PlayerActivity.background
                                                    hint =
                                                        if (this@PlayerActivity.background)
                                                            "后台播放已开启"
                                                        else "后台播放已关闭"
                                                }
                                            }
                                        findViewById<View>(R.id.player_audio).setOnClickListener {
                                            applyAudioOnly(!audioOnly)
                                        }
                                        findViewById<View>(R.id.player_pip).setOnClickListener {
                                            pip()
                                        }
                                        findViewById<View>(R.id.player_auto).setOnClickListener {
                                            manualOrientation = false
                                            controller?.let { orient(it.videoSize) }
                                            hint = "自动方向已开启"
                                        }
                                        findViewById<View>(R.id.player_info).setOnClickListener {
                                            information = true
                                        }
                                        findViewById<View>(R.id.player_tracks).setOnClickListener {
                                            trackMenu = true
                                        }
                                        findViewById<View>(R.id.player_quality).setOnClickListener {
                                            routeMenu = true
                                        }
                                        findViewById<View>(R.id.player_speed).setOnClickListener {
                                            speedMenu = true
                                        }
                                        findViewById<View>(R.id.player_lock).setOnClickListener {
                                            locked = true
                                            hideController()
                                        }
                                        findViewById<View>(R.id.player_rotate).setOnClickListener {
                                            rotate()
                                        }
                                    }
                            },
                            update = { view ->
                                view.player = controller
                                view.controlsLocked = locked
                                view.useController = !locked && !inPip
                                view.findViewById<TextView>(R.id.player_title).text =
                                    cloudNode?.name ?: intent.getStringExtra("title") ?: "音视频播放"
                                view.findViewById<ImageButton>(R.id.player_quality).apply {
                                    visibility = if (cloudNode != null) View.VISIBLE else View.GONE
                                    tooltipText = routes.getOrNull(routeIndex)?.label ?: "画质与线路"
                                }
                                view.findViewById<ImageButton>(R.id.player_speed).tooltipText =
                                    String.format(java.util.Locale.ROOT, "%.1f×", speed)
                                view.findViewById<ImageButton>(R.id.player_background).apply {
                                    setColorFilter(
                                        if (backgroundPlayback) 0xFFA5BCFF.toInt()
                                        else android.graphics.Color.WHITE
                                    )
                                    isSelected = backgroundPlayback
                                }
                                view.findViewById<ImageButton>(R.id.player_audio).apply {
                                    setColorFilter(
                                        if (audioOnly) 0xFFA5BCFF.toInt()
                                        else android.graphics.Color.WHITE
                                    )
                                    contentDescription = if (audioOnly) "恢复视频" else "仅音频"
                                    isSelected = audioOnly
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    if (audioOnly && !inPip)
                        Column(
                            Modifier.align(Alignment.Center).padding(bottom = 180.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "♫",
                                style = MaterialTheme.typography.displayLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "正在听视频",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                            )
                            Text(
                                "后台播放已开启",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                            )
                        }
                    if (locked && !inPip)
                        AndroidView(
                            factory = { context ->
                                ImageButton(context).apply {
                                    setImageResource(R.drawable.ic_player_unlock)
                                    setBackgroundResource(R.drawable.player_button)
                                    contentDescription = "解锁"
                                    setOnClickListener {
                                        locked = false
                                        playerView?.showController()
                                    }
                                }
                            },
                            modifier =
                                Modifier.align(Alignment.CenterEnd).padding(16.dp).size(48.dp),
                        )
                    if (hint.isNotBlank() && !inPip)
                        Text(
                            hint,
                            Modifier.align(Alignment.TopCenter)
                                .padding(top = 72.dp)
                                .background(Color.Black.copy(.75f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            color = Color.White,
                        )
                    if ((!ready || resolving) && !inPip)
                        Column(
                            Modifier.align(Alignment.Center)
                                .background(Color(0xE6191C24), RoundedCornerShape(20.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(
                                Modifier.size(28.dp),
                                color = Color(0xFFA5BCFF),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                if (ready) "正在连接播放线路" else "正在加载播放器",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                }
                if (speedMenu)
                    PlayerSheet("播放速度", { speedMenu = false }) {
                        Text(
                            "长按画面临时加速，按住左右滑动可调整",
                            Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            color = Color.LightGray,
                        )
                        listOf(.5f, 1f, 1.2f, 1.5f, 2f, 3f).forEach { value ->
                            PlayerAction(
                                "${value}×" +
                                    if (kotlin.math.abs(speed - value) < .01) "  ✓" else ""
                            ) {
                                controller?.setPlaybackSpeed(value)
                                speedMenu = false
                            }
                        }
                    }
                if (routeMenu)
                    PlayerSheet("画质与线路", { routeMenu = false }) {
                        PlayerAction("自动", "优先原画，失败时尝试流畅转码") { selectRoutes(null) }
                        PlayerAction("仅原画", "依次尝试原文件接口，失败时显示原因") {
                            selectRoutes(
                                defaultRoutes.filter {
                                    !it.transcode
                                }
                            )
                        }
                        defaultRoutes.forEach { route ->
                            PlayerAction(
                                route.label +
                                    if (routes.getOrNull(routeIndex) == route) "  ✓" else ""
                            ) {
                                selectRoutes(listOf(route))
                            }
                        }
                    }
                if (trackMenu)
                    PlayerSheet("音轨与字幕", { trackMenu = false }) {
                        TrackChoices(tracks, selection, canSelectTracks) {
                            type,
                            group,
                            index,
                            disabled ->
                            selectTrack(type, group, index, disabled)
                        }
                    }
                if (error.isNotEmpty())
                    AlertDialog(
                        onDismissRequest = { error = "" },
                        title = { Text("播放提示") },
                        text = {
                            Text(
                                error,
                                Modifier.heightIn(max = 300.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    error = ""
                                    routeErrors.clear()
                                    if (cloudNode != null) resolveRoute(0)
                                    else controller?.prepare()
                                }
                            ) {
                                Text("刷新重试")
                            }
                        },
                        dismissButton = { TextButton(onClick = { error = "" }) { Text("关闭") } },
                    )
                if (information)
                    AlertDialog(
                        onDismissRequest = { information = false },
                        title = { Text("视频信息") },
                        text = {
                            val c = controller
                            val v = c?.videoSize
                            val tracks =
                                c?.currentTracks
                                    ?.groups
                                    ?.flatMap { g ->
                                        (0 until g.length)
                                            .filter { g.isTrackSelected(it) }
                                            .map { g.getTrackFormat(it) }
                                    }
                                    .orEmpty()
                            Text(
                                "名称：${cloudNode?.name ?: intent.getStringExtra("title")}\n线路：${routes.getOrNull(routeIndex)?.label ?: "播放"}\n分辨率：${v?.width ?: 0} × ${v?.height ?: 0}\n时长：${(c?.duration ?: 0).coerceAtLeast(0) / 1000} 秒\n解码：MediaCodec，优先设备硬件能力\n${tracks.joinToString("\n") { "${it.sampleMimeType.orEmpty()}  ${it.codecs.orEmpty()}" }}" +
                                    if ((application as CloudApp).is115)
                                        "\n" +
                                            VideoDiagnostics.describe(
                                                this@PlayerActivity,
                                                HdrMode.parse(
                                                    getSharedPreferences("settings", 0)
                                                        .getString("hdrMode", null)
                                                ),
                                            )
                                    else ""
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { information = false }) { Text("关闭") }
                        },
                    )
                LaunchedEffect(hint) {
                    if (hint.isNotBlank()) {
                        delay(1600)
                        hint = ""
                    }
                }
            }
        }
    }

    private fun selectRoutes(selected: List<PlaybackRoute>?) {
        routeMenu = false
        resumePosition = controller?.currentPosition?.coerceAtLeast(0) ?: 0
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
        trackMenu = false
        hint = if (type == C.TRACK_TYPE_AUDIO) "音轨设置已更新" else if (disabled) "字幕已关闭" else "字幕设置已更新"
    }

    private fun playPrepared(c: MediaController, data: JSONObject) {
        val route = PlaybackRoute.valueOf(data.getString("route"))
        routeIndex = routes.indexOf(route).coerceAtLeast(0)
        val extras =
            Bundle().apply {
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
        c.setMediaItem(item, resumePosition)
        c.prepare()
        c.playWhenReady = visible || backgroundPlayback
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
                val choice =
                    runInterruptible(Dispatchers.IO) {
                        PlaybackResolver(playbackHttp).resolve(routes, start) { route ->
                            check(app.session.accountId() == playbackOwner) {
                                "账号已切换，请重新打开文件"
                            }
                            api.playbackSource(node, route)
                        }
                    }
                routeErrors.addAll(choice.failures)
                routeIndex = choice.index
                val source = choice.source
                check((application as CloudApp).session.accountId() == playbackOwner) {
                    "账号已切换，请重新打开文件"
                }
                val extras =
                    Bundle().apply {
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
                    c.setMediaItem(item, resumePosition)
                    c.prepare()
                    c.playWhenReady = visible || backgroundPlayback
                }
                hint = "已切换到${routes[routeIndex].label}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "无法获取播放线路"
            } finally {
                if (version == resolveVersion) resolving = false
            }
        }
    }

    override fun onStart() {
        super.onStart()
        visible = true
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
    }

    override fun onStop() {
        super.onStop()
        visible = false
        if (!backgroundPlayback && !isInPictureInPictureMode) controller?.pause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("background", background)
        outState.putBoolean("audio", audioOnly)
        outState.putBoolean("manualOrientation", manualOrientation)
        outState.putInt("orientation", requestedOrientation)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        playerView?.player = null
        if (::future.isInitialized) MediaController.releaseFuture(future)
        if (isFinishing && !backgroundPlayback) PlaybackService.endPlayback(this)
        super.onDestroy()
    }

    private inner class PlayerGestures : View.OnTouchListener {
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
        private val boost = Runnable {
            if (!locked && !moving) {
                prior = controller?.playbackParameters?.speed ?: 1f
                boosting = true
                playerView?.hideController()
                controller?.setPlaybackSpeed(2f)
                hint = "2.0× · 左右滑动调整"
            }
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            if (locked) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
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
                    handler.postDelayed(boost, 350)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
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
                            hint = "音量 ${vol*100/max}%"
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
                    } else if (!moving && e.actionMasked == MotionEvent.ACTION_UP) {
                        // PlayerView.performClick already toggles the controller and sends
                        // accessibility events. A second toggle would reopen it during hiding.
                        v.performClick()
                    }
                    boosting = false
                }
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
    select: (Int, Tracks.Group?, Int, Boolean) -> Unit,
) {
    val resources = LocalContext.current.resources
    val names = remember(resources) { DefaultTrackNameProvider(resources) }
    var type by remember { mutableIntStateOf(C.TRACK_TYPE_AUDIO) }
    Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(C.TRACK_TYPE_AUDIO to "音轨", C.TRACK_TYPE_TEXT to "字幕").forEach { (value, label) ->
            FilterChip(
                selected = type == value,
                onClick = { type = value },
                label = { Text(label) },
            )
        }
    }
    val label = if (type == C.TRACK_TYPE_AUDIO) "音轨" else "字幕"
    val groups = tracks.groups.filter { it.type == type }
    val disabled = selection.disabledTrackTypes.contains(type)
    val automatic = !disabled && selection.overrides.values.none { it.type == type }
    PlayerAction("自动$label" + if (automatic) "  ✓" else "", enabled = available) {
        select(type, null, 0, false)
    }
    if (type == C.TRACK_TYPE_TEXT)
        PlayerAction("关闭字幕" + if (disabled) "  ✓" else "", enabled = available) {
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
            PlayerAction(
                title + if (!disabled && group.isTrackSelected(index)) "  ✓" else "",
                names.getTrackName(format) + if (!supported) " · 当前设备不支持" else "",
                enabled = available && supported,
            ) {
                select(type, group, index, false)
            }
        }
    }
    if (groups.isEmpty())
        Text(
            if (type == C.TRACK_TYPE_TEXT) "当前线路没有提供内嵌字幕轨道" else "当前线路没有提供音频轨道",
            Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            color = Color.LightGray,
        )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(
    title: String,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF191C24),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                title,
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            content()
        }
    }
}

@Composable
private fun PlayerAction(
    title: String,
    detail: String = "",
    enabled: Boolean = true,
    click: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = click)
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) Color.White else Color.Gray,
        )
        if (detail.isNotEmpty())
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Color(0xFFAFB4C3))
    }
}
