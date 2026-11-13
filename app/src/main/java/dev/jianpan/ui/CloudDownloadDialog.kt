package dev.jianpan.ui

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
import dev.jianpan.DestinationDialog
import dev.jianpan.core.*
import kotlinx.coroutines.*

@Composable
fun CloudDownloadDialog(
    model: CloudModel,
    initial: String = "",
    login: () -> Unit,
    close: () -> Unit,
) {
    val api = model.api as? Pan115Api ?: return
    val scope = rememberCoroutineScope()
    val owner = model.app.session.accountId()
    val loggedIn = model.hasSession && owner.isNotBlank() && model.account != null
    var link by rememberSaveable { mutableStateOf(initial) }
    val default = model.app.cloudDownloadDefaults.get(owner)
    var destination by rememberSaveable(owner) { mutableStateOf(default?.path ?: model.path) }
    var destinationLabel by
        rememberSaveable(owner) { mutableStateOf(default?.label ?: api.displayPath(model.path)) }
    var choose by remember(owner) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<CloudTask115>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(owner) {
        tasks = emptyList()
        error = ""
        status = ""
    }
    fun load() {
        if (busy) return
        scope.launch {
            busy = true
            error = ""
            try {
                val result = runInterruptible(Dispatchers.IO) { api.cloudTasks() }
                check(owner == model.app.session.accountId()) { "账号已变化，请重新打开云下载" }
                tasks = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "无法读取任务"
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("115 云下载") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("粘贴磁力链接，保存到你的 115 网盘。任务由 115 服务器执行。", fontSize = 13.sp)
                if (loggedIn) Text("账号：${model.account?.name.orEmpty()}", fontSize = 13.sp)
                else {
                    Text("登录后可将此链接保存到 115，链接会保留。", fontSize = 13.sp)
                    TextButton(onClick = login) { Text("登录 115") }
                }
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    enabled = !busy,
                    label = { Text("magnet 磁力链接") },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    maxLines = 4,
                )
                TextButton(onClick = { choose = true }, enabled = !busy && loggedIn) {
                    Text("保存目录：$destinationLabel")
                }
                TextButton(
                    onClick = {
                        model.app.cloudDownloadDefaults.set(owner, destination, destinationLabel)
                        status = "默认云下载目录已保存"
                    },
                    enabled = !busy && loggedIn && default?.path != destination,
                ) {
                    Text(if (default?.path == destination) "已设为默认云下载目录" else "设为默认云下载目录")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank())
                    Text(status, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                if (error.isNotBlank())
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                TextButton(onClick = ::load, enabled = !busy && loggedIn) { Text("刷新云下载任务") }
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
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
                enabled = !busy && loggedIn && link.isNotBlank(),
                onClick = {
                    val value = link
                    val target = destination
                    scope.launch {
                        busy = true
                        error = ""
                        status = ""
                        try {
                            check(owner.isNotBlank() && owner == model.app.session.accountId()) {
                                "请先登录"
                            }
                            runInterruptible(Dispatchers.IO) { api.addMagnet(value, target) }
                            check(owner == model.app.session.accountId()) { "账号已变化" }
                            link = ""
                            status = "115 已接收任务；任务完成后刷新目标目录查看文件"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = (e.message ?: "提交失败") + "；若请求超时，请先刷新任务确认，避免重复提交"
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                Text("提交任务")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("关闭") } },
    )
    if (choose)
        DestinationDialog(model, "选择云下载目录", { choose = false }, initialPath = destination) {
            destination = it
            destinationLabel = api.displayPath(it)
            choose = false
        }
}
