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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import kotlin.math.cos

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
fun CloudFileLoadingStatus(label: String, modifier: Modifier = Modifier, indicator: @Composable () -> Unit = { CloudInlineLoadingDots() }) {
    Row(modifier.background(CloudColors.sheet, CloudShape.pill).padding(CloudSpacing.md)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        indicator()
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
fun SmoothProgress(
    value: Float,
    modifier: Modifier = Modifier,
    color: Color = CloudBlue,
    height: Dp = CloudSpacing.track,
    trackColor: Color = CloudColors.cardSurfaceMuted,
) {
    val animated = animateFloatAsState(value.coerceIn(0f, 1f), Motion.standard(), label = "progress")
    LinearProgressIndicator(
        progress = { animated.value },
        modifier = modifier.fillMaxWidth().height(height).clip(CloudShape.pill),
        color = color,
        trackColor = trackColor,
        gapSize = CloudSpacing.none,
        drawStopIndicator = {},
    )
}

@Composable
private fun pulsePhase(): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(-1f) }
    return rememberInfiniteTransition(label = "loading").animateFloat(0f, 1f,
        infiniteRepeatable(tween(Motion.sweep, easing = LinearEasing)), label = "pulse")
}

private fun DrawScope.drawPulse(color: Color, phase: Float, diameter: Float, centerY: Float) {
    repeat(3) { index ->
        val intensity = if (phase < 0f) .8f else .5f + .5f * cos((phase - index * .18f) * 2f * Math.PI).toFloat()
        drawCircle(color, diameter * (.32f + .18f * intensity),
            Offset(center.x + (index - 1) * diameter * 1.7f, centerY), alpha = .32f + .68f * intensity)
    }
}

internal fun Modifier.loadingPulse(active: Boolean, onDark: Boolean = false): Modifier = composed {
    if (!active) return@composed this
    val phase = pulsePhase()
    val color = if (onDark) FixedColor.white else CloudBlue
    drawWithContent {
        drawContent()
        val diameter = CloudSpacing.xs.toPx()
        drawPulse(color, phase.value, diameter, diameter / 2f)
    }
}

@Composable
internal fun PulseDots(color: Color = CloudBlue, diameter: Dp = CloudSpacing.compact) {
    val phase = pulsePhase()
    Canvas(Modifier.size(diameter * 5, diameter * 3).progressSemantics()) {
        drawPulse(color, phase.value, diameter.toPx(), center.y)
    }
}

@Composable
internal fun PageLoading(home: Boolean = false) {
    val bounds = if (home) Modifier.fillMaxWidth().height(CloudSpacing.skeleton) else Modifier.fillMaxSize()
    Box(bounds.semantics { contentDescription = "正在加载" }, contentAlignment = Alignment.Center) {
        PulseDots(diameter = CloudSpacing.sm)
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
            if (refreshing) PulseDots()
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
            if (loading) PulseDots()
            Text(if (loading) "正在加载更多…" else "已显示全部文件", color = CloudMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
