package dev.jianpan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.repeatOnLifecycle
import dev.jianpan.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import kotlinx.coroutines.*

@Composable
fun OfflineTasksScreen(model: CloudModel, embedded: Boolean = false, close: () -> Unit) {
    val api = remember { model.api as? Pan115Api } ?: return
    val owner = remember { model.app.session.accountId() }
    val profile = remember { model.app.profile.id }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var pages by remember { mutableStateOf<List<CloudTaskPage115>>(emptyList()) }
    val tasks =
        remember(pages) { pages.flatMap { it.tasks }.distinctBy { it.hash.ifBlank { it.name } } }
    val latestTasks by rememberUpdatedState(tasks)
    val nextPage = pages.lastOrNull()?.nextPage
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var updated by remember { mutableLongStateOf(0L) }
    var filter by rememberSaveable { mutableStateOf("全部") }
    val submissions by model.app.cloudSubmissions.state.collectAsState()
    val local = submissions.filter {
        it.profile == model.app.profile.id && it.owner == model.app.session.accountId()
    }
    fun matching(remote: CloudTask115) = local.lastOrNull {
        runCatching { CloudDownloadLink.parse(it.magnet).hash.equals(remote.hash, true) }
            .getOrDefault(false) &&
            (it.folder == null ||
                remote.directoryId.isBlank() ||
                Pan115Api.directoryId(it.folder.path) == remote.directoryId)
    }
    val unmatched =
        local
            .filter {
                it.needsCleanup &&
                    tasks.none { remote -> matching(remote)?.id == it.id } &&
                    when (filter) {
                        "进行中" ->
                            it.status in setOf(CLOUD_QUEUED, CLOUD_SENDING, CLOUD_BLOCKED) ||
                                it.cleanup in
                                    setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED)
                        "已完成" -> it.cleanup == CLEANUP_DONE
                        "失败" -> it.status == CLOUD_REVIEW || it.cleanup == CLEANUP_FAILED
                        else -> true
                    }
            }
            .takeLast(20)
            .reversed()
    val visibleTasks = tasks.filter { task ->
        when (filter) {
            "进行中" -> task.status in 0..1
            "已完成" -> task.status == 2
            "失败" -> task.status == -1
            else -> true
        }
    }
    suspend fun refresh(more: Boolean = false, keepPages: Boolean = false) {
        if (loading) return
        val firstPage = if (more) nextPage ?: return else 1
        val limit = if (keepPages) pages.size.coerceAtLeast(1) else 1
        loading = true
        loadingMore = more
        try {
            val result = cloudIo {
                val fetched = mutableListOf<CloudTaskPage115>()
                var page: Int? = firstPage
                repeat(limit) {
                    val index = page ?: return@repeat
                    val batch = api.cloudTasksPage(index)
                    fetched.add(batch)
                    page = batch.nextPage
                }
                fetched.toList()
            }
            check(
                model.app.profile.id == profile &&
                    model.app.session.accountId() == owner &&
                    model.hasSession
            ) {
                "账号已变化，请重新打开离线任务列表"
            }
            pages = if (more) pages + result else result
            loaded = true
            error = ""
            updated = System.currentTimeMillis() / 1000
            cloudIo { CloudCleanupWorker.onTasksRefreshed(model.app, result.flatMap { it.tasks }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            error = requestError(e, "离线任务加载失败")
        } finally {
            loading = false
            loadingMore = false
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            refresh(keepPages = true)
            while (true) {
                delay(10_000)
                if (!loading && error.isBlank() && latestTasks.any { it.status in 0..1 })
                    refresh(keepPages = true)
            }
        }
    }
    ManagementScaffold(
        title = "离线任务列表", embedded = embedded,
        close = close,
        refresh = {
            scope.launch {
                refresh()
                if (error.isBlank()) listState.scrollToItem(0)
            }
        },
        refreshing = loading,
    ) {
        Column(Modifier.fillMaxSize()) {
            val filterCounts = remember(tasks) {
                mapOf(
                    "全部" to tasks.size,
                    "进行中" to tasks.count { it.status in 0..1 },
                    "已完成" to tasks.count { it.status == 2 },
                    "失败" to tasks.count { it.status == -1 },
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                items(listOf("全部", "进行中", "已完成", "失败"), key = { it }, contentType = { "filter" }) { option ->
                    CloudChip(option, filter == option, count = filterCounts[option]) { filter = option }
                }
            }
            LaunchedEffect(filter) { listState.scrollToItem(0) }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                item("overview", "overview") {
                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                        Text(
                            "115 网盘 · 已加载 ${tasks.size} 个任务",
                            style = MaterialTheme.typography.bodySmall,
                            color = CloudMuted,
                        )
                        if (updated > 0)
                            Text(
                                "更新于 ${date(updated)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CloudMuted,
                            )
                        if (nextPage != null && filter != "全部")
                            Text(
                                "筛选仅针对已加载任务，可继续加载更多",
                                style = MaterialTheme.typography.bodySmall,
                                color = CloudMuted,
                            )
                    }
                }
                if (error.isNotBlank())
                    item("error", "error") {
                        Surface(
                            color = CloudColors.dangerContainer,
                            shape = CloudShape.md,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                error,
                                color = CloudColors.danger,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(CloudSpacing.md),
                            )
                        }
                    }
                if (loaded && visibleTasks.isEmpty() && unmatched.isEmpty())
                    item("empty", "empty") {
                        Box(Modifier.fillParentMaxHeight(.7f).fillMaxWidth()) {
                            EmptyContent(
                                if (tasks.isEmpty()) "暂无离线任务"
                                else if (nextPage != null) "已加载任务中暂无${filter}任务"
                                else "暂无${filter}任务",
                                "提交 115 云下载后将在此显示进度",
                            )
                        }
                    }
                itemsIndexed(visibleTasks, key = { _, task -> "remote:${task.hash.ifBlank { task.name }}" }, contentType = { _, _ -> "offline" }) { _, task ->
                    val palette = CloudColors
                    val (pillColor, pillBg) =
                        when (task.status) {
                            -1 -> palette.danger to palette.dangerContainer
                            2 -> palette.success to palette.successContainer
                            in 0..1 -> CloudBlue to MaterialTheme.colorScheme.primaryContainer
                            else -> CloudMuted to MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    CloudCard(shape = CloudShape.lg, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(CloudSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            Text(
                                task.name.ifBlank { task.hash },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                            ) {
                                Box(Modifier.size(CloudSpacing.sm).clip(CircleShape).background(pillColor))
                                Text(
                                    "${task.statusLabel} · ${task.progressPercent.toInt()}% · ${bytes(task.size)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (task.status == -1) palette.danger else CloudMuted,
                                )
                            }
                            if (task.status in 0..1)
                                LinearProgressIndicator(
                                    progress = { (task.progressPercent / 100).toFloat() },
                                    modifier = Modifier.fillMaxWidth().height(CloudSpacing.track).clip(CircleShape),
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    gapSize = CloudSpacing.none,
                                    drawStopIndicator = {},
                                )
                            matching(task)?.let { CleanupStatus(model, it) }
                        }
                    }
                }
                if (nextPage != null)
                    item("next", "next") {
                        TextButton(
                            enabled = !loading,
                            onClick = { scope.launch { refresh(more = true) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (loadingMore) "正在加载更多…" else "加载更多任务")
                        }
                    }
                if (unmatched.isNotEmpty())
                    item("local-header", "local-header") {
                        Text(
                            "本机任务",
                            style = MaterialTheme.typography.labelLarge,
                            color = CloudMuted,
                        )
                    }
                items(unmatched, key = { "local:${it.id}" }, contentType = { "entry" }) { pending ->
                    CloudCard(shape = CloudShape.lg, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(CloudSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            Text(
                                pending.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                pending.status,
                                style = MaterialTheme.typography.bodySmall,
                                color = CloudMuted,
                            )
                            if (pending.message.isNotBlank())
                                Text(pending.message, style = MaterialTheme.typography.bodySmall)
                            CleanupStatus(model, pending)
                        }
                    }
                }
            }
        }
    }
}
