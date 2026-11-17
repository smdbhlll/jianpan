package dev.jianpan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
internal fun TransfersScreen(model: CloudModel, export: (Transfer) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var remove by remember { mutableStateOf<Transfer?>(null) }
    val all by model.transfers.collectAsState()
    val shown = all.filter { transferCategory(it) == tab }.asReversed()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab, containerColor = CloudBg) {
            listOf("进行中", "已完成", "错误").forEachIndexed { i, label ->
                Tab(
                    selected = tab == i,
                    onClick = { tab = i },
                    text = { Text("$label (${all.count { transferCategory(it) == i }})") },
                )
            }
        }
        Text(
            "上传与下载共用队列 · 支持暂停和继续",
            style = MaterialTheme.typography.bodySmall,
            color = CloudMuted,
            modifier = Modifier.padding(CloudSpacing.lg),
        )
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EmptyContent(
                    listOf("暂无传输任务", "暂无已完成任务", "暂无失败任务")[tab],
                    if (tab == 0) "可在文件菜单添加上传或下载任务" else "任务将显示在这里",
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding =
                    PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            ) {
                items(shown, key = { it.id }) { task ->
                    TransferCard(
                        task,
                        savedPath =
                            if (task.upload && task.status == DONE)
                                model.api.displayPath(parentPath(task.node.path))
                            else "",
                        remove = { remove = task },
                        action = { model.transferAction(task, it) },
                        export = { export(task) },
                    )
                }
            }
        }
    }
    remove?.let { task ->
        CloudDialog(
            onDismissRequest = { remove = null },
            title = { Text("移除传输记录？") },
            text = {
                Text(
                    if (task.status == DONE && !task.upload) "已完成的下载文件会保留。"
                    else "未完成的传输会停止，并清理临时文件。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        remove = null
                        model.transferAction(task, "remove")
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } },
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
    val active = task.status == RUNNING || task.status == QUEUED
    val progress = if (task.total > 0) (task.done.toFloat() / task.total).coerceIn(0f, 1f) else null
    val statusColor =
        when (task.status) {
            ERROR -> scheme.error
            DONE -> scheme.secondary
            RUNNING -> scheme.primary
            else -> scheme.onSurfaceVariant
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.surface,
    ) {
        Column(
            Modifier.padding(CloudSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = scheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CloudIcon(if (task.upload) "upload" else "download", CloudBlue, 20.dp)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = CloudSpacing.md)) {
                    Text(
                        task.node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (task.upload) "上传" else "下载",
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                    )
                }
                IconButton(
                    onClick = remove,
                    modifier = Modifier.semantics { contentDescription = "移除 ${task.node.name}" },
                ) {
                    CloudIcon("close", CloudMuted, 18.dp)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                Surface(
                    color = statusColor.copy(alpha = .1f),
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        task.status,
                        color = statusColor,
                        style = MaterialTheme.typography.labelMedium,
                        modifier =
                            Modifier.padding(
                                horizontal = CloudSpacing.sm,
                                vertical = CloudSpacing.xs,
                            ),
                    )
                }
                Text(
                    if (task.total > 0) "${bytes(task.done)} / ${bytes(task.total)}"
                    else "${bytes(task.done)} · 大小未知",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                if (progress != null && task.status != DONE)
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = CloudMuted,
                    )
            }
            if (active || task.status == PAUSED) {
                val track = Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.small)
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
                    LinearProgressIndicator(
                        modifier = track,
                        trackColor = scheme.surfaceContainerHigh,
                    )
                }
            }
            if (task.status == ERROR && task.error.isNotBlank())
                Text(task.error, color = CloudRed, style = MaterialTheme.typography.bodyMedium)
            if (task.status == DONE && task.upload) {
                Text(
                    "已保存到 $savedPath",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (active) TextButton(onClick = { action("pause") }) { Text("暂停") }
                    if (task.status == PAUSED || task.status == ERROR)
                        TextButton(onClick = { action("resume") }) {
                            Text(if (task.status == ERROR) "重试" else "继续")
                        }
                    if (task.status == DONE && !task.upload) {
                        TextButton(onClick = { action("open") }) { Text("打开") }
                        if (task.treeUri.isBlank()) TextButton(onClick = export) { Text("导出到设备") }
                    }
                }
            }
        }
    }
}
