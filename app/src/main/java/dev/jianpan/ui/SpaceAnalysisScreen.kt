package dev.jianpan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text

private enum class SpaceTab(val label: String) {
    TYPES("类型"), LARGEST("大文件"), COPIES("重复文件"), EMPTY("空目录"),
}

@Composable
internal fun SpaceAnalysisScreen(model: CloudModel, close: () -> Unit) {
    val profile = model.app.profile
    val owner = model.app.session.accountId()
    var root by rememberSaveable(owner) { mutableStateOf("/") }
    var picking by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember(root) { mutableStateOf<ScanProgress?>(null) }
    var report by remember(root) { mutableStateOf<SpaceReport?>(null) }
    var error by remember(root) { mutableStateOf("") }
    var tab by remember(root) { mutableStateOf(SpaceTab.TYPES) }
    LaunchedEffect(scanning, owner, root) {
        if (!scanning) return@LaunchedEffect
        try {
            val drive = model.app.linkedDrive(profile)
            check(drive != null && drive.owner == owner) { "请先登录网盘" }
            report = withContext(Dispatchers.Default) {
                analyzeSpace(root, { progress = it }) { path ->
                    cloudIo {
                        check(drive.valid() && model.app.profile.id == profile.id) { "账号已变化，请重新选择" }
                        drive.api.list(path)
                    }
                }
            }
            progress = report?.progress
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = requestError(e, "读取网盘失败，请重试")
        }
        scanning = false
    }
    if (picking) DestinationDialog(model, "选择分析范围", { picking = false }, root) {
        root = it
        picking = false
    }
    fun openFolder(path: String) {
        close()
        model.fusion.chooseSource(profile.provider)
        model.openPage(FILES)
        model.browse(path, force = true)
    }
    val result = report
    ManagementScaffold(
        title = "网盘空间分析",
        close = close,
        refreshLabel = when {
            scanning -> "停止"
            result == null -> "开始分析"
            else -> "重新分析"
        },
        refresh = {
            if (scanning) error = "已停止分析"
            else {
                progress = null
                report = null
                error = ""
            }
            scanning = !scanning
        },
        refreshing = false,
    ) {
        LazyColumn(
            Modifier.fillMaxSize().cloudScrollPhysics(LocalPageScrollBehavior.current),
            contentPadding = PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            item("quota") {
                CloudCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                        val account = model.account
                        Text("${profile.provider.label} · ${account?.name ?: profile.name}", style = CloudType.titleSmall,
                            color = CloudColors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (account != null && account.total > 0) {
                            SmoothProgress(account.used.toFloat() / account.total)
                            Text("已用 ${bytes(account.used)} / ${bytes(account.total)} · 剩余 ${bytes((account.total - account.used).coerceAtLeast(0))}",
                                style = CloudType.bodySmall, color = CloudMuted)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (root == "/") "全部文件" else model.api.displayPath(root), Modifier.weight(1f),
                                style = CloudType.bodyMedium, color = CloudColors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            CloudTextButton(onClick = { picking = true }, enabled = !scanning) { Text("选择目录") }
                        }
                    }
                }
            }
            item("status") {
                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    val count = progress
                    val status = when {
                        scanning -> "正在分析…"
                        result != null -> "已统计"
                        else -> ""
                    }
                    if (count != null) {
                        Text("$status ${count.folders} 个目录 · ${count.usage.files} 个文件 · ${bytes(count.usage.size)}",
                            style = CloudType.bodyMedium, color = CloudColors.primary)
                        if (count.skipped > 0) Text("${count.skipped} 个目录及其子项未能读取，结果仅包含已读文件",
                            style = CloudType.bodySmall, color = CloudRed)
                    } else if (scanning) Text(status, color = CloudBlue)
                    if (error.isNotBlank()) Text(error, style = CloudType.bodyMedium, color = CloudMuted)
                    if (result == null && !scanning) Text("逐层读取所选目录的文件列表。文件夹较多时，可选择子目录缩小范围。",
                        style = CloudType.bodySmall, color = CloudMuted)
                    if (scanning) Spacer(Modifier.fillMaxWidth().height(CloudSpacing.xs).loadingPulse(true))
                }
            }
            if (result == null) return@LazyColumn
            item("tabs") { CloudSegmentedControl(SpaceTab.entries, tab, { it.label }) { tab = it } }
            when (tab) {
                SpaceTab.TYPES -> item {
                    CloudCard(Modifier.fillMaxWidth()) {
                        val total = result.progress.usage.size.coerceAtLeast(1)
                        Column(Modifier.padding(CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                            if (result.categories.isEmpty()) Text("所选目录中没有文件", color = CloudMuted)
                            for ((type, usage) in result.categories.entries.sortedByDescending { it.value.size }) {
                                val fraction = usage.size.toFloat() / total
                                val percent = when {
                                    usage.size > 0 && fraction < .001f -> "<0.1%"
                                    usage.size < total && fraction > .999f -> ">99.9%"
                                    else -> "%.1f%%".format(fraction * 100)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                                    Row {
                                        Text("$type · ${usage.files} 项", Modifier.weight(1f), color = CloudColors.primary, style = CloudType.bodyMedium)
                                        Text("${bytes(usage.size)} · $percent", color = CloudMuted, style = CloudType.bodySmall)
                                    }
                                    SmoothProgress(fraction)
                                }
                            }
                        }
                    }
                }
                SpaceTab.LARGEST -> {
                    item { Text("按大小排列，最多显示前 100 项 · 点击打开所在目录", color = CloudMuted, style = CloudType.bodySmall) }
                    if (result.largest.isEmpty()) item { Text("没有非空文件", color = CloudMuted) }
                    items(result.largest) { file -> SpaceItem(model, file, false, ::openFolder) }
                }
                SpaceTab.COPIES -> {
                    item {
                        val reclaimable = result.duplicates.sumOf { it.first().size * (it.size - 1) }
                        Text("${result.duplicates.size} 组大小与校验值相同的文件，每组保留一份可减少 ${bytes(reclaimable)}。" +
                            "按 MD5 或 SHA-1 核对最多 10 万个非空文件，${result.unchecked} 个未参与。",
                            color = CloudMuted, style = CloudType.bodySmall)
                    }
                    result.duplicates.forEachIndexed { index, group ->
                        item { Text("第 ${index + 1} 组 · ${group.size} 份 · 每份 ${bytes(group.first().size)}", color = CloudBlue, style = CloudType.titleSmall) }
                        items(group) { file -> SpaceItem(model, file, false, ::openFolder) }
                    }
                }
                SpaceTab.EMPTY -> {
                    item { Text("找到 ${result.emptyFolders.size} 个空文件夹", color = CloudMuted, style = CloudType.bodySmall) }
                    items(result.emptyFolders) { folder -> SpaceItem(model, folder, true, ::openFolder) }
                }
            }
        }
    }
}

@Composable
private fun SpaceItem(model: CloudModel, entry: SpaceEntry, folder: Boolean, open: (String) -> Unit) {
    val parent = parentPath(entry.path)
    CloudCard(Modifier.fillMaxWidth(), onClick = { open(if (folder) entry.path else parent) }) {
        Column(Modifier.padding(CloudSpacing.md), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                Text(entry.name, Modifier.weight(1f), color = CloudColors.primary, style = CloudType.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!folder) Text(bytes(entry.size), color = CloudBlue, style = CloudType.bodySmall)
            }
            Text(model.api.displayPath(parent), color = CloudMuted, style = CloudType.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
