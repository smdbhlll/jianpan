package dev.jianpan.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jianpan.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import kotlinx.coroutines.*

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
    val default = model.app.cloudDownloadDefaults.get(owner)
    var destination by rememberSaveable(owner) { mutableStateOf(default?.path ?: model.path) }
    var destinationLabel by
        rememberSaveable(owner) { mutableStateOf(default?.label ?: api.displayPath(model.path)) }
    val filter = model.app.cloudDownloadDefaults.filter(owner)
    var choose by remember(owner) { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var loadingTasks by remember { mutableStateOf(false) }
    var tasks by remember(owner) { mutableStateOf<List<CloudTask115>>(emptyList()) }
    var status by remember(owner) { mutableStateOf("") }
    var error by remember(owner) { mutableStateOf("") }
    var manifest by remember(owner, link) { mutableStateOf<TorrentManifest?>(null) }
    var metadataLoading by remember { mutableStateOf(false) }
    var metadataError by remember(owner, link) { mutableStateOf("") }
    var metadataAttempt by remember { mutableIntStateOf(0) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    val submissions by model.app.cloudSubmissions.state.collectAsState()
    val ownSubmissions =
        submissions.filter { it.owner == owner && it.profile == profile }.takeLast(20).reversed()
    val validMagnet = remember(link) { runCatching { MagnetLink.parse(link) }.getOrNull() }
    val filterErrors = remember(filter) { filter.errors() }
    val selected =
        remember(manifest, filter) {
            if (manifest == null || filterErrors.isNotEmpty()) emptyList()
            else filter.select(manifest!!.files)
        }
    LaunchedEffect(owner, profile, validMagnet, filter.enabled, loggedIn, metadataAttempt) {
        metadataLoading = false
        if (!filter.enabled || !loggedIn || validMagnet == null || manifest != null)
            return@LaunchedEffect
        delay(350)
        metadataLoading = true
        metadataError = ""
        try {
            val result = cloudIo { model.app.magnetMetadata.resolve(validMagnet) }
            check(owner == model.app.session.accountId() && profile == model.app.profile.id) {
                "账号已变化"
            }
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
        onDismissRequest = { if (!submitting) close() },
        title = { Text("115 云下载") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("任务由 115 服务器执行。", fontSize = 13.sp)
                if (loggedIn) Text("账号：${model.account?.name.orEmpty()}", fontSize = 13.sp)
                else {
                    Text("登录后可将此链接保存到 115，链接会保留。", fontSize = 13.sp)
                    TextButton(onClick = login) { Text("登录 115") }
                }
                CloudTextField(
                    link,
                    { link = it },
                    enabled = !submitting,
                    label = { Text("magnet 磁力链接") },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    maxLines = 4,
                )
                if (link.isNotBlank() && validMagnet == null)
                    Text("请输入有效的单条磁力链接", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                CloudFolderField("保存目录", destinationLabel, !submitting && loggedIn) {
                    choose = true
                }
                Text(
                    if (filter.enabled) "文件过滤：已应用设置中的规则" else "文件过滤：未启用",
                    modifier = Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (filter.enabled) {
                    if (metadataLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在解析文件清单…", fontSize = 12.sp)
                        Text("通过 BT 网络读取清单，不下载文件内容；最长等待约 45 秒。", fontSize = 12.sp)
                    }
                    if (metadataError.isNotBlank()) {
                        Text(
                            metadataError,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                        )
                        TextButton(onClick = { metadataAttempt++ }, enabled = !metadataLoading) {
                            Text("重新解析文件清单")
                        }
                    }
                    manifest?.let { info ->
                        if (filterErrors.isEmpty()) {
                            Text(
                                "保留 ${selected.size} / ${info.files.count { !it.padding }} 个文件 · ${bytes(selected.sumOf { it.size })}",
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (selected.isEmpty())
                                Text(
                                    "没有匹配文件，请到设置 → 云下载调整过滤规则",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                )
                            TextButton(onClick = { showFiles = !showFiles }) {
                                Text(if (showFiles) "收起文件列表" else "查看保留文件")
                            }
                            if (showFiles)
                                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                                    items(selected, key = { it.index }) { file ->
                                        Column(Modifier.padding(vertical = 4.dp)) {
                                            Text(file.path, maxLines = 2, fontSize = 13.sp)
                                            Text(bytes(file.size), fontSize = 12.sp)
                                        }
                                    }
                                }
                        }
                    }
                }
                if (submitting || loadingTasks) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank())
                    Text(status, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                if (error.isNotBlank())
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                if (ownSubmissions.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("本机提交记录", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.heightIn(max = 210.dp)) {
                        items(ownSubmissions, key = { it.id }) { task ->
                            var reviewed by remember(task.id, task.status) { mutableStateOf(false) }
                            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(task.label, maxLines = 2, fontSize = 13.sp)
                                Text(
                                    task.status,
                                    color =
                                        if (task.status == CLOUD_ACCEPTED)
                                            MaterialTheme.colorScheme.primary
                                        else LocalContentColor.current,
                                    fontSize = 12.sp,
                                )
                                if (task.message.isNotBlank()) Text(task.message, fontSize = 12.sp)
                                if (task.status == CLOUD_REVIEW)
                                    CloudToggleRow("已核对 115 任务，确认需要重试", reviewed) { reviewed = it }
                                if (task.status in setOf(CLOUD_REVIEW, CLOUD_BLOCKED))
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                try {
                                                    CloudSubmissionWorker.retry(model.app, task)
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    currentCoroutineContext().ensureActive()
                                                    error = requestError(e, "重试提交失败")
                                                }
                                            }
                                        },
                                        enabled =
                                            loggedIn && (task.status == CLOUD_BLOCKED || reviewed),
                                    ) {
                                        Text("重试提交")
                                    }
                            }
                        }
                    }
                }
                TextButton(onClick = ::load, enabled = !loadingTasks && loggedIn) {
                    Text("刷新云下载任务")
                }
                LazyColumn(Modifier.heightIn(max = 200.dp)) {
                    items(tasks, key = { it.hash }) { t ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text(t.name.ifBlank { t.hash }, maxLines = 2)
                            Text(
                                "${when(t.status) { -1 -> "失败"
 0 -> "分配中"
 1 -> "下载中"
 2 -> "已完成"
 else -> "状态 ${t.status}" }} · ${t.percent.coerceIn(0.0, 100.0).toInt()}% · ${bytes(t.size)}",
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled =
                    !submitting &&
                        loggedIn &&
                        validMagnet != null &&
                        (!filter.enabled ||
                            manifest != null && filterErrors.isEmpty() && selected.isNotEmpty()),
                onClick = {
                    val value = validMagnet ?: return@TextButton
                    val target = destination
                    val indices = if (filter.enabled) selected.map { it.index } else null
                    val title = manifest?.name ?: "磁力任务 ${magnetInfoHash(value).take(10)}"
                    submitting = true
                    error = ""
                    scope.launch {
                        try {
                            val task =
                                CloudSubmissionWorker.enqueue(
                                    model.app,
                                    CloudSubmission(
                                        profile = profile,
                                        owner = owner,
                                        magnet = value,
                                        destination = target,
                                        label = title,
                                        indices = indices,
                                    ),
                                )
                            if (external) {
                                Toast.makeText(
                                        model.app,
                                        if (task.status == CLOUD_ACCEPTED) "115 已接收此任务"
                                        else "已加入后台提交队列",
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                                close()
                            } else {
                                link = ""
                                status = "已加入后台提交队列，可在下方查看结果"
                            }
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
            TextButton(onClick = close, enabled = !submitting) {
                Text(if (external) "取消" else "关闭")
            }
        },
    )
    if (choose)
        DestinationDialog(model, "选择云下载目录", { choose = false }, initialPath = destination) {
            destination = it
            destinationLabel = api.displayPath(it)
            choose = false
        }
}
