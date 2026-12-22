package dev.jianpan.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.ActionButton
import dev.jianpan.CloudAuroraTrack
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudChip
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudIcon
import dev.jianpan.CloudIconBadge
import dev.jianpan.CloudMuted
import dev.jianpan.CloudPillTag
import dev.jianpan.CloudRadius
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudType
import dev.jianpan.EmptyContent
import dev.jianpan.FILES
import dev.jianpan.LocalClearance
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.ProviderBadge
import dev.jianpan.SmoothProgress
import dev.jianpan.cloudHorizontalPhysics
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.cloudSquircle
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.bytes
import dev.jianpan.core.parentPath
import dev.jianpan.transfer.DONE
import dev.jianpan.transfer.ERROR
import dev.jianpan.transfer.PAUSED
import dev.jianpan.transfer.QUEUED
import dev.jianpan.transfer.RUNNING
import dev.jianpan.transfer.Transfer
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TransferTabs(model: CloudModel, offline: () -> Unit) {
    val tab = model.transferTab
    val all by produceState(model.transfers.value, model.transfers) {
        model.transfers.collect { latest ->
            value = latest
            kotlinx.coroutines.delay(500)
        }
    }
    val downloadCount = remember(all) { all.count { it.status != DONE && !it.upload } }
    val uploadCount = remember(all) { all.count { it.status != DONE && it.upload } }
    val doneCount = remember(all) { all.count { it.status == DONE } }
    Row(
        Modifier.fillMaxWidth()
            .cloudHorizontalPhysics()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        listOf(
            "下载中" to downloadCount,
            "上传中" to uploadCount,
            "离线任务" to null,
            "已完成" to doneCount,
        ).forEachIndexed { index, (label, count) ->
            CloudChip(label, tab == index, count = count) {
                if (index == 2) offline() else model.transferTab = index
            }
        }
    }
}

