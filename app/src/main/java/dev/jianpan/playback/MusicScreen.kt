package dev.jianpan.playback

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import coil.compose.AsyncImage
import dev.jianpan.*
import dev.jianpan.R
import dev.jianpan.ui.IconAction
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private enum class MusicPanel(val title: String) {
    TIMER("定时关闭"), MODE("播放方式"), QUEUE("播放列表")
}

private enum class MusicMode(val label: String, val icon: Int, val repeat: Int) {
    ORDER("顺序播放", R.drawable.sym_order, Player.REPEAT_MODE_OFF),
    ALL("列表循环", R.drawable.ic_player_repeat, Player.REPEAT_MODE_ALL),
    ONE("单曲循环", R.drawable.sym_repeat_one, Player.REPEAT_MODE_ONE),
    SHUFFLE("随机播放", R.drawable.sym_shuffle, Player.REPEAT_MODE_ALL);

    companion object {
        fun from(player: Player) = if (player.shuffleModeEnabled) SHUFFLE
            else entries.first { it.repeat == player.repeatMode }
    }
}

private class MusicState(player: Player) {
    val track = player.currentMediaItem.musicTrack
    val metadata = player.mediaMetadata
    val index = player.currentMediaItemIndex
    val count = player.mediaItemCount
    val duration = player.duration.coerceAtLeast(0)
    val seekable = player.isCurrentMediaItemSeekable && duration > 0
    val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
    val loading = player.playbackState == Player.STATE_BUFFERING
    val error = player.playerError != null
    val mode = MusicMode.from(player)
}

@Composable
internal fun MusicScreen(player: Player?, failed: Boolean, close: () -> Unit) {
    var panel by remember { mutableStateOf<MusicPanel?>(null) }
    var state by remember(player) { mutableStateOf(player?.let(::MusicState)) }
    var left by remember(player) { mutableLongStateOf(PlaybackService.sleepRemainingMs()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.currentMediaItem.musicTrack == null) close() else state = MusicState(player)
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(player, left > 0) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (left > 0) {
                left = PlaybackService.sleepRemainingMs()
                delay(1000)
            }
        }
    }
    val current = state
    val backdrop = Brush.verticalGradient(
        listOf(CloudColors.musicGlowStart, CloudColors.musicGlowEnd.copy(alpha = 0.45f), CloudBg)
    )
    Box(
        Modifier.fillMaxSize().background(CloudBg).background(backdrop).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth()
                    .heightIn(min = CloudSpacing.touch)
                    .padding(horizontal = CloudSpacing.sm)
            ) {
                IconAction("down", "收起播放器", close)
                Text(
                    "正在播放",
                    Modifier.align(Alignment.Center),
                    style = CloudType.titleMedium,
                    color = CloudColors.primary,
                )
                if (player != null) {
                    Row(
                        Modifier.align(Alignment.CenterEnd)
                            .heightIn(min = CloudSpacing.touch)
                            .widthIn(min = CloudSpacing.touch)
                            .clip(CloudShape.pill)
                            .semantics { contentDescription = "定时关闭" }
                            .pressable { panel = MusicPanel.TIMER }
                            .padding(horizontal = CloudSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (left > 0) Text(
                            playbackClock(left + 999),
                            Modifier.padding(end = CloudSpacing.xs),
                            color = CloudBlue,
                            style = CloudType.labelMedium,
                        )
                        Icon(
                            painterResource(R.drawable.ic_player_timer),
                            null,
                            Modifier.size(CloudSpacing.icon),
                            tint = if (left > 0) CloudBlue else CloudColors.primary,
                        )
                    }
                }
            }
            if (player != null && current?.track != null) {
                MusicBody(player, current) { panel = it }
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (failed) Text("无法打开音乐，请返回网盘重试", style = CloudType.bodyMedium, color = CloudRed)
                else CloudFileLoadingStatus("正在加载音乐")
            }
        }
    }
    val page = panel ?: return
    if (player == null || current?.track == null) return
    CloudSheet({ panel = null }) {
        Row(
            Modifier.padding(start = CloudSpacing.lg, end = CloudSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                page.title,
                Modifier.weight(1f),
                style = CloudType.titleLarge,
                color = CloudColors.primary,
            )
            if (page == MusicPanel.QUEUE) Text(
                "${current.index + 1} / ${current.count}",
                color = CloudMuted,
                style = CloudType.bodySmall,
            )
            IconAction("close", "关闭${page.title}") { panel = null }
        }
        when (page) {
            MusicPanel.QUEUE -> MusicQueue(player, current) { panel = null }
            MusicPanel.MODE -> Column(Modifier.overScrollVertical().verticalScroll(rememberScrollState())) {
                MusicMode.entries.forEach { mode ->
                    CloudMenuChoice(mode.label, mode == current.mode) {
                        player.shuffleModeEnabled = mode == MusicMode.SHUFFLE
                        player.repeatMode = mode.repeat
                        panel = null
                    }
                }
            }
            MusicPanel.TIMER -> Column(Modifier.overScrollVertical().verticalScroll(rememberScrollState())) {
                SleepTimerOptions(left) { duration ->
                    PlaybackService.setSleepTimer(duration)
                    left = PlaybackService.sleepRemainingMs()
                    panel = null
                }
            }
        }
    }
}

