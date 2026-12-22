package dev.jianpan.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text

/** Offsets are always screen pixels, never multiplied by image scale. */
@Stable
class ImageZoomState {
    private var animation: Job? = null

    var scale by mutableFloatStateOf(1f)
        private set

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

    suspend fun doubleTap(position: Offset): Unit = coroutineScope {
        stopAnimation()
        if (image.width <= 0 || viewport.width <= 0) return@coroutineScope
        val job = currentCoroutineContext().job
        animation = job
        val startScale = scale
        val startOffset = offset
        val endScale = if (startScale > 1.01f) 1f else 2.5f
        val ratio = endScale / startScale
        val endOffset =
            if (endScale == 1f) Offset.Zero
            else
                bounded(startOffset * ratio + (viewport.center - position) * (ratio - 1f), endScale)
        try {
            animate(0f, 1f, animationSpec = Motion.standard(Motion.directory)) { fraction, _
                ->
                ensureActive()
                scale = startScale + (endScale - startScale) * fraction
                offset = bounded(startOffset + (endOffset - startOffset) * fraction, scale)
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
) {
    val scope = rememberCoroutineScope()
    // Gestures stay on the untransformed viewport so pan is 1:1 at every magnification.
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged {
                state.updateViewport(Size(it.width.toFloat(), it.height.toFloat()))
            }
            .semantics { contentDescription = "图片预览" }
            .pointerInput(state) {
                detectTapGestures(
                    onPress = { state.stopAnimation() },
                    onDoubleTap = { position -> scope.launch { state.doubleTap(position) } },
                )
            }
            .pointerInput(state) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    state.transform(centroid, pan, zoom)
                }
            },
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
fun PictureDialog(model: CloudModel, node: Node, close: () -> Unit) {
    val owner = model.app.session.accountId()
    var source by remember(owner, node) { mutableStateOf<MediaSource?>(null) }
    var failure by remember(owner, node) { mutableStateOf("") }
    var loading by remember(owner, node) { mutableStateOf(true) }
    var attempt by remember(owner, node) { mutableIntStateOf(0) }
    val zoom = remember(owner, node) { ImageZoomState() }
    LaunchedEffect(owner, node, attempt) {
        loading = true
        failure = ""
        source = null
        zoom.reset()
        try {
            source = cloudIo { model.api.downloadSource(node) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = requestError(e, "无法加载原图")
            loading = false
        }
    }
    val scope = rememberCoroutineScope()
    val reveal = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    LaunchedEffect(node) { reveal.animateTo(1f, Motion.standard()) }
    fun dismiss() {
        scope.launch { reveal.animateTo(0f, Motion.standard(Motion.fast)); close() }
    }
    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        Column(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val movement = (drag.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    translationY = drag.value
                    alpha = reveal.value * (1f - movement)
                    transformOrigin = model.fusion.mediaOrigin
                    scaleX = .82f + .18f * reveal.value - movement * .24f
                    scaleY = scaleX
                }
                .background(FixedColor.black)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .pointerInput(zoom) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var distance = 0f
                        do {
                            val event = awaitPointerEvent()
                            val current = event.changes.firstOrNull() ?: break
                            if (event.changes.size != 1 || zoom.scale > 1.01f) {
                                distance = 0f
                                break
                            }
                            val delta = current.position - down.position
                            distance =
                                if (delta.y > viewConfiguration.touchSlop && delta.y > kotlin.math.abs(delta.x))
                                    delta.y
                                else 0f
                            val target = distance
                            scope.launch { drag.snapTo(target) }
                        } while (current.pressed)
                        if (distance > size.height * .18f) dismiss()
                        else scope.launch { drag.animateTo(0f, Motion.gentle()) }
                    }
                }
        ) {
            Row(
                Modifier.fillMaxWidth().padding(CloudSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = ::dismiss,
                    modifier = Modifier.semantics { contentDescription = "返回" },
                ) {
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
                IconButton(
                    onClick = { model.download(listOf(node)); close() },
                    modifier = Modifier.semantics { contentDescription = "下载" },
                ) {
                    CloudIcon("download", FixedColor.white)
                }
            }
            Box(
                Modifier.fillMaxWidth().weight(1f).loadingPulse(loading, onDark = true),
                contentAlignment = Alignment.Center,
            ) {
                source?.let { prepared ->
                    val request =
                        remember(owner, node, prepared, attempt) {
                            model.app.originalImageRequest(node, prepared)
                        }
                    ZoomablePicture(
                        request,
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
                    )
                }
                if (failure.isNotBlank())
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
                                .padding(
                                    horizontal = CloudSpacing.smallIcon,
                                    vertical = CloudSpacing.insetSmall,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "重试",
                                color = FixedColor.white,
                                style = CloudType.labelLarge,
                            )
                        }
                    }
            }
        }
    }
}
