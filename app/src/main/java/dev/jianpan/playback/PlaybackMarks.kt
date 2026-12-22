package dev.jianpan.playback

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import dev.jianpan.*
import dev.jianpan.core.Node
import dev.jianpan.core.playbackProgressKey
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun PlaybackMarks(owner: String, node: Node?, player: Player?, close: () -> Unit) {
    if (owner.isBlank() || node == null || player == null) {
        CloudMenuNote("打开网盘视频后可保存播放标记")
        return
    }
    val context = LocalContext.current
    val store = remember(context) { context.getSharedPreferences("playback_marks", 0) }
    val key = remember(owner, node) { playbackProgressKey(owner, node) }
    var marks by
        remember(key) {
            mutableStateOf(
                store.getString(key, "").orEmpty().split(',').mapNotNull(String::toLongOrNull)
            )
        }
    fun save(values: List<Long>) {
        marks = values
        store
            .edit()
            .apply {
                if (values.isEmpty()) remove(key) else putString(key, values.joinToString(","))
            }
            .apply()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.control)) {
        ActionButton(
            onClick = {
                val ms = player.currentPosition.coerceAtLeast(0)
                if (marks.none { it / 1000 == ms / 1000 }) save((marks + ms).sorted())
            },
            enabled = player.isCurrentMediaItemSeekable && marks.size < 100,
            secondary = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("标记当前位置")
        }
        if (marks.isEmpty()) CloudMenuNote("还没有标记。保存后可随时跳回这一刻。")
        for (ms in marks) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CloudTextButton(
                    onClick = {
                        player.seekTo(ms)
                        close()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(playbackClock(ms))
                }
                CloudTextButton(onClick = { save(marks - ms) }, color = CloudRed) { Text("移除") }
            }
        }
    }
}
