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
import dev.jianpan.*
import dev.jianpan.core.CloudProvider
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import dev.jianpan.core.bytes
import dev.jianpan.core.parentPath
import dev.jianpan.transfer.*

@Composable
internal fun TransfersScreen(model: CloudModel, offline: () -> Unit, export: (Transfer) -> Unit) {
    val tab = model.transferTab
    var failures by rememberSaveable { mutableStateOf(false) }
    val all by produceState(model.transfers.value, model.transfers) {
        model.transfers.collect { latest ->
            value = latest
            kotlinx.coroutines.delay(500)
        }
    }
    val shown = all.filter {
        if (tab == 3) it.status == DONE else it.status != DONE && it.upload == (tab == 1)
    }.asReversed()
    val active = shown.filter { it.status == RUNNING || it.status == QUEUED }
    val stopped = shown.filter { it.status == PAUSED || it.status == ERROR }
    val visible = if (failures) shown.filter { it.status == ERROR } else shown
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val removeTask = all.find { it.id == removeId }
    LaunchedEffect(visible.isEmpty()) { if (visible.isEmpty()) failures = false }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
            listOf("下载中", "上传中", "离线任务", "已完成").forEachIndexed { index, label ->
                CloudChip(label, tab == index) { if (index == 2) offline() else { model.transferTab = index; failures = false } }
            }
        }
        if (tab == 2) {
            Box(Modifier.fillMaxSize().padding(bottom = LocalClearance.current)) {
                if (model.is115 && model.hasSession) OfflineTasksScreen(model, embedded = true) { model.transferTab = 0 }
                else EmptyContent("115 离线任务", "连接 115 网盘后查看任务", "连接 115", offline)
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = CloudSpacing.lg, end = CloudSpacing.lg,
            top = CloudSpacing.sm, bottom = LocalClearance.current), verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            if (tab != 3) item("summary:$tab", "summary") {
                CloudCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(CloudSpacing.lg)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                val speed = active.sumOf { task -> key(task.id) { recentWriteSpeed(task) ?: 0L } }
                                Text(if (tab == 0) "总下载速度" else "总上传速度", style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                                Text("${bytes(speed)}/s", style = MaterialTheme.typography.headlineMedium)
                            }
                            ActionButton(enabled = active.isNotEmpty() || stopped.isNotEmpty(), secondary = true, onClick = {
                                if (active.isNotEmpty()) active.forEach { model.transferAction(it, "pause") }
                                else stopped.forEach { model.transferAction(it, "resume") }
                            }) { Text(if (active.isEmpty()) "全部开始" else "全部暂停") }
                        }
                        val count = shown.count { it.status == ERROR }
                        if (count != 0) TextButton({ failures = !failures }) { Text(if (failures) "查看全部任务" else "错误 ($count)", color = CloudRed) }
                    }
                }
            }
            if (visible.isEmpty()) item("empty", "empty") {
                Box(Modifier.fillParentMaxHeight(.52f).fillMaxWidth()) {
                    EmptyContent(if (tab == 3) "暂无已完成任务" else "暂无传输任务", "可以在文件页添加上传或下载任务", "浏览文件") {
                        model.openPage(FILES)
                    }
                }
            }
            items(visible, key = { it.id }, contentType = { "transfer" }) { task ->
                TransferCard(task, savedPath = if (task.upload && task.status == DONE)
                    model.api.displayPath(parentPath(task.node.path)) else "", remove = { removeId = task.id },
                    action = { model.transferAction(task, it) }, export = { export(task) })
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
                ActionButton(modifier = Modifier.fillMaxWidth(), danger = true,
                    onClick = {
                        removeId = null
                        model.transferAction(task, "remove")
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { removeId = null }) { Text("取消") } },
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
        shape = CloudShape.task,
    ) {
        Column(
            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CloudIconBadge(
                    icon = if (task.upload) "upload" else "download",
                    tint = if (task.upload) palette.audio else CloudBlue,
                    containerColor = if (task.upload) palette.audioContainer else scheme.primaryContainer,
                    boxSize = CloudSpacing.tileIcon,
                    iconSize = CloudSpacing.inset,
                    shape = CloudShape.md,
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    ProviderBadge(CloudProvider.from(task.node.provider))
                    val direction = if (task.upload) "上传" else "下载"
                    Text(
                        if (task.status == RUNNING) recentWriteSpeed(task)?.let { "$direction · ${bytes(it)}/s" } ?: direction else direction,
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                    )
                    }
                }
                IconButton(
                    onClick = remove,
                    modifier = Modifier.semantics { contentDescription = "移除 ${task.node.name}" },
                ) {
                    CloudIcon("close", CloudMuted, CloudSpacing.smallIcon)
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
                val track = Modifier.fillMaxWidth().height(CloudSpacing.track).clip(CircleShape)
                if (progress != null) {
                    SmoothProgress(progress, track, if (task.status == PAUSED) scheme.outline else scheme.primary)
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
                    shape = CloudShape.sm,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        task.error,
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = CloudSpacing.insetSmall, vertical = CloudSpacing.sm),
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
                while (samples.size >= 11) samples.removeFirst()
                samples.addLast(now to count)
                val (time, bytes) = samples.first()
                value = if (now > time) ((count - bytes) * 1000.0 / (now - time)).toLong() else null
                kotlinx.coroutines.delay(500)
            }
        }
    return speed
}
