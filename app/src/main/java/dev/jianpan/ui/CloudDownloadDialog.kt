package dev.jianpan.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.jianpan.ActionButton
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudFolderField
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTextField
import dev.jianpan.CloudType
import dev.jianpan.DestinationDialog
import dev.jianpan.core.CloudDownloadLink
import dev.jianpan.core.CloudTask115
import dev.jianpan.core.MagnetFileFilter
import dev.jianpan.core.Pan115Api
import dev.jianpan.core.TorrentManifest
import dev.jianpan.core.bytes
import dev.jianpan.core.cloudIo
import dev.jianpan.core.requestError
import dev.jianpan.loadingPulse
import dev.jianpan.transfer.CLOUD_ACCEPTED
import dev.jianpan.transfer.CloudSubmission
import dev.jianpan.transfer.CloudSubmissionWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

internal val CloudSubmission.enqueueConfirmation: String
    get() = if (status == CLOUD_ACCEPTED) "115 已接收此任务" else "已加入提交队列"

@Composable
fun CloudDownloadDialog(
    model: CloudModel,
    initial: String = "",
    login: () -> Unit,
    external: Boolean = false,
    close: () -> Unit,
) {
    val api = model.api as? Pan115Api ?: return
    val scope = rememberCoroutineScope()
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    val loggedIn = model.hasSession && owner.isNotBlank() && model.account != null
    var link by rememberSaveable { mutableStateOf(initial) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (initial.isBlank() && link.isBlank()) {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
            runCatching { CloudDownloadLink.fromText(text) }.getOrNull()?.let { link = it.url }
        }
    }
    val default = model.app.cloudDownloadDefaults.get(owner)
    val destination = default?.path ?: "/"
    val destinationLabel = default?.label ?: api.displayPath("/")
    val validLink = remember(link) { runCatching { CloudDownloadLink.parse(link) }.getOrNull() }
    val isEd2k = validLink?.isEd2k == true
    val filter = model.app.cloudDownloadDefaults.filter(owner).takeUnless { isEd2k }
        ?: MagnetFileFilter(enabled = false)
    var choose by remember(owner) { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var loadingTasks by remember { mutableStateOf(false) }
    var tasks by remember(owner) { mutableStateOf<List<CloudTask115>>(emptyList()) }
    var error by remember(owner) { mutableStateOf("") }
    var manifest by remember(owner, link) { mutableStateOf<TorrentManifest?>(null) }
    var metadataLoading by remember { mutableStateOf(false) }
    var metadataError by remember(owner, link) { mutableStateOf("") }
    var metadataAttempt by remember { mutableIntStateOf(0) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    val filterErrors = remember(filter) { filter.errors() }
    val beforeFilter = filter.enabled && filter.beforeDownload
    val selected = remember(manifest, filter) {
        if (manifest == null || filterErrors.isNotEmpty()) emptyList()
        else filter.select(manifest!!.files)
    }
    LaunchedEffect(owner, profile, validLink, beforeFilter, loggedIn, metadataAttempt) {
        metadataLoading = false
        if (!beforeFilter || !loggedIn || validLink == null || manifest != null) return@LaunchedEffect
        delay(350)
        metadataLoading = true
        metadataError = ""
        try {
            val result = cloudIo { model.app.magnetMetadata.resolve(validLink.url) }
            check(owner == model.app.session.accountId() && profile == model.app.profile.id) { "账号已变化" }
            manifest = result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            metadataError = requestError(e, "无法读取文件清单")
        } finally {
            metadataLoading = false
        }
    }
    fun load() {
        if (loadingTasks) return
        scope.launch {
            loadingTasks = true
            error = ""
            try {
                val result = cloudIo { api.cloudTasks() }
                check(owner == model.app.session.accountId()) { "账号已变化，请重新打开云下载" }
                tasks = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = requestError(e, "无法读取任务")
            } finally {
                loadingTasks = false
            }
        }
    }
    CloudDialog(
        sheet = true,
        onDismissRequest = { if (!submitting) close() },
        title = { Text("115 云下载", style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            Column(
                Modifier.fillMaxWidth()
                    .loadingPulse(metadataLoading || loadingTasks)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("任务由 115 服务器执行。", style = CloudType.bodyMedium, color = CloudMuted)
                if (loggedIn) Text("账号：${model.account?.name.orEmpty()}", style = CloudType.bodyMedium, color = CloudColors.primary)
                else {
                    Text("登录后可将此链接保存到 115，链接会保留。", style = CloudType.bodyMedium, color = CloudMuted)
                    CloudTextButton(onClick = login) { Text("登录 115", style = CloudType.labelMedium) }
                }
                CloudTextField(
                    link,
                    { link = it },
                    enabled = !submitting,
                    label = { Text("magnet / ed2k 下载链接", style = CloudType.bodySmall) },
                    modifier = Modifier.fillMaxWidth().padding(top = CloudSpacing.md),
                    minLines = 3,
                    maxLines = 4,
                )
                if (link.isNotBlank() && validLink == null) {
                    Text("请输入有效的单条 magnet 或 ed2k 文件链接", color = CloudRed, style = CloudType.bodySmall)
                }
                if (isEd2k) {
                    Text("${validLink.name} · ${bytes(validLink.size ?: 0)}", style = CloudType.bodySmall, color = CloudMuted)
                }
                CloudFolderField("保存目录", destinationLabel, !submitting && loggedIn) {
                    choose = true
                }
                Text(
                    if (isEd2k) "ed2k 为单文件任务，按完整文件下载，不应用磁力文件过滤。"
                    else if (!filter.enabled) "文件过滤：未启用"
                    else if (beforeFilter) "文件过滤：下载前精确过滤" else "文件过滤：离线完成后整理",
                    modifier = Modifier.padding(vertical = CloudSpacing.sm),
                    style = CloudType.bodySmall,
                    color = CloudColors.primary,
                )
                if (filter.enabled && !beforeFilter) {
                    Text(
                        "确认后立即提交；每个任务单独建目录，离线完成后将不匹配文件移入回收站。",
                        style = CloudType.bodySmall,
                        color = CloudMuted,
                    )
                }
                if (filter.enabled && filterErrors.isNotEmpty()) {
                    Text(filterErrors.values.joinToString("；"), color = CloudRed, style = CloudType.bodySmall)
                }
                if (beforeFilter) {
                    if (metadataLoading) {
                        Text("正在解析文件清单…", style = CloudType.bodySmall, color = CloudColors.primary)
                        Text("通过 BT 网络读取清单，不下载文件内容；最长等待约 45 秒。", style = CloudType.bodySmall, color = CloudMuted)
                    }
                    if (metadataError.isNotBlank()) {
                        Text(metadataError, color = CloudRed, style = CloudType.bodySmall)
                        CloudTextButton(onClick = { metadataAttempt++ }, enabled = !metadataLoading) {
                            Text("重新解析文件清单", style = CloudType.labelMedium)
                        }
                    }
                    manifest?.let { info ->
                        if (filterErrors.isEmpty()) {
                            Text(
                                "保留 ${selected.size} / ${info.files.count { !it.padding }} 个文件 · ${bytes(selected.sumOf { it.size })}",
                                color = CloudBlue,
                                style = CloudType.bodyMedium,
                            )
                            if (selected.isEmpty()) {
                                Text(
                                    "没有匹配文件，请到设置 → 云下载调整过滤规则",
                                    color = CloudRed,
                                    style = CloudType.bodySmall,
                                )
                            }
                            CloudTextButton(onClick = { showFiles = !showFiles }) {
                                Text(if (showFiles) "收起文件列表" else "查看保留文件", style = CloudType.labelMedium)
                            }
                            if (showFiles) {
                                LazyColumn(Modifier.heightIn(max = CloudSpacing.smallPanel)) {
                                    items(selected, key = { it.index }, contentType = { "entry" }) { file ->
                                        Column(Modifier.padding(vertical = CloudSpacing.xs)) {
                                            Text(file.path, maxLines = 2, style = CloudType.bodyMedium, color = CloudColors.primary)
                                            Text(bytes(file.size), style = CloudType.bodySmall, color = CloudMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = CloudRed, style = CloudType.bodyMedium)
                CloudTextButton(onClick = ::load, enabled = !loadingTasks && loggedIn) {
                    Text("刷新离线任务", style = CloudType.labelMedium)
                }
                LazyColumn(
                    Modifier.heightIn(max = CloudSpacing.mediumPanel),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                ) {
                    items(tasks, key = { it.hash }, contentType = { "entry" }) { t ->
                        CloudCard(
                            cornerRadius = CloudRadius.md,
                            containerColor = CloudColors.cardSurfaceMuted,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.insetSmall, vertical = CloudSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(CloudSpacing.stroke),
                            ) {
                                Text(t.name.ifBlank { t.hash }, style = CloudType.bodySmall, color = CloudColors.primary, maxLines = 2)
                                Text(
                                    "${when (t.status) {
                                        -1 -> "失败"
                                        0 -> "分配中"
                                        1 -> "下载中"
                                        2 -> "已完成"
                                        else -> "状态 ${t.status}"
                                    }} · ${t.percent.coerceIn(0.0, 100.0).toInt()}% · ${bytes(t.size)}",
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            ActionButton(
                modifier = Modifier.fillMaxWidth(),
                busy = submitting,
                enabled =
                    !submitting &&
                        loggedIn &&
                        validLink != null &&
                        (!filter.enabled ||
                            filterErrors.isEmpty() &&
                                (!beforeFilter || manifest != null && selected.isNotEmpty())),
                onClick = {
                    if (submitting) return@ActionButton
                    val value = validLink ?: return@ActionButton
                    val target = destination
                    val indices = if (beforeFilter) selected.map { it.index } else null
                    val title = manifest?.name ?: value.label
                    submitting = true
                    error = ""
                    scope.launch {
                        try {
                            val task = CloudSubmissionWorker.enqueue(
                                model.app,
                                CloudSubmission(
                                    profile = profile,
                                    owner = owner,
                                    magnet = value.url,
                                    destination = target,
                                    label = title,
                                    indices = indices,
                                    filterSnapshot = filter.takeIf { it.enabled },
                                ),
                            )
                            Toast.makeText(model.app, task.enqueueConfirmation, Toast.LENGTH_SHORT).show()
                            close()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            error = requestError(e, "任务保存失败")
                        } finally {
                            submitting = false
                        }
                    }
                },
            ) {
                Text("确认下载")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close, enabled = !submitting) {
                Text(if (external) "取消" else "关闭")
            }
        },
    )
    if (choose) {
        DestinationDialog(model, "选择云下载目录", { choose = false }, initialPath = destination) {
            model.app.cloudDownloadDefaults.set(owner, it, api.displayPath(it))
            choose = false
        }
    }
}
