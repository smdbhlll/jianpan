package dev.jianpan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

private data class CloudDestination(val page: Int, val label: String, val icon: String)

private val cloudDestinations = listOf(
    CloudDestination(0, "首页", "home"),
    CloudDestination(3, "资源搜索", "search"),
    CloudDestination(1, "传输", "transfer"),
    CloudDestination(2, "设置", "settings"),
)

@Composable
internal fun CloudSideNavigation(page: Int, enabled: Boolean, select: (Int) -> Unit) {
    NavigationRail(containerColor = CloudColors.navSurface) {
        Spacer(Modifier.height(CloudSpacing.md))
        cloudDestinations.forEach { destination ->
            val selected = page == destination.page
            NavigationRailItem(
                selected = selected,
                onClick = { select(destination.page) },
                enabled = enabled,
                icon = { CloudIcon(destination.icon, LocalContentColor.current, 22.dp, filled = selected) },
                label = { Text(destination.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

private const val NavigationDuration = 260
private val NavigationLeadingEdge = CubicBezierEasing(0.18f, 0.74f, 0.26f, 1f)

/** Compact tabs retain full 48dp touch targets and expose their selection to accessibility. */
@Composable
internal fun CloudNavigation(page: Int, select: (Int) -> Unit) {
    val pillBounds = remember { mutableStateMapOf<Int, Rect>() }
    val indicator = liquidNavigationIndicator(cloudDestinations.indexOfFirst { it.page == page }, pillBounds)
    NavigationSurface {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(
                thickness = 0.75.dp,
                color = CloudColors.cardBorder.copy(alpha = 0.85f),
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = CloudSpacing.contentWidth)
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(horizontal = CloudSpacing.sm)
                        .then(indicator)
                        .testTag("compactBottomBar")
                ) {
                    cloudDestinations.forEachIndexed { index, destination ->
                        val selected = page == destination.page
                        val color by
                            animateColorAsState(
                                if (selected) CloudBlue else CloudMuted,
                                tween(180),
                                label = "NavTint",
                            )
                        Column(
                            Modifier.weight(1f).fillMaxHeight().selectable(
                                selected,
                                role = Role.Tab,
                            ) {
                                select(destination.page)
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier.width(56.dp)
                                    .height(28.dp)
                                    .onGloballyPositioned { icon ->
                                        val row = icon.parentLayoutCoordinates?.parentLayoutCoordinates
                                            ?: return@onGloballyPositioned
                                        pillBounds[index] = Rect(
                                            row.localPositionOf(icon, Offset.Zero), icon.size.toSize(),
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                CloudIcon(destination.icon, color, 20.dp, filled = selected)
                            }
                            Spacer(Modifier.height(1.dp))
                            Text(
                                destination.label,
                                color = color,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight =
                                    if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavigationSurface(content: @Composable () -> Unit) {
    val ripple = remember {
        RippleConfiguration(
            rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.10f, hoveredAlpha = 0.08f, pressedAlpha = 0f),
        )
    }
    CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
        Surface(color = CloudColors.navSurface, content = content)
    }
}

@Composable
private fun liquidNavigationIndicator(selectedSlot: Int, pillBounds: Map<Int, Rect>): Modifier {
    if (selectedSlot < 0) return Modifier
    val color = MaterialTheme.colorScheme.primaryContainer
    val shape = RoundedCornerShape(14.dp)
    val target = selectedSlot.toFloat()
    val leading = animateFloatAsState(target, tween(NavigationDuration, easing = NavigationLeadingEdge), label = "Pill lead")
    val trailing = animateFloatAsState(target, tween(NavigationDuration), label = "Pill tail")

    return Modifier.drawBehind {
        val front = pillBounds.atSlot(leading.value) ?: return@drawBehind
        val tail = pillBounds.atSlot(trailing.value) ?: return@drawBehind
        val maxStretch = front.width * 0.58f
        if (maxStretch <= 0f || front.height <= 0f) return@drawBehind
        val stretch = (tail.center.x - front.center.x).coerceIn(-maxStretch, maxStretch)
        val width = front.width + abs(stretch)
        val height = front.height * (1f - 0.22f * abs(stretch) / maxStretch)
        val outline = shape.createOutline(Size(width, height), layoutDirection, this)
        translate(front.left + min(0f, stretch), front.center.y - height / 2f) {
            drawOutline(outline, color)
        }
    }
}

private fun Map<Int, Rect>.atSlot(slot: Float): Rect? {
    val index = slot.toInt()
    val start = this[index] ?: return null
    val end = this[ceil(slot).toInt()] ?: return null
    return lerp(start, end, slot - index)
}
