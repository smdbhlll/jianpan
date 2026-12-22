package dev.jianpan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudChip
import dev.jianpan.CloudColors
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import dev.jianpan.EmptyContent
import dev.jianpan.LocalClearance
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.Motion
import dev.jianpan.SmoothProgress
import dev.jianpan.cloudHorizontalPhysics
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.cloudSquircle
import dev.jianpan.core.CloudDownloadLink
import dev.jianpan.core.CloudTask115
import dev.jianpan.core.CloudTaskPage115
import dev.jianpan.core.Pan115Api
import dev.jianpan.core.bytes
import dev.jianpan.core.cloudIo
import dev.jianpan.core.date
import dev.jianpan.core.requestError
import dev.jianpan.transfer.CLEANUP_BLOCKED
import dev.jianpan.transfer.CLEANUP_DONE
import dev.jianpan.transfer.CLEANUP_FAILED
import dev.jianpan.transfer.CLEANUP_RUNNING
import dev.jianpan.transfer.CLEANUP_WAITING
import dev.jianpan.transfer.CLOUD_BLOCKED
import dev.jianpan.transfer.CLOUD_QUEUED
import dev.jianpan.transfer.CLOUD_REVIEW
import dev.jianpan.transfer.CLOUD_SENDING
import dev.jianpan.transfer.CloudCleanupWorker
import dev.jianpan.transfer.CloudSubmission
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun OfflineTasksScreen(model: CloudModel, embedded: Boolean = false, close: () -> Unit) {
    val api = remember { model.api as? Pan115Api } ?: return
    val owner = remember { model.app.session.accountId() }
    val profile = remember { model.app.profile.id }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var pages by remember { mutableStateOf<List<CloudTaskPage115>>(emptyList()) }
    val tasks = remember(pages) { pages.flatMap { it.tasks }.distinctBy { it.hash.ifBlank { it.name } } }
    val latestTasks by rememberUpdatedState(tasks)
    val nextPage = pages.lastOrNull()?.nextPage
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var updated by remember { mutableLongStateOf(0L) }
    var filter by rememberSaveable { mutableStateOf("全部") }
    LaunchedEffect(loading, pulled) {
        if (pulled && !loading) {
            delay(Motion.fast.toLong())
            pulled = false
        }
    }
    val submissions by model.app.cloudSubmissions.state.collectAsState()
    val activeProfile = model.app.profile.id
    val activeOwner = model.app.session.accountId()
    val local = remember(submissions, activeProfile, activeOwner) {
        submissions.filter { it.profile == activeProfile && it.owner == activeOwner }
    }
    val indexedSubmissions = remember(local) {
        local.map { sub ->
            val hash = runCatching { CloudDownloadLink.parse(sub.magnet).hash.lowercase(Locale.ROOT) }.getOrDefault("")
            val dirId = sub.folder?.path?.let { runCatching { Pan115Api.directoryId(it) }.getOrNull() }
            Triple(sub, hash, dirId)
        }
    }
    val matchedByTask = remember(tasks, indexedSubmissions) {
        if (indexedSubmissions.isEmpty() || tasks.isEmpty()) emptyMap()
        else {
            val byHash = indexedSubmissions.filter { it.second.isNotEmpty() }.groupBy { it.second }
            buildMap<String, CloudSubmission>(tasks.size) {
                for (remote in tasks) {
                    val candidates = byHash[remote.hash.lowercase(Locale.ROOT)] ?: continue
                    val hit = candidates.lastOrNull { (_, _, dirId) ->
                        dirId == null || remote.directoryId.isBlank() || dirId == remote.directoryId
                    }?.first
                    if (hit != null) put(remote.hash.ifBlank { remote.name }, hit)
                }
            }
        }
    }
    val matchedIds = remember(matchedByTask) {
        matchedByTask.values.mapTo(hashSetOf()) { it.id }
    }
    val unmatched = remember(local, matchedIds, filter) {
        local.filter {
            it.needsCleanup &&
                it.id !in matchedIds &&
                when (filter) {
                    "进行中" ->
                        it.status in setOf(CLOUD_QUEUED, CLOUD_SENDING, CLOUD_BLOCKED) ||
                            it.cleanup in setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED)
                    "已完成" -> it.cleanup == CLEANUP_DONE
                    "失败" -> it.status == CLOUD_REVIEW || it.cleanup == CLEANUP_FAILED
                    else -> true
                }
        }.takeLast(20).reversed()
    }
    val visibleTasks = remember(tasks, filter) {
        tasks.filter { task ->
            when (filter) {
                "进行中" -> task.status in 0..1
                "已完成" -> task.status == 2
                "失败" -> task.status == -1
                else -> true
            }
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
                    model.hasSession,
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
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh(keepPages = true)
            while (true) {
                delay(10_000)
                if (!loading && error.isBlank() && latestTasks.any { it.status in 0..1 }) {
                    refresh(keepPages = true)
                }
            }
        }
    }
    val topPadding = if (embedded) LocalTopBarPadding.current else CloudSpacing.none
    val bottomPadding = if (embedded) LocalClearance.current else CloudSpacing.sm
    ManagementScaffold(
        title = "离线任务列表",
        embedded = embedded,
        close = close,
        refresh = {
            scope.launch {
                if (embedded) pulled = true
                try {
                    refresh()
                    if (error.isBlank()) listState.scrollToItem(0)
                } finally {
                    if (pulled && !loading) {
                        delay(Motion.fast.toLong())
                        pulled = false
                    }
                }
            }
        },
        refreshing = if (embedded) pulled else loading,
    ) {
        val filterCounts = remember(tasks) {
            mapOf(
                "全部" to tasks.size,
                "进行中" to tasks.count { it.status in 0..1 },
                "已完成" to tasks.count { it.status == 2 },
                "失败" to tasks.count { it.status == -1 },
            )
        }
        val updatedLabel = remember(updated) { if (updated > 0) "更新于 ${date(updated)}" else "" }
        val filterScroll = rememberScrollState()
        val filterBar: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .cloudHorizontalPhysics()
                    .horizontalScroll(filterScroll)
                    .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                listOf("全部", "进行中", "已完成", "失败").forEach { option ->
                    CloudChip(option, filter == option, count = filterCounts[option]) { filter = option }
                }
            }
        }
        LaunchedEffect(filter) { listState.scrollToItem(0) }
        Column(Modifier.fillMaxSize()) {
            if (!embedded) filterBar()
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().cloudScrollPhysics(LocalPageScrollBehavior.current),
                state = listState,
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    top = topPadding + CloudSpacing.xs,
                    bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                if (embedded) {
                    item("filters", "filters") { filterBar() }
                }
                item("overview", "overview") {
                    Column(
                        Modifier.padding(horizontal = CloudSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                    ) {
                        Text(
                            "115 网盘 · 已加载 ${tasks.size} 个任务",
                            style = CloudType.bodySmall,
                            color = CloudMuted,
                        )
                        if (updatedLabel.isNotEmpty()) {
                            Text(updatedLabel, style = CloudType.bodySmall, color = CloudMuted)
                        }
                        if (nextPage != null && filter != "全部") {
                            Text("筛选仅针对已加载任务，可继续加载更多", style = CloudType.bodySmall, color = CloudMuted)
                        }
                    }
                }
                if (error.isNotBlank()) {
                    item("error", "error") {
                        Text(
                            error,
                            color = CloudColors.danger,
                            style = CloudType.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = CloudSpacing.lg)
                                .cloudSquircle(CloudColors.dangerContainer, CloudRadius.md)
                                .padding(CloudSpacing.md),
                        )
                    }
                }
                if (loaded && visibleTasks.isEmpty() && unmatched.isEmpty()) {
                    item("empty", "empty") {
                        Box(Modifier.fillParentMaxHeight(.7f).fillMaxWidth().padding(horizontal = CloudSpacing.lg)) {
                            EmptyContent(
                                if (tasks.isEmpty()) "暂无离线任务"
                                else if (nextPage != null) "已加载任务中暂无${filter}任务"
                                else "暂无${filter}任务",
                                "提交 115 云下载后将在此显示进度",
                            )
                        }
                    }
                }
                items(
                    visibleTasks,
                    key = { task -> "remote:${task.hash.ifBlank { task.name }}" },
                    contentType = { "offline" },
                ) { task ->
                    val cleanup = matchedByTask[task.hash.ifBlank { task.name }]
                    OfflineTaskCard(task = task, cleanup = cleanup, model = model)
                }
                if (nextPage != null) {
                    item("next", "next") {
                        CloudTextButton(
                            enabled = !loading,
                            onClick = { scope.launch { refresh(more = true) } },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg),
                        ) {
                            Text(if (loadingMore) "正在加载更多…" else "加载更多任务", style = CloudType.labelMedium)
                        }
                    }
                }
                if (unmatched.isNotEmpty()) {
                    item("local-header", "local-header") {
                        SmallTitle(
                            text = "本机任务",
                            insideMargin = PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
                        )
                    }
                }
                items(unmatched, key = { "local:${it.id}" }, contentType = { "entry" }) { pending ->
                    LocalPendingTaskCard(pending = pending, model = model)
                }
            }
        }
    }
}

