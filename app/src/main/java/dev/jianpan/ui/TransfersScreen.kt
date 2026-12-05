package dev.jianpan.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import dev.jianpan.core.bytes
import dev.jianpan.core.parentPath
import dev.jianpan.transfer.*

private fun transferCategory(task: Transfer) =
    when (task.status) {
        DONE -> 1
        ERROR -> 2
        else -> 0
    }

@Composable
internal fun TransfersScreen(model: CloudModel, openFiles: () -> Unit, export: (Transfer) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val all by model.transfers.collectAsState()
    val shown = all.filter { transferCategory(it) == tab }.asReversed()
    val removeTask = removeId?.let { id -> all.firstOrNull { it.id == id } }
    LaunchedEffect(removeId, removeTask == null) {
        if (removeId != null && removeTask == null) removeId = null
    }
    Column(Modifier.fillMaxSize()) {
        Surface(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
            shape = RoundedCornerShape(16.dp),
            color = CloudColors.cardSurface,
            border = BorderStroke(0.75.dp, CloudColors.cardBorder),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("进行中", "已完成", "错误").forEachIndexed { index, label ->
                    val count = all.count { transferCategory(it) == index }
                    val selected = tab == index
                    val bg by
                        animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent,
                            tween(180),
                            label = "TransferTabBg",
                        )
                    val fg by
                        animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.onPrimaryContainer else CloudMuted,
                            tween(180),
                            label = "TransferTabFg",
                        )
                    Box(
                        Modifier.weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .selectable(selected = selected, role = Role.Tab) { tab = index }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$label ($count)",
                            color = fg,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EmptyContent(
                    listOf("暂无传输任务", "暂无已完成任务", "暂无失败任务")[tab],
                    when (tab) {
                        0 -> "在首页上传文件，或从文件菜单下载。"
                        1 -> "完成的上传和下载会记录在这里。"
                        else -> "传输遇到问题时，可以在这里查看原因和重试。"
                    },
                    icon = "transfer",
                    action = if (tab == 0) ({ FilledTonalButton(onClick = openFiles) { Text("返回文件") } }) else null,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding =
                    PaddingValues(
                        start = CloudSpacing.lg,
                        end = CloudSpacing.lg,
                        top = CloudSpacing.xs,
                        bottom = CloudSpacing.lg,
                    ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                items(shown, key = { it.id }) { task ->
                    TransferCard(
                        task,
                        savedPath =
                            if (task.upload && task.status == DONE)
                                model.api.displayPath(parentPath(task.node.path))
                            else "",
                        remove = { removeId = task.id },
                        action = { model.transferAction(task, it) },
                        export = { export(task) },
                    )
                }
            }
        }
    }
    removeTask?.let { task ->
        CloudDialog(
            onDismissRequest = { removeId = null },
            title = { Text("移除传输记录？") },
            text = {
                Text(
                    when {
                        task.status == DONE && !task.upload -> "已完成的下载文件会保留。"
                        task.status == DONE -> "已上传到网盘的文件会保留。"
                        else -> "未完成的传输会停止，并清理临时文件。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        removeId = null
                        model.transferAction(task, "remove")
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = { TextButton(onClick = { removeId = null }) { Text("取消") } },
        )
    }
}

/** Render task state independently of the queue so live progress only updates this card. */
@Composable
private fun TransferCard(
    task: Transfer,
    savedPath: String,
    remove: () -> Unit,
    action: (String) -> Unit,
    export: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = CloudColors
    val active = task.status == RUNNING || task.status == QUEUED
    val progress = if (task.total > 0) (task.done.toFloat() / task.total).coerceIn(0f, 1f) else null
    val (statusColor, statusBg) =
        when (task.status) {
            ERROR -> palette.danger to palette.dangerContainer
            DONE -> palette.success to palette.successContainer
            RUNNING -> scheme.primary to scheme.primaryContainer
            PAUSED -> palette.warning to palette.warningContainer
            else -> scheme.onSurfaceVariant to scheme.surfaceContainerHigh
        }
    CloudCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            Modifier.padding(horizontal = CloudSpacing.md, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CloudIconBadge(
                    icon = if (task.upload) "upload" else "download",
                    tint = if (task.upload) palette.audio else CloudBlue,
                    containerColor = if (task.upload) palette.audioContainer else scheme.primaryContainer,
                    boxSize = 40.dp,
                    iconSize = 19.dp,
                    shape = RoundedCornerShape(12.dp),
                )
                Column(Modifier.weight(1f).padding(horizontal = CloudSpacing.md)) {
                    Text(
                        task.node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (task.upload) "上传"
                        else if (task.status == RUNNING)
                            recentWriteSpeed(task)?.let { "下载 · ${bytes(it)}/s" } ?: "下载"
                        else "下载",
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                    )
                }
                IconButton(
                    onClick = remove,
                    modifier = Modifier.semantics { contentDescription = "移除 ${task.node.name}" },
                ) {
                    CloudIcon("close", CloudMuted, 17.dp)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                CloudPillTag(task.status, statusColor, statusBg)
                Text(
                    if (task.total > 0) "${bytes(task.done)} / ${bytes(task.total)}"
                    else "${bytes(task.done)} · 大小未知",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress != null && task.status != DONE)
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                    )
            }
            if (active || task.status == PAUSED) {
                val track = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = track,
                        color = if (task.status == PAUSED) scheme.outline else scheme.primary,
                        trackColor = scheme.surfaceContainerHigh,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else if (active) {
                    CloudAuroraTrack(
                        modifier = track,
                        trackColor = scheme.surfaceContainerHigh,
                    )
                }
            }
            if (task.status == ERROR && task.error.isNotBlank())
                Surface(
                    color = palette.dangerContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        task.error,
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            if (task.status == DONE && task.upload) {
                Text(
                    "已保存到 $savedPath",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs, Alignment.End),
                ) {
                    if (active) TextButton(onClick = { action("pause") }) { Text("暂停") }
                    if (task.status == PAUSED || task.status == ERROR)
                        FilledTonalButton(onClick = { action("resume") }) {
                            Text(if (task.status == ERROR) "重试" else "继续")
                        }
                    if (task.status == DONE && !task.upload) {
                        if (task.treeUri.isBlank()) TextButton(onClick = export) { Text("导出到设备") }
                        FilledTonalButton(onClick = { action("open") }) { Text("打开") }
                    }
                }
            }
        }
    }
}

/** Display committed bytes; stop the sampler when this row leaves the screen. */
@Composable
private fun recentWriteSpeed(task: Transfer): Long? {
    val done by rememberUpdatedState(task.done)
    val speed by
        produceState<Long?>(null, task.worker) {
            value = null
            val samples = ArrayDeque<Pair<Long, Long>>()
            while (true) {
                val now = android.os.SystemClock.elapsedRealtime()
                val count = done
                if (samples.lastOrNull()?.let { it.second > count } == true) samples.clear()
                while (samples.size >= 6) samples.removeFirst()
                samples.addLast(now to count)
                val (time, bytes) = samples.first()
                value = if (now > time) ((count - bytes) * 1000.0 / (now - time)).toLong() else null
                kotlinx.coroutines.delay(1000)
            }
        }
    return speed
}
