package dev.jianpan.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.jianpan.*
import dev.jianpan.core.*
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text

/** Capture the visible order once, before visiting an image reorders the recent files. */
internal class PictureGallery(selected: Node, visible: List<Node>) {
    val images: List<Node>
    val initialPage: Int

    init {
        val candidates = visible.filter { !it.directory && it.image && it.provider == selected.provider }
        val index = candidates.indexOfFirst { it.identity == selected.identity }
        images = if (index >= 0) candidates else listOf(selected)
        initialPage = index.coerceAtLeast(0)
    }
}

private val zoomEasing = CubicBezierEasing(.22f, .06f, .18f, 1f)

/** Offsets are always screen pixels, never multiplied by image scale. */
@Stable
class ImageZoomState {
    private var animation: Job? = null

    var scale by mutableFloatStateOf(1f)
        private set

    val zoomed get() = scale > 1.01f

    var offset by mutableStateOf(Offset.Zero)
        private set

    var viewport by mutableStateOf(Size.Zero)
        private set

    var image by mutableStateOf(Size.Zero)
        private set

    fun updateViewport(value: Size) {
        if (value != viewport) stopAnimation()
        viewport = value
        offset = bounded(offset, scale)
    }

    fun updateImage(value: Size) {
        if (value != image) stopAnimation()
        image = value
        offset = bounded(offset, scale)
    }

    fun reset() {
        stopAnimation()
        scale = 1f
        offset = Offset.Zero
    }

    fun stopAnimation() {
        animation?.cancel()
        animation = null
    }

    suspend fun doubleTap(position: Offset, reducedMotion: Boolean = false): Unit = coroutineScope {
        stopAnimation()
        if (image.width <= 0 || viewport.width <= 0) return@coroutineScope
        val job = currentCoroutineContext().job
        animation = job
        val startScale = scale
        val startOffset = offset
        val endScale = if (zoomed) 1f else 2.5f
        val ratio = endScale / startScale
        val endOffset =
            if (endScale == 1f) Offset.Zero
            else
                bounded(startOffset * ratio + (viewport.center - position) * (ratio - 1f), endScale)
        try {
            if (!reducedMotion) {
                val duration = if (endScale > startScale) Motion.medium else Motion.normal
                animate(0f, 1f, animationSpec = tween(duration, easing = zoomEasing)) { fraction, _ ->
                    ensureActive()
                    // Only the destination is clamped. Clamping every frame pins the short
                    // axis until it fills the viewport, then abruptly starts moving it.
                    val next = startScale * ratio.pow(fraction)
                    val progress = (next - startScale) / (endScale - startScale)
                    offset = startOffset + (endOffset - startOffset) * progress
                    scale = next
                }
            }
            scale = endScale
            offset = endOffset
        } finally {
            if (animation === job) animation = null
        }
    }

    fun transform(centroid: Offset, pan: Offset, zoom: Float) {
        stopAnimation()
        if (image.width <= 0 || viewport.width <= 0 || !zoom.isFinite()) return
        val next = (scale * zoom).coerceIn(1f, 6f)
        val ratio = next / scale
        offset = bounded(offset * ratio + (centroid - viewport.center) * (1f - ratio) + pan, next)
        scale = next
    }

