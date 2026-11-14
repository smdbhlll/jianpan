package dev.jianpan.ui

import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    val default = model.app.cloudDownloadDefaults.get(owner)
    var destination by rememberSaveable(owner, magnet) { mutableStateOf(default?.path ?: "/") }
    var label by
        rememberSaveable(owner, magnet) {
            mutableStateOf(default?.label ?: api.displayPath("/"))
        }
    var choose by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var enqueuing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    CloudDialog(
        onDismissRequest = { if (!enqueuing) close() },
        title = { Text("保存到 115") },
        text = {
            CloudFolderField("保存目录", label, !submitting) { choose = true }
        },
        confirmButton = {
            TextButton(
                enabled = !submitting,
                onClick = {
                    submitting = true
                    scope.launch {
                        try {
                            check(model.hasSession && owner.isNotBlank()) { "请先登录 115" }
                            val value = MagnetLink.parse(magnet)
                            val filter = model.app.cloudDownloadDefaults.filter(owner)
                            val manifest =
                                if (filter.enabled) {
                                    filter.validate()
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
                            CloudSubmissionWorker.enqueue(
                                model.app,
                                CloudSubmission(
                                    profile = profile,
                                    owner = owner,
                                    magnet = value,
                                    destination = destination,
                                    label =
                                        manifest?.name ?: "磁力任务 ${magnetInfoHash(value).take(10)}",
                                    indices = indices,
                                ),
                            )
                            model.message = "已加入后台提交队列，可在设置 → 云下载 → 提交记录查看结果"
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
                Text(if (submitting) "处理中…" else "确认")
            }
        },
        dismissButton = {
            TextButton(onClick = close, enabled = !enqueuing) { Text("取消") }
        },
    )
    if (choose)
        DestinationDialog(model, "选择云下载目录", { choose = false }, initialPath = destination) {
            destination = it
            label = api.displayPath(it)
            choose = false
        }
}