@Composable
private fun MusicBody(player: Player, state: MusicState, open: (MusicPanel) -> Unit) {
    val node = state.track?.node ?: return
    val metadata = state.metadata
    val title = metadata.title?.takeIf { it.isNotBlank() } ?: node.name
    val details = listOfNotNull(metadata.artist, metadata.albumTitle).filter { it.isNotBlank() }
        .distinct().joinToString(" · ").ifBlank {
            listOf(if (node.provider == "115") "115 网盘" else "百度网盘", node.extension.uppercase())
                .filter { it.isNotBlank() }.joinToString(" · ")
        }
    val controls = @Composable {
        Column(
            Modifier.widthIn(max = CloudSpacing.wide).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Text(
                title.toString(),
                textAlign = TextAlign.Center,
                style = CloudType.headlineMedium,
                color = CloudColors.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                details,
                color = CloudMuted,
                style = CloudType.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.error) Text("音乐加载失败，请重试或切换歌曲", color = CloudRed, style = CloudType.bodySmall)
            Spacer(Modifier.height(CloudSpacing.sm))
            CloudCard(Modifier.fillMaxWidth(), cornerRadius = CloudRadius.xl) {
                Column(
                    Modifier.cloudLoadingEdge(state.loading)
                        .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.lg),
                ) {
                    key(state.index) { MusicProgress(player, state) }
                    MusicControls(player, state, open)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = CloudSpacing.lg)) {
        if (maxWidth >= CloudSpacing.wide && maxWidth > maxHeight) {
            val cover = minOf(maxWidth * .42f, maxHeight - CloudSpacing.lg).coerceAtLeast(CloudSpacing.none)
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MusicCover(metadata, state.playing, Modifier.size(cover))
                Box(
                    Modifier.weight(1f)
                        .overScrollVertical()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = CloudSpacing.md)
                ) { controls() }
            }
        } else {
            val cover = minOf(maxWidth - CloudSpacing.xxl, maxHeight * .5f, CloudSpacing.previewMax)
                .coerceAtLeast(CloudSpacing.none)
            Column(
                Modifier.fillMaxWidth()
                    .overScrollVertical()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(vertical = CloudSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                MusicCover(metadata, state.playing, Modifier.size(cover))
                Box(Modifier.padding(top = CloudSpacing.xl)) { controls() }
            }
        }
    }
}

