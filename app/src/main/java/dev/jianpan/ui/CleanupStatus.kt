package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.jianpan.CloudBlue
import dev.jianpan.CloudColors
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import dev.jianpan.core.requestError
import dev.jianpan.transfer.CLEANUP_BLOCKED
import dev.jianpan.transfer.CLEANUP_FAILED
import dev.jianpan.transfer.CloudCleanupWorker
import dev.jianpan.transfer.CloudSubmission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun CleanupStatus(model: CloudModel, task: CloudSubmission) {
    if (!task.needsCleanup || task.cleanup.isBlank()) return
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
        Text(
            task.cleanup,
            style = CloudType.bodySmall,
            color = if (task.cleanup == CLEANUP_FAILED) CloudRed else CloudBlue,
        )
        if (task.cleanupMessage.isNotBlank()) {
            Text(task.cleanupMessage, style = CloudType.bodySmall, color = CloudColors.primary)
        }
        if (error.isNotBlank()) {
            Text(error, color = CloudRed, style = CloudType.bodySmall)
        }
        if (task.cleanup in setOf(CLEANUP_FAILED, CLEANUP_BLOCKED)) {
            CloudTextButton(
                enabled =
                    !retrying &&
                        model.hasSession &&
                        model.app.session.accountId() == task.owner &&
                        model.app.profile.id == task.profile,
                onClick = {
                    retrying = true
                    scope.launch {
                        try {
                            CloudCleanupWorker.retry(model.app, task)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = requestError(e, "整理重试失败")
                        } finally {
                            retrying = false
                        }
                    }
                },
            ) {
                Text("重试整理", style = CloudType.labelMedium)
            }
        }
    }
}
