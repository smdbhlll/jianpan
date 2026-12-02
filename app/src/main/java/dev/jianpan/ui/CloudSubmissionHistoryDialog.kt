package dev.jianpan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import kotlinx.coroutines.*

@Composable
fun CloudSubmissionHistoryDialog(model: CloudModel, close: () -> Unit) {
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    val loggedIn = model.hasSession && owner.isNotBlank() && model.account != null
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    val submissions by model.app.cloudSubmissions.state.collectAsState()
    val ownSubmissions =
        submissions.filter { it.owner == owner && it.profile == profile }.takeLast(20).reversed()
    CloudDialog(
        onDismissRequest = close,
        title = { Text("提交记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ownSubmissions.isEmpty()) Text("暂无提交记录", color = CloudMuted)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (ownSubmissions.isNotEmpty()) {
                    LazyColumn(
                        Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(ownSubmissions, key = { it.id }) { task ->
                            var reviewed by remember(task.id, task.status) { mutableStateOf(false) }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CloudColors.cardSurfaceMuted,
                                border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        task.label,
                                        maxLines = 2,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    CloudPillTag(
                                        task.status,
                                        if (task.status == CLOUD_ACCEPTED)
                                            CloudColors.success
                                        else CloudMuted,
                                        if (task.status == CLOUD_ACCEPTED)
                                            CloudColors.successContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    )
                                    if (task.message.isNotBlank())
                                        Text(
                                            task.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CloudMuted,
                                        )
                                    CleanupStatus(model, task)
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
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}
