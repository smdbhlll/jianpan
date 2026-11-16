package dev.jianpan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import dev.jianpan.core.requestError
import dev.jianpan.transfer.*
import kotlinx.coroutines.*

@Composable
internal fun CleanupStatus(model: CloudModel, task: CloudSubmission) {
    if (!task.needsCleanup || task.cleanup.isBlank()) return
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            task.cleanup,
            style = MaterialTheme.typography.bodySmall,
            color =
                if (task.cleanup == CLEANUP_FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
        )
        if (task.cleanupMessage.isNotBlank())
            Text(task.cleanupMessage, style = MaterialTheme.typography.bodySmall)
        if (error.isNotBlank())
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        if (task.cleanup in setOf(CLEANUP_FAILED, CLEANUP_BLOCKED))
            TextButton(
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
                Text("重试整理")
            }
    }
}
