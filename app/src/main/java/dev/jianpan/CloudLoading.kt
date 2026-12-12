package dev.jianpan

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp

enum class LoadingEdge { Top, Bottom }

@Composable
private fun sweep(): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(-1f) }
    return rememberInfiniteTransition(label = "shimmer").animateFloat(-.5f, 1.2f,
        infiniteRepeatable(tween(Motion.sweep, easing = LinearEasing)), label = "sweep")
}

fun Modifier.cloudLoadingEdge(active: Boolean, edge: LoadingEdge = LoadingEdge.Top,
    thickness: Dp = CloudSpacing.stroke, onDark: Boolean = false): Modifier = composed {
    if (!active) return@composed this
    val color = if (onDark) FixedColor.white else CloudBlue
    val progress = sweep()
    drawWithContent {
        drawContent()
        val top = if (edge == LoadingEdge.Top) 0f else size.height - thickness.toPx()
        val offset = size.width * progress.value
        drawLine(color.copy(alpha = .2f), Offset(0f, top), Offset(size.width, top), thickness.toPx())
        drawLine(color, Offset(offset.coerceAtLeast(0f).coerceAtMost(size.width), top),
            Offset((offset + size.width * .45f).coerceIn(0f, size.width), top), thickness.toPx())
    }
}

@Composable
fun CloudFileLoadingStatus(label: String, modifier: Modifier = Modifier) {
    Row(modifier.background(CloudColors.sheet, CloudShape.pill).padding(CloudSpacing.md)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        CloudInlineLoadingDots()
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun CloudInlineLoadingDots(modifier: Modifier = Modifier, color: Color = CloudBlue, dotSize: Dp = CloudSpacing.dot) {
    CircularProgressIndicator(modifier.size(dotSize * 4), color = color, strokeWidth = CloudSpacing.stroke)
}

@Composable
fun CloudAuroraTrack(modifier: Modifier, trackColor: Color) {
    LinearProgressIndicator(modifier.clip(CloudShape.xs), color = CloudBlue, trackColor = trackColor)
}

@Composable
fun SmoothProgress(value: Float, modifier: Modifier = Modifier, color: Color = CloudBlue) {
    val animated = animateFloatAsState(value.coerceIn(0f, 1f), Motion.standard(), label = "progress")
    LinearProgressIndicator(progress = { animated.value }, modifier = modifier.fillMaxWidth().height(CloudSpacing.track).clip(CloudShape.xs),
        color = color, trackColor = CloudColors.cardSurfaceMuted, gapSize = CloudSpacing.none, drawStopIndicator = {})
}

@Composable
fun FileSkeleton(home: Boolean = false) {
    val progress = sweep()
    val tint = CloudColors.shimmer
    val surface = CloudColors.cardSurfaceMuted
    val placeholder = Modifier.clip(CloudShape.sm).background(surface)
    Column(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg).clip(CloudShape.lg)
        .semantics { contentDescription = "正在加载" }.drawWithContent {
            drawContent()
            if (progress.value >= -.5f && size.width > 0) {
                val offset = size.width * progress.value
                drawRect(Brush.linearGradient(listOf(Color.Transparent, tint, Color.Transparent),
                    Offset(offset, 0f), Offset(offset + size.width * .4f, size.width * .146f)))
            }
        }, verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
        if (home) {
            Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                repeat(2) { Box(Modifier.weight(1f).height(CloudSpacing.skeleton).background(surface, CloudShape.lg)) }
            }
            Box(Modifier.fillMaxWidth().height(CloudSpacing.clearance).background(surface, CloudShape.lg))
        } else {
            Column(Modifier.background(CloudColors.cardSurface).padding(horizontal = CloudSpacing.lg)) {
                repeat(9) { index ->
                    Row(Modifier.height(CloudSpacing.row), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                        Box(Modifier.size(CloudSpacing.preview).then(placeholder))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                            Box(Modifier.fillMaxWidth(.55f + index % 3 * .14f).height(CloudSpacing.lg).then(placeholder))
                            Box(Modifier.fillMaxWidth(.4f).height(CloudSpacing.md).then(placeholder))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudRefresh(refreshing: Boolean, refresh: () -> Unit, inset: Dp = CloudSpacing.none, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    val view = LocalView.current
    val threshold = with(LocalDensity.current) { CloudSpacing.row.toPx() }
    LaunchedEffect(state) {
        var ticked = false
        snapshotFlow { state.distanceFraction }.collect { distance ->
            if (distance <= 0f) ticked = false
            if (distance >= 1f && !ticked && !state.isAnimating) {
                ticked = true
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }
    PullToRefreshBox(refreshing, refresh, Modifier.fillMaxSize(), state = state, indicator = {
        Box(Modifier.align(Alignment.TopCenter).padding(top = inset).graphicsLayer {
            translationY = state.distanceFraction * threshold - size.height
            alpha = state.distanceFraction.coerceIn(0f, 1f)
        }.shadow(CloudSpacing.tiny, CloudShape.pill).background(CloudColors.cardSurface, CloudShape.pill)
            .padding(horizontal = CloudSpacing.inset, vertical = CloudSpacing.md)) {
            if (refreshing) CloudInlineLoadingDots()
            else CircularProgressIndicator({ state.distanceFraction.coerceIn(0f, 1f) }, Modifier.size(CloudSpacing.smallIcon), strokeWidth = CloudSpacing.stroke)
        }
    }, content = content)
}

@Composable
fun PageFooter(loading: Boolean, failed: Boolean, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.touch), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.CenterHorizontally)) {
        if (failed) TextButton(onClick = retry) { Text("加载失败，点击重试") }
        else {
            if (loading) CloudInlineLoadingDots()
            Text(if (loading) "正在加载更多…" else "已显示全部文件", color = CloudMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
