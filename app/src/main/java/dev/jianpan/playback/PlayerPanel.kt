package dev.jianpan.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.*
import dev.jianpan.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal enum class Panel(val title: String) {
    MENU("播放菜单"),
    SPEED("播放速度"),
    ROUTE("画质与线路"),
    TRACKS("音轨与字幕"),
    AUDIO("音轨"),
    SUBTITLE("字幕"),
    SIZE("画面比例"),
    TIMER("睡眠定时"),
    MODE("播放方式"),
    QUEUE("播放列表"),
    MARKS("播放标记"),
    PINS("快捷按钮"),
    GESTURES("手势设置"),
    INFO("视频信息"),
}

internal data class PlayerTile(
    val label: String,
    val icon: Int,
    val active: Boolean = false,
    val run: () -> Unit,
)

@Composable
internal fun PlayerTiles(tiles: List<PlayerTile>) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.md),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
    ) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.compact)) {
                for (tile in row) {
                    Column(
                        Modifier.weight(1f)
                            .squircleSurface(
                                color = if (tile.active) CloudColors.selectedSurface else CloudColors.cardSurfaceMuted,
                                cornerRadius = CloudRadius.md,
                            )
                            .pressable(click = tile.run)
                            .padding(vertical = CloudSpacing.insetSmall),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            painterResource(tile.icon),
                            null,
                            Modifier.size(CloudSpacing.icon),
                            tint = if (tile.active) CloudBlue else FixedColor.white,
                        )
                        Spacer(Modifier.height(CloudSpacing.xs))
                        Text(
                            tile.label,
                            style = CloudType.labelMedium,
                            color = if (tile.active) CloudBlue else FixedColor.white,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun PlayerPanel(
    page: Panel,
    canGoBack: Boolean,
    back: () -> Unit,
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxWidth > maxHeight
        Box(
            Modifier.fillMaxSize()
                .background(CloudColors.scrim)
                .clickable(
                    remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = "关闭面板",
                    onClick = close,
                )
        )
        Surface(
            modifier =
                (if (side)
                        Modifier.align(Alignment.CenterEnd)
                            .padding(CloudSpacing.insetSmall)
                            .width(minOf(CloudSpacing.playerSide, maxWidth * .57f))
                            .fillMaxHeight()
                    else
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .heightIn(max = maxHeight * .72f))
                    .semantics { paneTitle = page.title },
            shape = if (side) CloudShape.xl else CloudShape.sheet,
            color = CloudColors.sheet,
            contentColor = FixedColor.white,
        ) {
            Column(Modifier.padding(vertical = CloudSpacing.sm)) {
                if (!side) Box(
                    Modifier.align(Alignment.CenterHorizontally)
                        .size(CloudSpacing.handle, CloudSpacing.xs)
                        .background(CloudColors.tertiary, CloudShape.pill)
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canGoBack)
                        IconButton(onClick = back) {
                            Icon(
                                painterResource(R.drawable.ic_player_back),
                                contentDescription = "返回上级菜单",
                                tint = FixedColor.white,
                            )
                        }
                    Text(
                        page.title,
                        Modifier.weight(1f).padding(start = CloudSpacing.insetSmall),
                        style = CloudType.titleMedium,
                        color = FixedColor.white,
                    )
                    CloudTextButton(onClick = close) { Text("完成") }
                }
                key(page) {
                    Column(
                        Modifier.fillMaxWidth()
                            .overScrollVertical()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = CloudSpacing.sm)
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
internal fun SleepTimerOptions(left: Long, select: (Long) -> Unit) {
    CloudMenuNote(if (left > 0) "将在 ${playbackClock(left + 999)} 后暂停" else "定时结束后暂停播放")
    if (left > 0) CloudMenuLink("取消定时") { select(0) }
    for (minutes in listOf(5, 15, 30, 45, 60, 90)) {
        CloudMenuLink("$minutes 分钟") { select(minutes * 60_000L) }
    }
}

internal fun playbackClock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val locale = java.util.Locale.ROOT
    return if (s >= 3600) String.format(locale, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(locale, "%02d:%02d", s / 60, s % 60)
}