@Composable
internal fun TransfersScreen(model: CloudModel, offline: () -> Unit, export: (Transfer) -> Unit) {
    val tab = model.transferTab
    var failures by rememberSaveable(tab) { mutableStateOf(false) }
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
    val topPadding = LocalTopBarPadding.current
    val listStates = remember { List(4) { LazyListState() } }
    LaunchedEffect(visible.isEmpty()) { if (visible.isEmpty()) failures = false }
    if (tab == 2) {
        if (model.is115 && model.hasSession) {
            OfflineTasksScreen(model, embedded = true) { model.transferTab = 0 }
        } else {
            Box(Modifier.fillMaxSize().padding(top = topPadding, bottom = LocalClearance.current)) {
                EmptyContent("115 离线任务", "连接 115 网盘后查看任务", "连接 115", offline)
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize().cloudScrollPhysics(LocalPageScrollBehavior.current),
            state = listStates[tab.coerceIn(0, listStates.lastIndex)],
            overscrollEffect = null,
            contentPadding = PaddingValues(
                start = CloudSpacing.lg,
                end = CloudSpacing.lg,
                top = topPadding + CloudSpacing.sm,
                bottom = LocalClearance.current,
            ),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            if (tab != 3 && shown.isNotEmpty()) {
                item("summary:$tab", "summary") {
                    CloudCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                                    val speed = active.sumOf { task -> key(task.id) { recentWriteSpeed(task) ?: 0L } }
                                    Text(
                                        if (tab == 0) "总下载速度" else "总上传速度",
                                        style = CloudType.bodySmall,
                                        color = CloudMuted,
                                    )
                                    Text("${bytes(speed)}/s", style = CloudType.headlineMedium, color = CloudColors.primary)
                                }
                                ActionButton(
                                    enabled = active.isNotEmpty() || stopped.isNotEmpty(),
                                    secondary = true,
                                    compact = true,
                                    onClick = {
                                        if (active.isNotEmpty()) active.forEach { model.transferAction(it, "pause") }
                                        else stopped.forEach { model.transferAction(it, "resume") }
                                    },
                                ) { Text(if (active.isEmpty()) "全部开始" else "全部暂停") }
                            }
                            val count = shown.count { it.status == ERROR }
                            if (count != 0) Row {
                                CloudChip(if (failures) "查看全部任务" else "错误 ($count)", failures) { failures = !failures }
                            }
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item("empty", "empty") {
                    Box(Modifier.fillParentMaxHeight(.52f).fillMaxWidth()) {
                        EmptyContent(
                            if (tab == 3) "暂无已完成任务" else "暂无传输任务",
                            "可以在文件页添加上传或下载任务",
                            "浏览文件",
                        ) {
                            model.openPage(FILES)
                        }
                    }
                }
            }
            items(visible, key = { it.id }, contentType = { "transfer" }) { task ->
                TransferCard(
                    task = task,
                    savedPath = if (task.upload && task.status == DONE)
                        model.api.displayPath(parentPath(task.node.path)) else "",
                    remove = { removeId = task.id },
                    action = { model.transferAction(task, it) },
                    export = { export(task) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
    removeTask?.let { task ->
        CloudDialog(
            onDismissRequest = { removeId = null },
            title = { Text("移除传输记录？", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Text(
                    when {
                        task.status == DONE && !task.upload -> "已完成的下载文件会保留。"
                        task.status == DONE -> "已上传到网盘的文件会保留。"
                        else -> "未完成的传输会停止，并清理临时文件。"
                    },
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    danger = true,
                    onClick = {
                        removeId = null
                        model.transferAction(task, "remove")
                    },
                ) {
                    Text("移除")
                }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { removeId = null }) { Text("取消") }
            },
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
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val palette = CloudColors
    val active = task.status == RUNNING || task.status == QUEUED
    val progress = if (task.total > 0) (task.done.toFloat() / task.total).coerceIn(0f, 1f) else null
    val (statusColor, statusBg) = when (task.status) {
        ERROR -> palette.danger to palette.dangerContainer
        DONE -> palette.success to palette.successContainer
        RUNNING -> scheme.primary to scheme.primaryContainer
        PAUSED -> palette.warning to palette.warningContainer
        else -> CloudMuted to scheme.surfaceContainerHigh
    }
    CloudCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = CloudRadius.task,
    ) {
        Column(
            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CloudIconBadge(
                    icon = if (task.upload) "upload" else "download",
                    tint = if (task.upload) palette.audio else CloudBlue,
                    containerColor = if (task.upload) palette.audioContainer else scheme.primaryContainer,
                    boxSize = CloudSpacing.tileIcon,
                    iconSize = CloudSpacing.inset,
                    cornerRadius = CloudRadius.md,
                )
                Column(
                    Modifier.weight(1f).padding(horizontal = CloudSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin),
                ) {
                    Text(
                        task.node.name,
                        style = CloudType.titleSmall,
                        color = palette.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                    ) {
                        ProviderBadge(CloudProvider.from(task.node.provider))
                        val direction = if (task.upload) "上传" else "下载"
                        Text(
                            if (task.status == RUNNING) recentWriteSpeed(task)?.let { "$direction · ${bytes(it)}/s" } ?: direction else direction,
                            style = CloudType.bodySmall,
                            color = CloudMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (active) {
                    IconButton(
                        onClick = { action("pause") },
                        minWidth = CloudSpacing.handle,
                        minHeight = CloudSpacing.handle,
                        backgroundColor = scheme.primaryContainer,
                        modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "暂停 ${task.node.name}" },
                    ) {
                        CloudIcon("pause", CloudBlue, CloudSpacing.inset)
                    }
                } else if (task.status == PAUSED || task.status == ERROR) {
                    val isErr = task.status == ERROR
                    IconButton(
                        onClick = { action("resume") },
                        minWidth = CloudSpacing.handle,
                        minHeight = CloudSpacing.handle,
                        backgroundColor = if (isErr) palette.dangerContainer else scheme.primaryContainer,
                        modifier = Modifier.size(CloudSpacing.handle).semantics {
                            contentDescription = (if (isErr) "重试 " else "继续 ") + task.node.name
                        },
                    ) {
                        CloudIcon(if (isErr) "refresh" else "start", if (isErr) palette.danger else CloudBlue, CloudSpacing.inset, !isErr)
                    }
                }
                Spacer(Modifier.width(CloudSpacing.xs))
                IconButton(
                    onClick = remove,
                    minWidth = CloudSpacing.handle,
                    minHeight = CloudSpacing.handle,
                    modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "移除 ${task.node.name}" },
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
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress != null && task.status != DONE) {
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = CloudType.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                    )
                }
            }
            if (active || task.status == PAUSED) {
                val track = Modifier.fillMaxWidth().clip(CircleShape)
                if (progress != null) {
                    SmoothProgress(progress, track, if (task.status == PAUSED) palette.tertiary else scheme.primary)
                } else if (active) {
                    CloudAuroraTrack(modifier = track, trackColor = scheme.surfaceContainerHigh)
                }
            }
            if (task.status == ERROR && task.error.isNotBlank()) {
                Text(
                    task.error,
                    color = palette.danger,
                    style = CloudType.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                        .cloudSquircle(palette.dangerContainer, CloudRadius.sm)
                        .padding(horizontal = CloudSpacing.insetSmall, vertical = CloudSpacing.sm),
                )
            }
            if (task.status == DONE && task.upload) {
                Text(
                    "已保存到 $savedPath",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (task.status == DONE && !task.upload) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (task.treeUri.isBlank()) {
                        ActionButton(secondary = true, compact = true, onClick = export) {
                            Text("导出到设备", style = CloudType.labelMedium)
                        }
                    }
                    ActionButton(compact = true, onClick = { action("open") }) {
                        Text("打开", style = CloudType.labelMedium)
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
    val speed by produceState<Long?>(null, task.worker) {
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
