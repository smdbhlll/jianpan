package dev.jianpan.ui

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth

import dev.jianpan.*

import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import dev.jianpan.CloudDialog
import dev.jianpan.CloudFolderField
import dev.jianpan.DestinationDialog
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import kotlinx.coroutines.*

/** Search already owns the link; this dialog only chooses the destination and confirms. */
@Composable
fun MagnetSaveDialog(model: CloudModel, magnet: String, close: () -> Unit) {
    val api = model.api as? Pan115Api ?: return
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    val filter = model.app.cloudDownloadDefaults.filter(owner)
    val default = model.app.cloudDownloadDefaults.get(owner)
    val destination = default?.path ?: "/"
    val label = default?.label ?: api.displayPath("/")
    var choose by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var enqueuing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    CloudDialog(
        sheet = true,
        onDismissRequest = { if (!enqueuing) close() },
        title = { Text("保存到 115") },
        text = {
            androidx.compose.foundation.layout.Column {
                CloudFolderField("保存目录", label, !submitting) { choose = true }
                if (filter.enabled)
                    Text(if (filter.beforeDownload) "下载前精确过滤，需要读取文件清单" else "离线完成后自动整理，多余文件移入回收站")
            }
        },
        confirmButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), busy = submitting,
                enabled = !submitting,
                onClick = {
                    submitting = true
                    scope.launch {
                        try {
                            check(model.hasSession && owner.isNotBlank()) { "请先登录 115" }
                            val value = MagnetLink.parse(magnet)
                            if (filter.enabled) filter.validate()
                            val manifest =
                                if (filter.enabled && filter.beforeDownload) {
                                    cloudIo { model.app.magnetMetadata.resolve(value) }
                                } else null
                            val indices = manifest?.let { info ->
                                filter
                                    .select(info.files)
                                    .map { it.index }
                                    .also {
                                        check(it.isNotEmpty()) { "没有匹配文件，请到设置 → 云下载调整过滤规则" }
                                    }
                            }
                            check(
                                owner == model.app.session.accountId() &&
                                    profile == model.app.profile.id
                            ) {
                                "账号已变化，请重新保存"
                            }
                            enqueuing = true
                            val task = CloudSubmissionWorker.enqueue(
                                model.app,
                                CloudSubmission(
                                    profile = profile,
                                    owner = owner,
                                    magnet = value,
                                    destination = destination,
                                    label =
                                        manifest?.name ?: "磁力任务 ${magnetInfoHash(value).take(10)}",
                                    indices = indices,
                                    filterSnapshot = filter.takeIf { it.enabled },
                                ),
                            )
                            model.showMessage(task.enqueueConfirmation)
                            close()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            Toast.makeText(
                                    model.app,
                                    requestError(e, "保存失败，请重试"),
                                    Toast.LENGTH_LONG,
                                )
                                .show()
                        } finally {
                            submitting = false
                            enqueuing = false
                        }
                    }
                },
            ) {
                Text("确认")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close, enabled = !enqueuing) { Text("取消") }
        },
    )
    if (choose)
        DestinationDialog(model, "选择云下载目录", { choose = false }, initialPath = destination) {
            model.app.cloudDownloadDefaults.set(owner, it, api.displayPath(it))
            choose = false
        }
}
