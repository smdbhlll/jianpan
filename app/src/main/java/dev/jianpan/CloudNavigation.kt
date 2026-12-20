package dev.jianpan

import android.content.Intent
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.media3.common.Player
import coil.compose.AsyncImage
import dev.jianpan.core.Node
import dev.jianpan.playback.MusicActivity
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.musicTrack
import dev.jianpan.transfer.ERROR
import dev.jianpan.transfer.QUEUED
import dev.jianpan.transfer.RUNNING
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
private fun CloudToastFeedback(message: String, besideFab: Boolean) {
    val type = MaterialTheme.typography
    Box(
        Modifier.layout { measurable, constraints ->
            val startMargin = CloudSpacing.lg.roundToPx()
            val endMargin = if (besideFab) (CloudSpacing.inset + CloudSpacing.fab + CloudSpacing.sm).roundToPx() else startMargin
            val available = (constraints.maxWidth - startMargin - endMargin).coerceAtLeast(0)
            val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = available))
            val height = if (besideFab) maxOf(child.height, CloudSpacing.fab.roundToPx()) else child.height
            layout(constraints.maxWidth, height) {
                val centered = (constraints.maxWidth - child.width) / 2
                val maxStart = (constraints.maxWidth - endMargin - child.width).coerceAtLeast(startMargin)
                val x = centered.coerceIn(startMargin, maxStart)
                child.placeRelative(x, (height - child.height) / 2)
            }
        }
            .shadow(CloudSpacing.xs, CloudShape.md, ambientColor = FixedColor.black.copy(.14f), spotColor = FixedColor.black.copy(.14f))
            .background(CloudColors.toast, CloudShape.md)
            .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            message,
            style = type.bodyMedium.copy(color = FixedColor.white),
            autoSize = TextAutoSize.StepBased(minFontSize = type.labelSmall.fontSize, maxFontSize = type.bodyMedium.fontSize),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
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
private fun TabIcon(
    destination: Destination,
    page: Int,
    select: (Int) -> Unit,
    modifier: Modifier,
    badgeCount: Int = 0,
    badgeDanger: Boolean = false,
) {
    val selected = destination.page == page
    val tint by animateColorAsState(if (selected) CloudBlue else CloudMuted, Motion.standard(Motion.fast), label = "nav")
    val scale by animateFloatAsState(if (selected && !LocalReduceMotion.current) 1.09f else 1f, Motion.snappy(), label = "tab")
    Column(modifier.heightIn(min = CloudSpacing.navigation).selectable(selected, interactionSource = null,
        indication = null, role = Role.Tab) { select(destination.page) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.scale(scale)) { CloudIcon(destination.icon, tint, CloudSpacing.xl, selected) }
            if (badgeCount > 0) {
                val badgeBg = if (badgeDanger) CloudRed else CloudBlue
                Text(
                    if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = CloudBadgeStyle,
                    color = FixedColor.white,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .offset(x = CloudSpacing.md, y = -CloudSpacing.xs)
                        .background(badgeBg, CircleShape)
                        .padding(horizontal = CloudSpacing.xs, vertical = CloudSpacing.thin),
                )
            }
        }
        Spacer(Modifier.height(CloudSpacing.xs))
        Text(destination.label, color = tint, style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class MiniTrackState(
    val title: String,
    val subtitle: String,
    val artwork: Any?,
    val playing: Boolean,
    val hasNext: Boolean,
)

@Composable
private fun rememberMiniTrack(app: CloudApp): Pair<Player?, MiniTrackState?> {
    val player by PlaybackService.activePlayer.collectAsState()
    var snapshot by remember(player) { mutableStateOf<MiniTrackState?>(null) }
    fun read(current: Player?): MiniTrackState? {
        if (current == null) return null
        val track = current.currentMediaItem.musicTrack ?: return null
        if (!track.belongsTo(app)) return null
        val metadata = current.mediaMetadata
        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: track.node.name
        val subtitle = listOfNotNull(metadata.artist?.toString(), metadata.albumTitle?.toString())
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            .ifBlank { if (track.node.provider == "115") "115 网盘 · 音频" else "百度网盘 · 音频" }
        val playing = current.playWhenReady && current.playbackState != Player.STATE_ENDED
        return MiniTrackState(title, subtitle, metadata.artworkData ?: metadata.artworkUri, playing, current.mediaItemCount > 1)
    }
    DisposableEffect(player, app.profile.id) {
        snapshot = read(player)
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                snapshot = read(p)
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    return player to snapshot
}

@Composable
private fun MiniPlayerBar(
    app: CloudApp,
    player: Player,
    track: MiniTrackState,
    glass: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(
        modifier.fillMaxWidth()
            .shadow(CloudSpacing.sm, CloudShape.lg, ambientColor = FixedColor.black.copy(.06f), spotColor = FixedColor.black.copy(.06f))
            .clip(CloudShape.lg)
            .border(CloudSpacing.hairline, CloudColors.cardBorder, CloudShape.lg)
            .pressable {
                context.startActivity(
                    Intent(context, MusicActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
    ) {
        glass(Modifier.matchParentSize())
        Row(
            Modifier.fillMaxWidth().padding(start = CloudSpacing.sm, end = CloudSpacing.xs, top = CloudSpacing.xs, bottom = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Box(
                Modifier.size(CloudSpacing.tileIcon).clip(CloudShape.sm).background(CloudColors.audioContainer),
                contentAlignment = Alignment.Center,
            ) {
                CloudIcon("audio", CloudColors.audio, CloudSpacing.inset)
                if (track.artwork != null) {
                    AsyncImage(track.artwork, null, app.imageLoader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.subtitle, style = MaterialTheme.typography.labelSmall, color = CloudMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(
                onClick = {
                    if (track.playing) player.pause()
                    else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                        player.play()
                    }
                },
                modifier = Modifier.size(CloudSpacing.tileIcon).semantics {
                    contentDescription = if (track.playing) "暂停音乐" else "播放音乐"
                },
            ) {
                Icon(
                    painterResource(if (track.playing) R.drawable.sym_pause else R.drawable.sym_play_arrow_fill),
                    null,
                    Modifier.size(CloudSpacing.icon),
                    tint = CloudBlue,
                )
            }
            if (track.hasNext) {
                IconButton(
                    onClick = {
                        val next = if (player.hasNextMediaItem()) player.nextMediaItemIndex else 0
                        player.seekToDefaultPosition(next)
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    },
                    modifier = Modifier.size(CloudSpacing.tileIcon).semantics { contentDescription = "下一首" },
                ) {
                    Icon(painterResource(R.drawable.ic_player_next), null, Modifier.size(CloudSpacing.inset), tint = CloudColors.primary)
                }
            }
        }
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
    val transfers by model.transfers.collectAsState()
    val activeTransfers = remember(transfers) { transfers.count { it.status == RUNNING || it.status == QUEUED } }
    val errorTransfers = remember(transfers) { transfers.count { it.status == ERROR } }
    val transferBadge = if (activeTransfers > 0) activeTransfers else errorTransfers
    val transferDanger = activeTransfers == 0 && errorTransfers > 0
    val (musicPlayer, miniTrack) = rememberMiniTrack(model.app)
    val showMiniPlayer = miniTrack != null && musicPlayer != null && !selecting && !management
    BoxWithConstraints(Modifier.fillMaxSize().background(CloudBg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        val wide = maxWidth >= CloudSpacing.wide
        val railGap = if (maxHeight < CloudSpacing.panelMax) CloudSpacing.none else CloudSpacing.sm
        val bottom = selecting || primary && !wide
        val baseSpace = if (bottom) CloudSpacing.clearance else CloudSpacing.lg
        val space = baseSpace + if (showMiniPlayer) CloudSpacing.row else CloudSpacing.none
        CompositionLocalProvider(LocalWide provides wide, LocalClearance provides space) {
            Row(Modifier.fillMaxSize()) {
                if (wide && primary && !selecting) NavigationRail(modifier = Modifier.width(CloudSpacing.rail), containerColor = CloudColors.cardSurface) {
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.verticalScroll(rememberScrollState()).flowingSelection(page, vertical = true)) {
                        sections.forEach { dest ->
                            val isTransfer = dest.page == TRANSFER
                            TabIcon(
                                dest, page, model::openPage,
                                Modifier.fillMaxWidth().padding(vertical = railGap),
                                badgeCount = if (isTransfer) transferBadge else 0,
                                badgeDanger = isTransfer && transferDanger,
                            )
                        }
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
                        if (bottom || showMiniPlayer) Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                            .height(if (bottom && showMiniPlayer) CloudSpacing.clearance + CloudSpacing.toolbar else CloudSpacing.navigation + CloudSpacing.md)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, CloudBg.copy(.55f), CloudBg.copy(.92f)))))
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            AnimatedVisibility(
                                visible = showMiniPlayer,
                                enter = slideInVertically(Motion.gentle()) { if (reduce) 0 else it } + fadeIn(Motion.standard()),
                                exit = slideOutVertically(Motion.standard(Motion.fast)) { if (reduce) 0 else it } + fadeOut(Motion.standard(Motion.fast)),
                            ) {
                                if (musicPlayer != null && miniTrack != null) {
                                    MiniPlayerBar(model.app, musicPlayer, miniTrack, glass)
                                }
                            }
                            AnimatedContent(targetState = if (selecting) 2 else if (bottom) 1 else 0,
                                transitionSpec = {
                                    (slideInVertically(Motion.gentle()) { if (reduce) 0 else it } + fadeIn(Motion.standard())) togetherWith
                                        (slideOutVertically(Motion.standard()) { if (reduce) 0 else it } + fadeOut(Motion.standard(Motion.fast)))
                                }, label = "bar") { state ->
                                if (state != 0) {
                                    Box(Modifier.fillMaxWidth().shadow(CloudSpacing.md, CloudShape.xl,
                                        ambientColor = FixedColor.black.copy(.08f), spotColor = FixedColor.black.copy(.08f))
                                        .clip(CloudShape.xl).border(CloudSpacing.hairline, CloudColors.cardBorder, CloudShape.xl)) {
                                        glass(Modifier.matchParentSize())
                                        if (state == 2) SelectionActionBar(model, action)
                                        else Row(Modifier.fillMaxWidth().flowingSelection(page).testTag("compactBottomBar")) {
                                            sections.forEach { dest ->
                                                val isTransfer = dest.page == TRANSFER
                                                TabIcon(
                                                    dest, page, model::openPage, Modifier.weight(1f),
                                                    badgeCount = if (isTransfer) transferBadge else 0,
                                                    badgeDanger = isTransfer && transferDanger,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        val hasFab = page == FILES && !selecting && !model.searching && !management
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = space)) { data ->
                            CloudToastFeedback(data.visuals.message, hasFab)
                        }
                    }
                }
            }
        }
    }
}