@Composable
private fun OfflineTaskCard(
    task: CloudTask115,
    cleanup: CloudSubmission?,
    model: CloudModel,
) {
    val palette = CloudColors
    val dotColor = when (task.status) {
        -1 -> palette.danger
        2 -> palette.success
        in 0..1 -> CloudBlue
        else -> CloudMuted
    }
    val subtitle = remember(task.statusLabel, task.progressPercent, task.size) {
        "${task.statusLabel} · ${task.progressPercent.toInt()}% · ${bytes(task.size)}"
    }
    CloudCard(
        cornerRadius = CloudRadius.lg,
        modifier = Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg),
    ) {
        Column(
            Modifier.padding(CloudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Text(
                task.name.ifBlank { task.hash },
                style = CloudType.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = palette.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                Box(Modifier.size(CloudSpacing.sm).clip(CircleShape).background(dotColor))
                Text(
                    subtitle,
                    style = CloudType.bodySmall,
                    color = if (task.status == -1) palette.danger else CloudMuted,
                )
            }
            if (task.status in 0..1) {
                SmoothProgress((task.progressPercent / 100).toFloat(), color = CloudBlue)
            }
            if (cleanup != null) {
                CleanupStatus(model, cleanup)
            }
        }
    }
}

@Composable
private fun LocalPendingTaskCard(
    pending: CloudSubmission,
    model: CloudModel,
) {
    CloudCard(
        cornerRadius = CloudRadius.lg,
        modifier = Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg),
    ) {
        Column(
            Modifier.padding(CloudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Text(
                pending.label,
                style = CloudType.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = CloudColors.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(pending.status, style = CloudType.bodySmall, color = CloudMuted)
            if (pending.message.isNotBlank()) {
                Text(pending.message, style = CloudType.bodySmall, color = CloudColors.primary)
            }
            CleanupStatus(model, pending)
        }
    }
}
