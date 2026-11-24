package dev.jianpan.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.R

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
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (tile in row) {
                    Column(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (tile.active) Color(0xFF394765) else Color(0xFF303239))
                            .clickable(onClick = tile.run)
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            painterResource(tile.icon),
                            null,
                            Modifier.size(22.dp),
                            tint =
                                if (tile.active) MaterialTheme.colorScheme.primary else Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tile.label,
                            style = MaterialTheme.typography.labelMedium,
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
                .background(Color.Black.copy(alpha = .28f))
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
                            .padding(10.dp)
                            .width(minOf(336.dp, maxWidth * .57f))
                            .fillMaxHeight()
                    else
                        Modifier.align(Alignment.BottomCenter)
                            .padding(8.dp)
                            .fillMaxWidth()
                            .heightIn(max = maxHeight * .72f))
                    .semantics { paneTitle = page.title },
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFA202228),
            contentColor = Color.White,
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canGoBack)
                        IconButton(onClick = back) {
                            Icon(painterResource(R.drawable.ic_player_back), "返回上级菜单")
                        }
                    Text(
                        page.title,
                        Modifier.weight(1f).padding(start = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = close) { Text("完成") }
                }
                key(page) {
                    Column(
                        Modifier.fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 8.dp)
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

internal fun playbackClock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val locale = java.util.Locale.ROOT
    return if (s >= 3600) String.format(locale, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(locale, "%02d:%02d", s / 60, s % 60)
}
