package dev.jianpan.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.jianpan.*
import dev.jianpan.core.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilesScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (
            model.account == null &&
                model.files.isEmpty() &&
                (model.hasSession || model.restoringSession)
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (model.busy || model.restoringSession)
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                Text(
                    if (model.restoringSession) "正在恢复网盘" else "暂时无法连接网盘",
                    Modifier.padding(16.dp),
                    color = CloudMuted,
                )
                if (!model.restoringSession) TextButton(onClick = { model.verify() }) { Text("重试") }
            }
            return
        }
        if (model.account == null && !model.hasSession && !model.restoringSession) {
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CloudSpacing.xl, vertical = CloudSpacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(24.dp))
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                        CloudIcon("folder", CloudBlue, 42.dp)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    "你的文件，轻松掌握",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    if (model.is115) "连接 115 网盘，开始浏览与播放" else "连接百度网盘，开始浏览与播放",
                    color = CloudMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                Row(
                    Modifier.widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .padding(top = CloudSpacing.sm, bottom = CloudSpacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.lg),
                ) {
                    listOf("folder" to "文件管理", "video" to "视频播放", "account" to "多账号").forEach {
                        (icon, label) ->
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            CloudIcon(icon, CloudMuted, 20.dp)
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = CloudMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                Button(
                    onClick = login,
                    modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(top = 12.dp),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Text(if (model.is115) "使用 CK 登录 115" else "账号密码登录")
                }
                Text(
                    if (model.is115) "CK 仅加密保存在本机" else "在百度官方页面输入账号密码并完成验证",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (!model.is115) TextButton(onClick = cookie) { Text("使用 CK / Cookie 登录") }
            }
            return
        }
        if (model.selected.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { model.selected = emptySet() }) { Text("取消") }
                Text(
                    "已选 " + model.selected.size + " 项",
                    Modifier.weight(1f),
                    fontWeight = FontWeight.Medium,
                )
                TextButton(
                    onClick = { model.selected = model.sortedFiles(false).map { it.path }.toSet() }
                ) {
                    Text("全选")
                }
            }
        }

        val files = model.sortedFiles(false)
        val listState = model.listState(false)
        PullToRefreshBox(
            isRefreshing = model.listingLoading,
            onRefresh = { if (!model.busy && !model.listingLoading) model.refresh() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding =
                    PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
            ) {
                item(key = "browser-location", contentType = "location") {
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .padding(bottom = CloudSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        if (model.path != "/")
                            TextButton(onClick = { model.browse(parentPath(model.path)) }) {
                                Text("‹ 上级")
                            }
                        Text(
                            if (model.path == "/") "全部文件" else model.api.displayPath(model.path),
                            Modifier.weight(1f),
                            color = CloudMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${files.size} 项",
                            style = MaterialTheme.typography.labelMedium,
                            color = CloudMuted,
                        )
                        if (model.filter != 0)
                            TextButton(onClick = { model.filter = 0 }) {
                                Text(
                                    listOf("全部", "视频", "音频", "图片", "其他")[model.filter] + " ×",
                                    fontSize = 12.sp,
                                )
                            }
                    }
                }
                if (files.isEmpty())
                    item {
                        if (model.busy || model.listingLoading)
                            Box(
                                Modifier.fillParentMaxHeight(.75f).fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                            }
                        else
                            Box(Modifier.fillParentMaxHeight(.75f).fillMaxWidth()) {
                                EmptyContent("文件夹为空", "下拉刷新，或上传文件、新建文件夹")
                            }
                    }
                items(
                    files,
                    key = { it.path },
                    contentType = { if (it.directory) "folder" else "file" },
                ) { n ->
                    FileItem(
                        model,
                        n,
                        n.path in model.selected,
                        model.selected.isNotEmpty(),
                        open = { if (model.selected.isNotEmpty()) model.toggle(n) else open(n) },
                        select = { model.toggle(n) },
                        action = { name -> action(name, listOf(n)) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun FileItem(
    model: CloudModel,
    node: Node,
    selected: Boolean,
    selectionMode: Boolean,
    open: () -> Unit,
    select: () -> Unit,
    action: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color =
            if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
        border = if (selected) BorderStroke(1.dp, CloudBlue.copy(alpha = .5f)) else null,
        modifier =
            Modifier.fillMaxWidth()
                .semantics { this.selected = selected }
                .combinedClickable(
                    onClick = open,
                    onLongClick = { if (!selected) select() },
                    onLongClickLabel = "选择文件",
                    role = Role.Button,
                ),
    ) {
        Row(
            Modifier.heightIn(min = 76.dp)
                .padding(
                    start = CloudSpacing.md,
                    end = CloudSpacing.xs,
                    top = CloudSpacing.md,
                    bottom = CloudSpacing.md,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { select() })
            Box(
                Modifier.size(46.dp)
                    .semantics { contentDescription = "文件类型 " + node.name }
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        when {
                            node.directory -> MaterialTheme.colorScheme.tertiaryContainer
                            node.audio || node.image -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CloudIcon(
                    if (node.directory) "folder"
                    else if (node.video) "video"
                    else if (node.audio) "audio" else if (node.image) "image" else "file",
                    when {
                        node.directory -> MaterialTheme.colorScheme.tertiary
                        node.audio || node.image -> MaterialTheme.colorScheme.secondary
                        else -> CloudBlue
                    },
                    24.dp,
                )
                if (node.thumbnail.isNotBlank())
                    AsyncImage(
                        model =
                            remember(node, model.app.session.accountId()) {
                                model.app.imageRequest(node)
                            },
                        imageLoader = model.app.imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
            }
            Column(
                Modifier.weight(1f).padding(horizontal = CloudSpacing.md),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
            ) {
                Text(
                    node.name,
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    remember(node.directory, node.size, node.modified) {
                        if (node.directory) "文件夹"
                        else "${bytes(node.size)} · ${date(node.modified)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                if (!node.directory && node.video) VideoProgress(model, node)
            }
            if (!selectionMode)
                Box {
                    IconButton(
                        onClick = { menu = true },
                        modifier = Modifier.semantics { contentDescription = "文件操作 " + node.name },
                    ) {
                        CloudIcon("more", CloudMuted)
                    }
                    FileActionsMenu(
                        listOf(node),
                        menu,
                        { menu = false },
                        action = { name ->
                            menu = false
                            if (name == "play") model.play(node) else action(name)
                        },
                        select = {
                            menu = false
                            select()
                        },
                    )
                }
        }
    }
}

@Composable
private fun VideoProgress(model: CloudModel, node: Node) {
    val owner = model.app.session.accountId()
    val history = model.app.playbackHistory
    key(owner, node) {
        val progress =
            if (owner.isBlank()) 0f
            else {
                val updates = remember(history) { history.observeWatchedFraction(owner, node) }
                val initial = remember(history) { history.read(owner, node)?.watchedFraction ?: 0f }
                updates.collectAsState(initial).value
            }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(3.dp)
                .semantics { contentDescription = "播放进度" },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}