    private fun bounded(position: Offset, scale: Float): Offset {
        if (image.width <= 0 || image.height <= 0 || viewport.width <= 0 || viewport.height <= 0)
            return Offset.Zero
        val fit = minOf(viewport.width / image.width, viewport.height / image.height)
        val maxX = ((image.width * fit * scale - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((image.height * fit * scale - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(
            if (maxX == 0f) 0f else position.x.coerceIn(-maxX, maxX),
            if (maxY == 0f) 0f else position.y.coerceIn(-maxY, maxY),
        )
    }
}

@Composable
fun ZoomablePicture(
    request: ImageRequest,
    imageLoader: coil.ImageLoader,
    description: String,
    modifier: Modifier = Modifier,
    state: ImageZoomState = remember { ImageZoomState() },
    onError: () -> Unit = {},
    onLoaded: () -> Unit = {},
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val reduced = LocalReduceMotion.current
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val transform = rememberTransformableState { centroid, zoom, pan, _ ->
        state.transform(centroid, pan, zoom)
    }
    // Gestures stay on the untransformed viewport so pan is 1:1 at every magnification.
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged {
                state.updateViewport(Size(it.width.toFloat(), it.height.toFloat()))
            }
            .semantics {
                contentDescription = "图片预览"
                if (onLongPress != null) onLongClick("图片操作") {
                    onLongPress()
                    true
                }
            }
            .pointerInput(state, reduced, onLongPress != null) {
                detectTapGestures(
                    onPress = { state.stopAnimation() },
                    onTap = { tap?.invoke() },
                    onLongPress = if (onLongPress == null) null else { _ -> longPress?.invoke() },
                    onDoubleTap = { position -> scope.launch { state.doubleTap(position, reduced) } },
                )
            }
            .transformable(state = transform, canPan = { state.zoomed }),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = description,
            contentScale = ContentScale.Fit,
            modifier =
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                    translationX = state.offset.x
                    translationY = state.offset.y
                },
            onSuccess = {
                state.updateImage(
                    Size(
                        it.result.drawable.intrinsicWidth.toFloat(),
                        it.result.drawable.intrinsicHeight.toFloat(),
                    )
                )
                onLoaded()
            },
            onError = { onError() },
        )
    }
}

@Composable
internal fun PictureDialog(
    model: CloudModel,
    gallery: PictureGallery,
    close: () -> Unit,
    action: (String, Node) -> Unit,
) {
    val pager = rememberPagerState(initialPage = gallery.initialPage) { gallery.images.size }
    val scope = rememberCoroutineScope()
    val reduced = LocalReduceMotion.current
    val reveal = remember { Animatable(if (reduced) 1f else 0f) }
    val drag = remember { Animatable(0f) }
    LaunchedEffect(gallery) {
        snapshotFlow { pager.settledPage }.collect { page ->
            model.fusion.visit(gallery.images[page])
        }
    }
    LaunchedEffect(reveal) { if (!reduced) reveal.animateTo(1f, Motion.standard()) }
    fun dismiss() {
        scope.launch {
            if (!reduced) reveal.animateTo(0f, Motion.standard(Motion.fast))
            close()
        }
    }
    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (window != null) {
                window.setDimAmount(0f)
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        HorizontalPager(
            state = pager,
            key = { gallery.images[it].identity },
            overscrollEffect = null,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
                .dismissOnPullDown(drag, ::dismiss)
                .graphicsLayer {
                    val movement = (drag.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    translationY = drag.value
                    alpha = reveal.value * (1f - movement)
                    transformOrigin = model.fusion.mediaOrigin
                    scaleX = .82f + .18f * reveal.value - movement * .24f
                    scaleY = scaleX
                }
                .background(FixedColor.black)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) { page ->
            val node = gallery.images[page]
            PicturePage(
                model = model,
                node = node,
                page = page,
                count = gallery.images.size,
                dismiss = ::dismiss,
                action = { name -> action(name, node) },
            )
        }
    }
}

/** Observe unconsumed drags outside the moving layer, in fixed screen coordinates. */
@Composable
private fun Modifier.dismissOnPullDown(
    drag: Animatable<Float, *>,
    dismiss: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(dismiss)
    return pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragging = false
            var distance = 0f
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.id != down.id) break
                if (!change.pressed) {
                    if (dragging && distance > size.height * .18f) {
                        close()
                        return@awaitEachGesture
                    }
                    break
                }
                if (change.isConsumed) break
                val delta = change.position - down.position
                if (!dragging) {
                    if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                    if (delta.y <= abs(delta.x)) break
                    dragging = true
                }
                change.consume()
                distance = (delta.y - viewConfiguration.touchSlop).coerceAtLeast(0f)
                val target = distance
                scope.launch { drag.snapTo(target) }
            }
            if (dragging) scope.launch { drag.animateTo(0f, Motion.gentle()) }
        }
    }
}

@Composable
private fun Modifier.pictureEdgeFeedback(page: Int, count: Int, zoom: ImageZoomState): Modifier {
    if (LocalReduceMotion.current || page != 0 && page != count - 1) return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    var shift by remember { mutableFloatStateOf(0f) }
    return pointerInput(page, count, zoom, rtl) {
        var rebound: Job? = null
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (zoom.zoomed) return@awaitEachGesture
            val limit = minOf(size.width * .15f, 64.dp.toPx())
            val slop = viewConfiguration.touchSlop
            var direction = 0f
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (!change.pressed || change.isConsumed || zoom.zoomed || change.id != down.id) break
                val delta = change.position - down.position
                if (direction == 0f) {
                    if (delta.getDistance() <= slop) continue
                    if (abs(delta.x) <= abs(delta.y)) break
                    val towardStart = (delta.x > 0f) != rtl
                    if (page != (if (towardStart) 0 else count - 1)) break
                    rebound?.cancel()
                    direction = if (delta.x > 0f) 1f else -1f
                }
                change.consume()
                val pull = (delta.x * direction - slop).coerceAtLeast(0f)
                shift = direction * limit * pull / (pull + limit * 2f)
            }
            if (direction != 0f) {
                rebound = scope.launch {
                    animate(shift, 0f, animationSpec = Motion.snappy()) { value, _ -> shift = value }
                }
            }
        }
    }.graphicsLayer { translationX = shift }
}

