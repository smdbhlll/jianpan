package dev.jianpan

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

enum class LoadingEdge {
    Top,
    Bottom,
}

/**
 * Zero-height, non-blocking fluid aurora beam drawn directly onto a container's edge.
 * Consumes 0 dp of vertical layout space and never intercepts touch events.
 */
fun Modifier.cloudLoadingEdge(
    active: Boolean,
    edge: LoadingEdge = LoadingEdge.Top,
    thickness: Dp = 2.5.dp,
    onDark: Boolean = false,
): Modifier = composed {
    val alpha by
        animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(durationMillis = if (active) 180 else 280),
            label = "LoadingEdgeAlpha",
        )
    if (alpha <= 0.005f) return@composed this
    val scheme = MaterialTheme.colorScheme
    val palette = CloudColors
    val primary = if (onDark) Color(0xFF8FB5FF) else scheme.primary
    val accent = if (onDark) Color(0xFF5EEAD4) else palette.image
    val track =
        if (onDark) Color.White.copy(alpha = 0.14f)
        else scheme.primary.copy(alpha = if (palette.isDark) 0.16f else 0.11f)

    val infinite = rememberInfiniteTransition(label = "AuroraBeam")
    val lead by
        infinite.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1280, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "AuroraLead",
        )
    val echo by
        infinite.animateFloat(
            initialValue = -0.55f,
            targetValue = 1.45f,
            animationSpec =
                infiniteRepeatable(
                    animation =
                        tween(
                            durationMillis = 1280,
                            delayMillis = 420,
                            easing = CubicBezierEasing(0.22f, 0.8f, 0.36f, 1f),
                        ),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "AuroraEcho",
        )

    this.drawWithContent {
        drawContent()
        val h = thickness.toPx().coerceAtLeast(2f)
        val y = if (edge == LoadingEdge.Top) 0f else (size.height - h).coerceAtLeast(0f)
        drawAuroraBeam(
            y = y,
            height = h,
            width = size.width,
            lead = lead,
            echo = echo,
            alpha = alpha,
            primary = primary,
            accent = accent,
            track = track,
        )
    }
}

/**
 * Zero-height top-edge pull-to-refresh indicator.
 * Expands elastically from center while pulling and morphs into the fluid aurora beam while refreshing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudPullRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    thickness: Dp = 2.75.dp,
) {
    val pullFraction = state.distanceFraction.coerceIn(0f, 1.35f)
    val showPull = !isRefreshing && pullFraction > 0.02f
    val scheme = MaterialTheme.colorScheme
    val palette = CloudColors
    val primary = scheme.primary
    val accent = palette.image
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(thickness)
                .cloudLoadingEdge(active = isRefreshing, thickness = thickness)
    ) {
        if (showPull) {
            Canvas(Modifier.fillMaxSize()) {
                val progress = pullFraction.coerceIn(0f, 1f)
                val span = size.width * (0.14f + 0.86f * progress)
                val startX = (size.width - span) / 2f
                val endX = startX + span
                val radius = size.height / 2f
                drawRoundRect(
                    brush =
                        Brush.horizontalGradient(
                            colors =
                                listOf(
                                    primary.copy(alpha = 0.25f * progress),
                                    primary.copy(alpha = (0.65f + 0.35f * progress)),
                                    accent.copy(alpha = (0.75f + 0.25f * progress)),
                                    primary.copy(alpha = (0.65f + 0.35f * progress)),
                                    primary.copy(alpha = 0.25f * progress),
                                ),
                            startX = startX,
                            endX = endX,
                        ),
                    topLeft = Offset(startX, 0f),
                    size = Size(span, size.height),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
        }
    }
}

/**
 * Modern fluid aurora shimmer bar for indeterminate progress slots (e.g. unknown-size transfers).
 */
@Composable
fun CloudAuroraTrack(
    modifier: Modifier = Modifier,
    primary: Color = MaterialTheme.colorScheme.primary,
    accent: Color = CloudColors.image,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val infinite = rememberInfiniteTransition(label = "AuroraTrack")
    val lead by
        infinite.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1280, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "TrackLead",
        )
    val echo by
        infinite.animateFloat(
            initialValue = -0.55f,
            targetValue = 1.45f,
            animationSpec =
                infiniteRepeatable(
                    animation =
                        tween(
                            durationMillis = 1280,
                            delayMillis = 420,
                            easing = CubicBezierEasing(0.22f, 0.8f, 0.36f, 1f),
                        ),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "TrackEcho",
        )
    Canvas(modifier.clip(CircleShape)) {
        drawAuroraBeam(
            y = 0f,
            height = size.height,
            width = size.width,
            lead = lead,
            echo = echo,
            alpha = 1f,
            primary = primary,
            accent = accent,
            track = trackColor,
        )
    }
}

/**
 * Compact 3-dot fluid wave pulse for inline slots (buttons or non-blocking status pills).
 * Never adds extra vertical space beyond its host text/button height.
 */
@Composable
fun CloudInlineLoadingDots(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    dotSize: Dp = 5.dp,
) {
    val infinite = rememberInfiniteTransition(label = "InlineDots")
    val phase by
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1050, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "DotPhase",
        )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(dotSize * 0.75f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            val wave = ((sin(phase - index * 0.85f) + 1f) * 0.5f)
            val scale = 0.65f + 0.35f * wave
            val alpha = 0.35f + 0.65f * wave
            Box(
                Modifier.size(dotSize * scale)
                    .clip(CircleShape)
                    .background(color.copy(alpha = alpha))
            )
        }
    }
}

private fun DrawScope.drawAuroraBeam(
    y: Float,
    height: Float,
    width: Float,
    lead: Float,
    echo: Float,
    alpha: Float,
    primary: Color,
    accent: Color,
    track: Color,
) {
    if (width <= 0f || height <= 0f) return
    val radius = CornerRadius(height / 2f, height / 2f)
    drawRoundRect(
        color = track.copy(alpha = track.alpha * alpha),
        topLeft = Offset(0f, y),
        size = Size(width, height),
        cornerRadius = radius,
    )

    fun drawComet(centerFraction: Float, spanRatio: Float, strength: Float) {
        val span = width * spanRatio
        val rawStart = centerFraction * width - span * 0.5f
        val start = rawStart.coerceIn(0f, width)
        val end = (rawStart + span).coerceIn(0f, width)
        if (end - start <= 1f) return
        drawRoundRect(
            brush =
                Brush.horizontalGradient(
                    colors =
                        listOf(
                            Color.Transparent,
                            primary.copy(alpha = 0.55f * strength * alpha),
                            accent.copy(alpha = 0.95f * strength * alpha),
                            primary.copy(alpha = 0.95f * strength * alpha),
                            Color.Transparent,
                        ),
                    startX = rawStart,
                    endX = rawStart + span,
                ),
            topLeft = Offset(start, y),
            size = Size(end - start, height),
            cornerRadius = radius,
        )
    }

    drawComet(lead, spanRatio = 0.44f, strength = 1f)
    drawComet(echo, spanRatio = 0.28f, strength = 0.65f)
}
