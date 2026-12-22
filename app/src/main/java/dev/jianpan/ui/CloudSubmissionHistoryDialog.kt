package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import dev.jianpan.ActionButton
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted
import dev.jianpan.CloudPillTag
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import dev.jianpan.core.requestError
import dev.jianpan.transfer.CLOUD_ACCEPTED
import dev.jianpan.transfer.CLOUD_BLOCKED
import dev.jianpan.transfer.CLOUD_REVIEW
import dev.jianpan.transfer.CloudSubmissionWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun CloudSubmissionHistoryDialog(model: CloudModel, close: () -> Unit) {
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    val loggedIn = model.hasSession && owner.isNotBlank() && model.account != null
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    val submissions by model.app.cloudSubmissions.state.collectAsState()
    val ownSubmissions = submissions.filter { it.owner == owner && it.profile == profile }.takeLast(20).reversed()
    CloudDialog(
        sheet = true,
        onDismissRequest = close,
        title = { Text("提交记录", style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                if (ownSubmissions.isEmpty()) Text("暂无提交记录", color = CloudMuted, style = CloudType.bodyMedium)
                if (error.isNotBlank()) Text(error, color = CloudRed, style = CloudType.bodySmall)
                if (ownSubmissions.isNotEmpty()) {
                    LazyColumn(
                        Modifier.heightIn(max = CloudSpacing.previewMax),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        items(ownSubmissions, key = { it.id }, contentType = { "entry" }) { task ->
                            var reviewed by remember(task.id, task.status) { mutableStateOf(false) }
                            CloudCard(
                                cornerRadius = CloudRadius.md,
                                containerColor = CloudColors.cardSurfaceMuted,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(CloudSpacing.md),
                                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                                ) {
                                    Text(
                                        task.label,
                                        maxLines = 2,
                                        style = CloudType.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = CloudColors.primary,
                                    )
                                    CloudPillTag(
                                        task.status,
                                        if (task.status == CLOUD_ACCEPTED) CloudColors.success else CloudMuted,
                                        if (task.status == CLOUD_ACCEPTED) CloudColors.successContainer else MiuixTheme.colorScheme.surfaceContainerHigh,
                                    )
                                    if (task.message.isNotBlank()) {
                                        Text(task.message, style = CloudType.bodySmall, color = CloudMuted)
                                    }
                                    CleanupStatus(model, task)
                                    if (task.status == CLOUD_REVIEW) {
                                        CloudToggleRow("已核对 115 任务，确认需要重试", reviewed) { reviewed = it }
                                    }
                                    if (task.status in setOf(CLOUD_REVIEW, CLOUD_BLOCKED)) {
                                        CloudTextButton(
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
                                            enabled = loggedIn && (task.status == CLOUD_BLOCKED || reviewed),
                                        ) {
                                            Text("重试提交", style = CloudType.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("关闭") } },
    )
}
