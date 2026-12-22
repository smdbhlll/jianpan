package dev.jianpan

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState

enum class LoadingEdge { Top, Bottom }

private val CloudRefreshTexts = listOf(
    "下拉刷新",
    "松手立即刷新",
    "正在刷新…",
    "刷新完成",
)

@Composable
private fun sweep(): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(-1f) }
    return rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = -.5f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(tween(Motion.sweep, easing = LinearEasing)),
        label = "sweep",
    )
}

fun Modifier.cloudLoadingEdge(
    active: Boolean,
    edge: LoadingEdge = LoadingEdge.Top,
    thickness: Dp = CloudSpacing.stroke,
    onDark: Boolean = false,
): Modifier = composed {
    if (!active) return@composed this
    val color = if (onDark) FixedColor.white else CloudBlue
    val progress = sweep()
    drawWithContent {
        drawContent()
        val top = if (edge == LoadingEdge.Top) 0f else size.height - thickness.toPx()
        val offset = size.width * progress.value
        drawLine(color.copy(alpha = .2f), Offset(0f, top), Offset(size.width, top), thickness.toPx())
        drawLine(
            color,
            Offset(offset.coerceAtLeast(0f).coerceAtMost(size.width), top),
            Offset((offset + size.width * .45f).coerceIn(0f, size.width), top),
            thickness.toPx(),
        )
    }
}

@Composable
fun CloudFileLoadingStatus(
    label: String,
    modifier: Modifier = Modifier,
    indicator: @Composable () -> Unit = { CloudInlineLoadingDots() },
) {
    Row(
        modifier
            .cloudSquircle(CloudColors.sheet, CloudRadius.pill, CloudColors.cardBorder)
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.insetSmall)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        indicator()
        Text(label, style = CloudType.bodySmall, color = CloudColors.primary)
    }
}

@Composable
fun CloudInlineLoadingDots(
    modifier: Modifier = Modifier,
    color: Color = CloudBlue,
    dotSize: Dp = CloudSpacing.dot,
) {
    InfiniteProgressIndicator(
        modifier = modifier,
        color = color,
        size = dotSize * 4,
        strokeWidth = CloudSpacing.stroke,
        orbitingDotSize = CloudSpacing.stroke,
    )
}

@Composable
fun CloudAuroraTrack(modifier: Modifier, trackColor: Color) {
    LinearProgressIndicator(
        progress = null,
        modifier = modifier.fillMaxWidth(),
        colors = ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = CloudBlue,
            backgroundColor = trackColor,
        ),
        height = CloudSpacing.track,
    )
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
        modifier = modifier.fillMaxWidth(),
        colors = ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = color,
            backgroundColor = trackColor,
        ),
        height = height,
    )
}

@Composable
private fun pulsePhase(): State<Float> {
    if (LocalReduceMotion.current) return remember { mutableFloatStateOf(-1f) }
    return rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(Motion.sweep, easing = LinearEasing)),
        label = "pulse",
    )
}

private fun DrawScope.drawPulse(color: Color, phase: Float, diameter: Float, centerY: Float) {
    repeat(3) { index ->
        val intensity = if (phase < 0f) .8f else .5f + .5f * cos((phase - index * .18f) * 2f * Math.PI).toFloat()
        drawCircle(
            color,
            diameter * (.32f + .18f * intensity),
            Offset(center.x + (index - 1) * diameter * 1.7f, centerY),
            alpha = .32f + .68f * intensity,
        )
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
        InfiniteProgressIndicator(color = CloudBlue, size = CloudSpacing.largeIcon, strokeWidth = CloudSpacing.tiny)
    }
}

@Composable
fun CloudRefresh(
    refreshing: Boolean,
    refresh: () -> Unit,
    inset: Dp = CloudSpacing.none,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefresh(
        isRefreshing = refreshing,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
        pullToRefreshState = state,
        contentPadding = PaddingValues(top = inset),
        color = CloudBlue,
        refreshTexts = CloudRefreshTexts,
    ) {
        Box(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
fun PageFooter(loading: Boolean, failed: Boolean, retry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = CloudSpacing.touch),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.CenterHorizontally),
    ) {
        if (failed) {
            TextButton(
                text = "加载失败，点击重试",
                onClick = retry,
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = CloudBlue,
                ),
                insideMargin = PaddingValues(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm),
            )
        } else {
            if (loading) InfiniteProgressIndicator(color = CloudBlue, size = CloudSpacing.lg)
            Text(
                if (loading) "正在加载更多…" else "已显示全部文件",
                color = CloudMuted,
                style = CloudType.bodySmall,
            )
        }
    }
}