@Composable
private fun PicturePage(
    model: CloudModel,
    node: Node,
    page: Int,
    count: Int,
    dismiss: () -> Unit,
    action: (String) -> Unit,
) {
    val reduced = LocalReduceMotion.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val zoom = remember { ImageZoomState() }
    val zoomed by remember(zoom) { derivedStateOf { zoom.zoomed } }
    var showBar by remember(zoomed) { mutableStateOf(!zoomed) }
    var showMenu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf<ImageRequest?>(null) }
    var failure by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(node, attempt) {
        loading = true
        failure = ""
        request = null
        zoom.reset()
        val api = model.api
        try {
            val source = cloudIo { api.downloadSource(node) }
            request = model.app.originalImageRequest(node, source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = requestError(e, "无法加载原图")
            loading = false
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().pictureEdgeFeedback(page, count, zoom).loadingPulse(loading, onDark = true)) {
            request?.let { prepared ->
                ZoomablePicture(
                    prepared,
                    model.app.imageLoader,
                    node.name,
                    Modifier.fillMaxSize(),
                    zoom,
                    onLoaded = {
                        loading = false
                        failure = ""
                    },
                    onError = {
                        loading = false
                        failure = "无法加载原图，可重试或下载后查看"
                    },
                    onTap = { showBar = !showBar },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    },
                )
            }
        }
        if (failure.isNotBlank()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    failure,
                    color = FixedColor.white,
                    style = CloudType.bodyMedium,
                    modifier = Modifier.padding(CloudSpacing.inset),
                )
                Box(
                    Modifier.clip(CircleShape)
                        .background(FixedColor.white.copy(alpha = 0.16f))
                        .pressable { attempt++ }
                        .padding(horizontal = CloudSpacing.smallIcon, vertical = CloudSpacing.insetSmall),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("重试", color = FixedColor.white, style = CloudType.labelLarge)
                }
            }
        }
        AnimatedVisibility(
            visible = showBar,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(if (reduced) 0 else Motion.fast)),
            exit = fadeOut(tween(if (reduced) 0 else Motion.instant)),
        ) {
            PictureBar(node, page, count, dismiss, download = { action("download") })
        }
    }
    // The viewer is in its own Dialog window. Its sheets must appear above that window.
    CompositionLocalProvider(LocalHasMiuixScaffold provides false) {
        if (showMenu) {
            val favorites = rememberFavorites(model)
            FileActionsMenu(
                nodes = listOf(node),
                expanded = true,
                close = { showMenu = false },
                headerAction = { FavoriteButton(model, node, favorites.any { it.savedKey == node.savedKey }) },
                zoomLabel = when {
                    loading || failure.isNotEmpty() -> null
                    zoomed -> "还原大小"
                    else -> "放大图片"
                },
                action = { name ->
                    showMenu = false
                    when (name) {
                        "zoom" -> scope.launch { zoom.doubleTap(zoom.viewport.center, reduced) }
                        "info" -> details = true
                        else -> action(name)
                    }
                },
            )
        }
        if (details) FileInfoDialog(node, close = { details = false }, download = { action("download") })
    }
}

@Composable
private fun PictureBar(node: Node, page: Int, count: Int, dismiss: () -> Unit, download: () -> Unit) {
    val shade = remember {
        Brush.verticalGradient(listOf(FixedColor.black.copy(alpha = .78f), FixedColor.black.copy(alpha = 0f)))
    }
    Row(
        Modifier.fillMaxWidth().background(shade).padding(CloudSpacing.sm).padding(bottom = CloudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = dismiss, modifier = Modifier.semantics { contentDescription = "返回" }) {
            CloudIcon("back", FixedColor.white)
        }
        Text(
            node.name,
            Modifier.weight(1f),
            color = FixedColor.white,
            style = CloudType.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (count > 1) {
            Text(
                "${page + 1} / $count",
                Modifier.padding(horizontal = CloudSpacing.sm),
                color = FixedColor.white,
                style = CloudType.labelMedium,
            )
        }
        IconButton(onClick = download, modifier = Modifier.semantics { contentDescription = "下载" }) {
            CloudIcon("download", FixedColor.white)
        }
    }
}