@Composable
private fun MusicCover(metadata: MediaMetadata, playing: Boolean, modifier: Modifier) {
    val colors = CloudColors
    val app = LocalContext.current.applicationContext as CloudApp
    val reduced = LocalReduceMotion.current
    val coverScale by animateFloatAsState(
        targetValue = if (playing || reduced) 1f else 0.94f,
        animationSpec = if (reduced) snap() else Motion.gentle(),
        label = "cover-scale",
    )
    Box(
        modifier.scale(coverScale)
            .shadow(
                elevation = if (playing) CloudSpacing.xl else CloudSpacing.md,
                shape = CloudShape.xl,
                ambientColor = colors.audio.copy(alpha = 0.18f),
                spotColor = FixedColor.black.copy(alpha = 0.18f),
            )
            .clip(CloudShape.xl)
            .squircleBorder(CloudSpacing.hairline, colors.cardBorder, CloudRadius.xl)
            .background(Brush.linearGradient(listOf(colors.videoContainer, colors.audioContainer))),
        contentAlignment = Alignment.Center,
    ) {
        for (fraction in listOf(.84f, .76f, .68f)) {
            Box(Modifier.fillMaxSize(fraction).border(CloudSpacing.thin, colors.audio.copy(alpha = .16f), CloudShape.pill))
        }
        Box(Modifier.fillMaxSize(.48f).background(colors.cardSurface, CloudShape.pill), contentAlignment = Alignment.Center) {
            CloudIcon("audio", colors.audio, CloudSpacing.illustration)
        }
        val artwork = metadata.artworkData ?: metadata.artworkUri
        if (artwork != null) AsyncImage(artwork, null, app.imageLoader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun MusicProgress(player: Player, state: MusicState) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player, state.playing, state.duration) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position = player.currentPosition
                delay(if (state.playing) 500 else 1000)
            }
        }
    }
    val duration = state.duration
    val fraction = drag ?: if (duration == 0L) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
    Column(Modifier.padding(horizontal = CloudSpacing.xs), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
        Slider(
            value = fraction,
            onValueChange = { drag = it },
            enabled = state.seekable,
            onValueChangeFinished = {
                drag?.let {
                    position = (it * duration).toLong()
                    player.seekTo(position)
                }
                drag = null
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "播放进度" },
            height = 24.dp,
            colors = SliderDefaults.sliderColors(
                foregroundColor = CloudBlue,
                backgroundColor = CloudColors.cardSurfaceMuted,
                thumbColor = FixedColor.white,
            ),
            hapticEffect = SliderDefaults.SliderHapticEffect.Edge,
        )
        val elapsed = if (drag == null) position else (fraction * duration).toLong()
        val remainingText = if (duration == 0L) "--:--" else "-" + playbackClock((duration - elapsed).coerceAtLeast(0L))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "已播 ${playbackClock(elapsed)}",
                modifier = Modifier.weight(1f),
                style = CloudType.bodySmall,
                color = CloudMuted,
                maxLines = 1,
            )
            Text(
                "总计 ${if (duration == 0L) "--:--" else playbackClock(duration)}",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = CloudType.bodySmall,
                color = CloudMuted,
                maxLines = 1,
            )
            Text(
                "剩余 $remainingText",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                style = CloudType.bodySmall,
                color = CloudMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MusicControls(player: Player, state: MusicState, open: (MusicPanel) -> Unit) {
    @Composable
    fun control(icon: Int, label: String, skip: Boolean = false, click: () -> Unit) {
        val enabled = !skip || state.count > 1
        IconButton(onClick = click, enabled = enabled) {
            Icon(
                painterResource(icon),
                contentDescription = label,
                modifier = Modifier.size(if (skip) CloudSpacing.largeIcon else CloudSpacing.xl),
                tint = if (enabled) CloudColors.primary else CloudMuted.copy(alpha = 0.45f),
            )
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        control(state.mode.icon, "播放方式：${state.mode.label}") { open(MusicPanel.MODE) }
        control(R.drawable.ic_player_previous, "上一首", true) {
            playAt(player, if (player.hasPreviousMediaItem()) player.previousMediaItemIndex else state.count - 1)
        }
        Button(
            onClick = {
                if (state.error) {
                    player.prepare()
                    player.play()
                } else if (state.playing) player.pause()
                else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                    player.play()
                }
            },
            modifier = Modifier.size(CloudSpacing.row),
            cornerRadius = CloudRadius.pill,
            minWidth = CloudSpacing.row,
            minHeight = CloudSpacing.row,
            insideMargin = PaddingValues(0.dp),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            val (iconRes, label) = when {
                state.error -> R.drawable.sym_refresh to "重试"
                state.playing -> R.drawable.sym_pause to "暂停"
                else -> R.drawable.sym_play_arrow_fill to "播放"
            }
            Icon(
                painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(CloudSpacing.xxl),
                tint = MiuixTheme.colorScheme.onPrimary,
            )
        }
        control(R.drawable.ic_player_next, "下一首", true) {
            playAt(player, if (player.hasNextMediaItem()) player.nextMediaItemIndex else 0)
        }
        control(R.drawable.ic_player_queue, "播放列表") { open(MusicPanel.QUEUE) }
    }
}

private fun playAt(player: Player, index: Int) {
    player.seekToDefaultPosition(index)
    if (player.playbackState == Player.STATE_IDLE) player.prepare()
    player.play()
}

@Composable
private fun MusicQueue(player: Player, state: MusicState, close: () -> Unit) {
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 2).coerceAtLeast(0))
    LazyColumn(
        Modifier.heightIn(max = CloudSpacing.panelMax).cloudScrollPhysics(),
        state = scroll,
        contentPadding = PaddingValues(bottom = CloudSpacing.sm),
    ) {
        items(state.count) { index ->
            val item = player.getMediaItemAt(index)
            CloudMenuChoice(item.mediaMetadata.title?.toString().orEmpty(), index == state.index) {
                if (index != state.index) playAt(player, index)
                close()
            }
            if (index < state.count - 1) CloudInsetDivider(startIndent = CloudSpacing.lg)
        }
    }
}
