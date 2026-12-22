package dev.jianpan

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize
import kotlin.math.hypot
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.utils.overScrollHorizontal
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

internal val LocalRevealOrigin = compositionLocalOf<Offset?> { null }

internal fun Modifier.launchFromCenter(longClick: (() -> Unit)? = null, open: (Offset) -> Unit): Modifier = composed {
    var center by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { center = it.localToScreen(it.size.toSize().center) }
        .pressable(longClick = longClick) { open(center) }
}

internal fun Modifier.circularReveal(anchor: Offset?, progress: State<Float>): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { origin = it.positionOnScreen() }.drawWithCache {
        val center = anchor?.minus(origin) ?: Offset(size.width / 2f, CloudSpacing.row.toPx() / 2f)
        val radius = hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))
        val mask = Path()
        onDrawWithContent {
            val fraction = progress.value
            if (fraction >= 1f) drawContent()
            else if (fraction > 0f) {
                mask.rewind()
                mask.addOval(Rect(center, radius * fraction))
                clipPath(mask) { this@onDrawWithContent.drawContent() }
            }
        }
    }
}

@Composable
internal fun Modifier.expandFrom(anchor: Offset?): Modifier {
    if (anchor == null || LocalReduceMotion.current) return this
    val progress = remember(anchor) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, Motion.standard(Motion.medium)) }
    return circularReveal(anchor, progress.asState())
}

@Composable
internal fun Modifier.cloudScrollPhysics(
    scrollBehavior: ScrollBehavior? = null,
    hapticEnd: Boolean = true,
): Modifier {
    val reduced = LocalReduceMotion.current
    val onOffsetChanged: ((Float) -> Unit)? = remember(scrollBehavior) {
        scrollBehavior?.state?.let { state -> { offset -> state.overscrollOffset = offset } }
    }
    var modifier = this
    if (hapticEnd && !reduced) modifier = modifier.scrollEndHaptic()
    if (!reduced) modifier = modifier.overScrollVertical(onOffsetChanged = onOffsetChanged)
    if (scrollBehavior != null) modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
    return modifier
}

@Composable
internal fun Modifier.cloudHorizontalPhysics(): Modifier =
    if (LocalReduceMotion.current) this else overScrollHorizontal()

@Composable
internal fun Modifier.cloudSquircle(
    color: Color,
    cornerRadius: Dp,
    borderColor: Color? = null,
    borderWidth: Dp = CloudSpacing.hairline,
): Modifier {
    val base = squircleSurface(color = color, cornerRadius = cornerRadius)
    return if (borderColor != null && borderColor.alpha > 0f) {
        base.squircleBorder(width = borderWidth, color = borderColor, cornerRadius = cornerRadius)
    } else {
        base
    }
}
