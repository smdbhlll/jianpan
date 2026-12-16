package dev.jianpan

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import dev.jianpan.core.Node
import dev.jianpan.ui.CloudModel

internal const val HOME = 4
internal const val FILES = 0
internal const val TRANSFER = 1
internal const val SETTINGS = 2
internal const val RESOURCES = 3
internal const val FAVORITES = 5
private data class Destination(val page: Int, val label: String, val icon: String)
private val sections = listOf(Destination(HOME, "首页", "home"), Destination(FILES, "文件", "folder"),
    Destination(TRANSFER, "传输", "transfer"), Destination(SETTINGS, "设置", "settings"))
internal val LocalClearance = compositionLocalOf { CloudSpacing.clearance }
internal val LocalWide = compositionLocalOf { false }

internal open class CloudNotice(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

internal class DownloadNotice(count: Int) : CloudNotice("已加入 $count 个下载任务")

@Composable
private fun DownloadFeedback(notice: DownloadNotice, besideFab: Boolean) {
    val type = MaterialTheme.typography
    BasicText(
        notice.message,
        modifier = Modifier.layout { measurable, constraints ->
            val margin = CloudSpacing.lg.roundToPx()
            val end = if (besideFab) (CloudSpacing.inset + CloudSpacing.fab + CloudSpacing.sm).roundToPx() else margin
            val available = (constraints.maxWidth - margin - end).coerceAtLeast(0)
            val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = available))
            val height = if (besideFab) maxOf(child.height, CloudSpacing.fab.roundToPx()) else child.height
            layout(constraints.maxWidth, height) {
                val centered = (constraints.maxWidth - child.width) / 2
                child.placeRelative(minOf(centered, margin + available - child.width), (height - child.height) / 2)
            }
        }.background(CloudColors.toast, CloudShape.md).padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
        style = type.bodyMedium.copy(color = FixedColor.white),
        autoSize = TextAutoSize.StepBased(minFontSize = type.labelSmall.fontSize, maxFontSize = type.bodyMedium.fontSize),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Modifier.flowingSelection(page: Int, vertical: Boolean = false): Modifier {
    val index = sections.indexOfFirst { it.page == page }.coerceAtLeast(0).toFloat()
    val reduced = LocalReduceMotion.current
    val lead = animateFloatAsState(index, if (reduced) snap() else Motion.snappy(), label = "tab-lead")
    val tail = animateFloatAsState(index, if (reduced) snap() else Motion.trailingEdge(), label = "tab-tail")
    val tint = CloudColors.navIndicator
    return drawBehind {
        val slot = (if (vertical) size.height else size.width) / sections.size
        val first = minOf(lead.value, tail.value).coerceAtLeast(0f) * slot
        val last = (maxOf(lead.value, tail.value) + 1f).coerceAtMost(sections.size.toFloat()) * slot
        val inset = CloudSpacing.compact.toPx()
        val verticalInset = CloudSpacing.xs.toPx()
        val left = if (vertical) 0f else if (layoutDirection == LayoutDirection.Rtl) size.width - last else first
        val top = if (vertical) first else 0f
        val width = (if (vertical) size.width else last - first) - inset * 2
        val height = (if (vertical) last - first else size.height) - verticalInset * 2
        drawRoundRect(tint, Offset(left + inset, top + verticalInset), Size(width, height), CornerRadius(minOf(width, height) / 2))
    }
}

@Composable
private fun TabIcon(destination: Destination, page: Int, select: (Int) -> Unit, modifier: Modifier) {
    val selected = destination.page == page
    val tint by animateColorAsState(if (selected) CloudBlue else CloudMuted, Motion.standard(Motion.fast), label = "nav")
    val scale by animateFloatAsState(if (selected && !LocalReduceMotion.current) 1.09f else 1f, Motion.snappy(), label = "tab")
    Column(modifier.heightIn(min = CloudSpacing.navigation).selectable(selected, interactionSource = null,
        indication = null, role = Role.Tab) { select(destination.page) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.scale(scale)) { CloudIcon(destination.icon, tint, CloudSpacing.xl, selected) }
        Spacer(Modifier.height(CloudSpacing.xs))
        Text(destination.label, color = tint, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun GlassHost(modifier: Modifier, viewport: Modifier = Modifier, content: @Composable () -> Unit,
    overlay: @Composable BoxScope.(@Composable (Modifier) -> Unit) -> Unit) {
    val enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val layer = if (enabled) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier) {
        val recording = if (layer == null) Modifier else Modifier.onGloballyPositioned {
            origin = it.positionInRoot()
        }.drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
        Box(Modifier.fillMaxSize().then(viewport).then(recording)) { content() }
        overlay { mask ->
            var position by remember { mutableStateOf(Offset.Zero) }
            val radius = with(LocalDensity.current) { CloudSpacing.inset.toPx() }
            val effect = remember(radius) { if (enabled) BlurEffect(radius, radius, TileMode.Clamp) else null }
            if (layer != null) Box(mask.onGloballyPositioned { position = it.positionInRoot() }
                .graphicsLayer { renderEffect = effect; clip = true }.drawBehind {
                    val delta = origin - position
                    translate(delta.x, delta.y) { drawLayer(layer) }
                })
            Box(mask.background(CloudColors.navSurface))
        }
    }
}

@Composable
internal fun CloudShell(model: CloudModel, snackbar: SnackbarHostState, management: Boolean,
    action: (String, List<Node>) -> Unit, content: @Composable (Int) -> Unit) {
    val page = model.page
    val selecting = model.selected.isNotEmpty()
    val reduce = LocalReduceMotion.current
    val reveal = model.pageOrigin.takeUnless { reduce }
    val primary = !management && !model.searching && page != RESOURCES && page != FAVORITES
    val displacement = with(LocalDensity.current) { if (reduce) 0 else CloudSpacing.sm.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxSize().background(CloudBg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        val wide = maxWidth >= CloudSpacing.wide
        val railGap = if (maxHeight < CloudSpacing.panelMax) CloudSpacing.none else CloudSpacing.sm
        val bottom = selecting || primary && !wide
        val space = if (bottom) CloudSpacing.clearance else CloudSpacing.lg
        CompositionLocalProvider(LocalWide provides wide, LocalClearance provides space) {
            Row(Modifier.fillMaxSize()) {
                if (wide && primary && !selecting) NavigationRail(modifier = Modifier.width(CloudSpacing.rail), containerColor = CloudColors.cardSurface) {
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.verticalScroll(rememberScrollState()).flowingSelection(page, vertical = true)) {
                        sections.forEach { TabIcon(it, page, model::openPage, Modifier.fillMaxWidth().padding(vertical = railGap)) }
                    }
                    Spacer(Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    GlassHost(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize().statusBarsPadding().navigationBarsPadding(), content = {
                        AnimatedContent(targetState = page, transitionSpec = {
                            if (reveal != null && initialState == HOME) EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
                            else (fadeIn(Motion.standard(Motion.fast)) + slideInVertically(Motion.standard(Motion.fast)) { displacement }) togetherWith
                                fadeOut(Motion.standard(Motion.fast))
                        }, label = "section") { target ->
                            val mask = if (target == page && reveal != null) {
                                val progress = transition.animateFloat({ Motion.standard(Motion.medium) }, label = "home-reveal") {
                                    if (it == EnterExitState.PreEnter) 0f else 1f
                                }
                                Modifier.circularReveal(reveal, progress)
                            } else Modifier
                            Box(Modifier.fillMaxSize().then(mask).background(CloudBg)) { content(target) }
                        }
                    }) { glass ->
                        if (bottom) Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).height(CloudSpacing.clearance)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, CloudBg.copy(.8f), CloudBg))))
                        AnimatedContent(targetState = if (selecting) 2 else if (bottom) 1 else 0,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                            transitionSpec = {
                                (slideInVertically(Motion.gentle()) { if (reduce) 0 else it } + fadeIn(Motion.standard())) togetherWith
                                    (slideOutVertically(Motion.standard()) { if (reduce) 0 else it } + fadeOut(Motion.standard(Motion.fast)))
                            }, label = "bar") { state ->
                            if (state != 0) {
                                Box(Modifier.fillMaxWidth().shadow(CloudSpacing.lg, CloudShape.xl,
                                    ambientColor = FixedColor.black.copy(.08f), spotColor = FixedColor.black.copy(.08f))
                                    .clip(CloudShape.xl).border(CloudSpacing.hairline, CloudColors.cardBorder, CloudShape.xl)) {
                                    glass(Modifier.matchParentSize())
                                    if (state == 2) SelectionActionBar(model, action)
                                    else Row(Modifier.fillMaxWidth().flowingSelection(page).testTag("compactBottomBar")) {
                                        sections.forEach { TabIcon(it, page, model::openPage, Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        val hasFab = page == FILES && !selecting && !model.searching && !management
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = space)) { data ->
                            val notice = data.visuals
                            if (notice is DownloadNotice) DownloadFeedback(notice, hasFab)
                            else Snackbar(data, modifier = Modifier.padding(horizontal = CloudSpacing.lg)
                                .padding(bottom = if (hasFab) CloudSpacing.row else CloudSpacing.none),
                                shape = CloudShape.md, containerColor = CloudColors.toast, contentColor = FixedColor.white)
                        }
                    }
                }
            }
        }
    }
}
