package dev.jianpan

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val HOME = 4
internal const val FILES = 0
internal const val TRANSFER = 1
internal const val SETTINGS = 2
internal const val RESOURCES = 3
internal const val FAVORITES = 5

private data class Destination(val page: Int, val label: String, val icon: String)

private val sections = listOf(
    Destination(HOME, "首页", "home"),
    Destination(FILES, "文件", "folder"),
    Destination(TRANSFER, "传输", "transfer"),
    Destination(SETTINGS, "设置", "settings"),
)

internal val LocalClearance = compositionLocalOf { CloudSpacing.clearance }
internal val LocalWide = compositionLocalOf { false }
internal val LocalPageScrollBehavior = compositionLocalOf<ScrollBehavior?> { null }
internal val LocalTopBarPadding = compositionLocalOf { CloudSpacing.none }

internal open class CloudNotice(val message: String)

internal class DownloadNotice(count: Int) : CloudNotice("已加入 $count 个下载任务")

@Composable
private fun CloudToastFeedback(message: String, besideFab: Boolean) {
    val bodyStyle = CloudType.bodyMedium
    val minStyle = CloudType.labelSmall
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
            .shadow(CloudSpacing.xs, CloudShape.task, ambientColor = FixedColor.black.copy(.14f), spotColor = FixedColor.black.copy(.14f))
            .squircleSurface(color = CloudColors.toast, cornerRadius = CloudRadius.task)
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.insetSmall),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            message,
            style = bodyStyle.copy(color = FixedColor.white),
            autoSize = TextAutoSize.StepBased(minFontSize = minStyle.fontSize, maxFontSize = bodyStyle.fontSize),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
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
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    GlassFloatingToolbar(
        modifier = modifier.fillMaxWidth(),
        backdrop = backdrop,
        cornerRadius = CloudRadius.lg,
        outSidePadding = PaddingValues(0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .pressable {
                    context.startActivity(
                        Intent(context, MusicActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                }
                .padding(start = CloudSpacing.sm, end = CloudSpacing.xs, top = CloudSpacing.xs, bottom = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Box(
                Modifier.size(CloudSpacing.tileIcon)
                    .squircleSurface(CloudColors.audioContainer, CloudRadius.sm),
                contentAlignment = Alignment.Center,
            ) {
                CloudIcon("audio", CloudColors.audio, CloudSpacing.inset)
                if (track.artwork != null) {
                    AsyncImage(track.artwork, null, app.imageLoader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                Text(
                    track.title,
                    style = CloudType.titleSmall,
                    color = CloudColors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.subtitle,
                    style = CloudType.labelSmall,
                    color = CloudMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
internal fun CloudShell(
    model: CloudModel,
    snackbar: SnackbarHostState,
    management: Boolean,
    action: (String, List<Node>) -> Unit,
    dialogs: @Composable () -> Unit = {},
    content: @Composable (Int) -> Unit,
) {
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
    val shellBackdrop = rememberMiuixBackdrop()
    val selectedSectionIndex = sections.indexOfFirst { it.page == page }.coerceAtLeast(0)
    val navItems = sections.map { dest ->
        val isSelected = dest.page == page
        val isTransfer = dest.page == TRANSFER
        val badge: (@Composable () -> Unit)? = if (isTransfer && transferBadge > 0) {
            {
                Badge(
                    containerColor = if (transferDanger) CloudRed else CloudBlue,
                    contentColor = FixedColor.white,
                ) {
                    Text(
                        if (transferBadge > 99) "99+" else transferBadge.toString(),
                        style = CloudBadgeStyle,
                        color = FixedColor.white,
                        maxLines = 1,
                    )
                }
            }
        } else null
        GlassNavigationItem(
            icon = cloudIconVector(dest.icon, filled = isSelected),
            label = dest.label,
            contentDescription = dest.label,
            badge = badge,
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = CloudBg,
        contentWindowInsets = WindowInsets(0),
    ) { _ ->
        CompositionLocalProvider(
            LocalHasMiuixScaffold provides true,
            LocalMiuixBackdrop provides shellBackdrop,
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize()
                    .background(CloudBg)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                val wide = maxWidth >= CloudSpacing.wide
                val bottom = selecting || primary && !wide
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val baseSpace = if (bottom) CloudSpacing.clearance else CloudSpacing.lg
                val space = baseSpace + navBottom + if (showMiniPlayer) CloudSpacing.row else CloudSpacing.none
                CompositionLocalProvider(LocalWide provides wide, LocalClearance provides space) {
                    Row(Modifier.fillMaxSize()) {
                        if (wide && primary && !selecting) {
                            NavigationRail(
                                color = CloudColors.cardSurface,
                                showDivider = true,
                                defaultWindowInsetsPadding = true,
                            ) {
                                sections.forEachIndexed { index, dest ->
                                    val isTransfer = dest.page == TRANSFER
                                    val isSelected = dest.page == page
                                    NavigationRailItem(
                                        selected = isSelected,
                                        onClick = { model.openPage(dest.page) },
                                        icon = cloudIconVector(dest.icon, filled = isSelected),
                                        label = dest.label,
                                        badge = if (isTransfer && transferBadge > 0) {
                                            {
                                                Badge(
                                                    containerColor = if (transferDanger) CloudRed else CloudBlue,
                                                    contentColor = FixedColor.white,
                                                ) {
                                                    Text(
                                                        if (transferBadge > 99) "99+" else transferBadge.toString(),
                                                        style = CloudBadgeStyle,
                                                        color = FixedColor.white,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        } else null,
                                    )
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                            Box(
                                Modifier.widthIn(max = CloudSpacing.contentWidth)
                                    .fillMaxSize(),
                            ) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .then(if (shellBackdrop != null) Modifier.layerBackdrop(shellBackdrop) else Modifier)
                                        .background(CloudBg),
                                ) {
                                    AnimatedContent(
                                        targetState = page,
                                        transitionSpec = {
                                            if (reveal != null && initialState == HOME) {
                                                EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
                                            } else {
                                                (fadeIn(Motion.standard(Motion.fast)) + slideInVertically(Motion.standard(Motion.fast)) { displacement }) togetherWith
                                                    fadeOut(Motion.standard(Motion.fast))
                                            }
                                        },
                                        label = "section",
                                    ) { target ->
                                        val mask = if (target == page && reveal != null) {
                                            val progress = transition.animateFloat({ Motion.standard(Motion.medium) }, label = "home-reveal") {
                                                if (it == EnterExitState.PreEnter) 0f else 1f
                                            }
                                            Modifier.circularReveal(reveal, progress)
                                        } else Modifier
                                        Box(Modifier.fillMaxSize().then(mask).background(CloudBg)) { content(target) }
                                    }
                                }

                                if (bottom || showMiniPlayer) {
                                    Box(
                                        Modifier.fillMaxWidth()
                                            .align(Alignment.BottomCenter)
                                            .height(
                                                navBottom + if (bottom && showMiniPlayer) CloudSpacing.clearance + CloudSpacing.toolbar
                                                else CloudSpacing.navigation + CloudSpacing.md,
                                            )
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, CloudBg.copy(.52f), CloudBg.copy(.90f)),
                                                ),
                                            ),
                                    )
                                }

                                Column(
                                    Modifier.align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                                ) {
                                    AnimatedVisibility(
                                        visible = showMiniPlayer,
                                        enter = slideInVertically(Motion.gentle()) { if (reduce) 0 else it } + fadeIn(Motion.standard()),
                                        exit = slideOutVertically(Motion.standard(Motion.fast)) { if (reduce) 0 else it } + fadeOut(Motion.standard(Motion.fast)),
                                    ) {
                                        if (musicPlayer != null && miniTrack != null) {
                                            MiniPlayerBar(model.app, musicPlayer, miniTrack, shellBackdrop)
                                        }
                                    }

                                    AnimatedVisibility(
                                        visible = selecting,
                                        enter = slideInVertically(Motion.gentle()) { if (reduce) 0 else it } + fadeIn(Motion.standard()),
                                        exit = slideOutVertically(Motion.standard(Motion.fast)) { if (reduce) 0 else it } + fadeOut(Motion.standard(Motion.fast)),
                                    ) {
                                        GlassFloatingToolbar(
                                            modifier = Modifier.fillMaxWidth(),
                                            backdrop = shellBackdrop,
                                            cornerRadius = CloudRadius.xl,
                                            outSidePadding = PaddingValues(0.dp),
                                        ) {
                                            SelectionActionBar(model, action)
                                        }
                                    }

                                    if (!wide) {
                                        GlassNavigationBar(
                                            items = navItems,
                                            selectedIndex = selectedSectionIndex,
                                            onSelect = { idx -> sections.getOrNull(idx)?.let { model.openPage(it.page) } },
                                            backdrop = shellBackdrop,
                                            visible = primary && !selecting,
                                            defaultWindowInsetsPadding = false,
                                            selectedColor = CloudBlue,
                                            unselectedColor = CloudMuted,
                                            indicatorColor = CloudBlue.copy(alpha = if (CloudColors.isDark) 0.22f else 0.12f),
                                            indicatorPressedColor = CloudBlue.copy(alpha = if (CloudColors.isDark) 0.34f else 0.20f),
                                            modifier = Modifier.fillMaxWidth().testTag("compactBottomBar"),
                                        )
                                    }
                                }

                                val hasFab = page == FILES && !selecting && !model.searching && !management
                                SnackbarHost(
                                    state = snackbar,
                                    modifier = Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = space),
                                ) { data ->
                                    CloudToastFeedback(data.visuals.message, hasFab)
                                }
                            }
                        }
                    }
                }
            }
            dialogs()
        }
    }
}
