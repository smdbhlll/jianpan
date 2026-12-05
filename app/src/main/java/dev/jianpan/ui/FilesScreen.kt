package dev.jianpan.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.jianpan.*
import dev.jianpan.core.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilesScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    connect: (CloudProvider) -> Unit,
    createFolder: () -> Unit,
    upload: () -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (
            model.account == null &&
                model.files.isEmpty() &&
                (model.hasSession || model.restoringSession)
        ) {
            val loadingSession = model.busy || model.restoringSession
            Box(Modifier.fillMaxSize().padding(CloudSpacing.xl), contentAlignment = Alignment.Center) {
                CloudCard(
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.clip(MaterialTheme.shapes.extraLarge).cloudLoadingEdge(loadingSession),
                ) {
                    Column(
                        Modifier.widthIn(min = 240.dp, max = 320.dp).padding(CloudSpacing.xl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                    ) {
                        if (!loadingSession) {
                            CloudIconBadge(
                                "refresh",
                                CloudBlue,
                                MaterialTheme.colorScheme.primaryContainer,
                                boxSize = 48.dp,
                                iconSize = 24.dp,
                            )
                        }
                        Text(
                            if (loadingSession) "正在恢复网盘…" else "暂时无法连接网盘",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        if (!loadingSession) {
                            FilledTonalButton(onClick = { model.verify() }, shape = CircleShape) {
                                Text("重试")
                            }
                        }
                    }
                }
            }
            return
        }
        if (model.account == null && !model.hasSession && !model.restoringSession) {
            ConnectDrive(model.app.profile.provider, login, cookie, connect)
            return
        }
        val files = model.sortedFiles(false)
        val listState = model.listState(false)
        val pullState = rememberPullToRefreshState()
        val loadingFiles = model.listingLoading || model.busy
        PullToRefreshBox(
            isRefreshing = loadingFiles,
            onRefresh = { if (!model.busy && !model.listingLoading) model.refresh() },
            state = pullState,
            indicator = {
                CloudPullRefreshIndicator(
                    state = pullState,
                    isRefreshing = loadingFiles,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding =
                    PaddingValues(
                        start = CloudSpacing.lg,
                        end = CloudSpacing.lg,
                        bottom = CloudSpacing.lg,
                    ),
            ) {
                stickyHeader(key = "browser-location", contentType = "location") {
                    DirectoryToolbar(model, files.size, createFolder, upload)
                }
                if (model.directoryError.isNotBlank()) {
                    item(key = "directory-error") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().padding(bottom = CloudSpacing.sm),
                        ) {
                            Column(Modifier.padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm)) {
                                Text("无法加载文件", style = MaterialTheme.typography.titleSmall)
                                Text(model.directoryError, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = model::refresh, enabled = !loadingFiles) { Text("重试") }
                            }
                        }
                    }
                }
                if (files.isEmpty() && model.directoryError.isBlank()) {
                    item(key = "directory-state") {
                        Box(Modifier.fillParentMaxHeight(.6f).fillMaxWidth()) {
                            when {
                                loadingFiles -> Text(
                                    "正在读取文件…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CloudMuted,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                                model.filter != 0 -> EmptyContent(
                                    "没有符合筛选条件的文件",
                                    "可以查看当前目录中的其他类型。",
                                    icon = "filter",
                                ) { TextButton(onClick = { model.filter = 0 }) { Text("显示全部文件") } }
                                else -> EmptyContent(
                                    "文件夹为空",
                                    "上传文件到这里，或用新建文件夹整理内容。",
                                    icon = "folder",
                                )
                            }
                        }
                    }
                }
                itemsIndexed(
                    files,
                    key = { _, node -> node.path },
                    contentType = { _, node -> if (node.directory) "folder" else "file" },
                ) { index, n ->
                    FileItem(
                        model,
                        n,
                        n.path in model.selected,
                        model.selected.isNotEmpty(),
                        open = { open(n) },
                        select = { model.toggle(n) },
                        action = { name -> action(name, listOf(n)) },
                        shape = fileRowShape(index, files.lastIndex),
                        showDivider = index != files.lastIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectDrive(
    active: CloudProvider,
    login: () -> Unit,
    cookie: () -> Unit,
    connect: (CloudProvider) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = CloudSpacing.xl, vertical = CloudSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.xl),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                CloudIconBadge("folder", CloudBlue, MaterialTheme.colorScheme.primaryContainer,
                    boxSize = 56.dp, iconSize = 27.dp, shape = MaterialTheme.shapes.medium)
                Text("连接你的网盘", style = MaterialTheme.typography.headlineMedium)
                Text("选择一个网盘，登录后即可浏览文件。",
                    style = MaterialTheme.typography.bodyMedium, color = CloudMuted)
            }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column {
                    CloudProvider.entries.forEachIndexed { index, provider ->
                        if (index > 0) CloudInsetDivider()
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                if (provider == active) login() else connect(provider)
                            }.padding(CloudSpacing.lg),
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProviderIcon(provider, 36.dp, null)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(provider.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (provider == CloudProvider.BAIDU) "在百度官方页面登录" else "使用 CK 登录 115",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CloudMuted,
                                )
                            }
                            CloudIcon("chevron", CloudMuted, 18.dp)
                        }
                    }
                }
            }
            if (active == CloudProvider.BAIDU) {
                TextButton(onClick = cookie, modifier = Modifier.align(Alignment.Start)) {
                    Text("使用百度网盘 Cookie 登录")
                }
            }
        }
    }
}

internal fun fileRowShape(index: Int, lastIndex: Int): Shape {
    val top = if (index == 0) 16.dp else 0.dp
    val bottom = if (index == lastIndex) 16.dp else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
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
    shape: Shape,
    showDivider: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val interaction =
        if (selectionMode)
            Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { select() })
        else
            Modifier.combinedClickable(
                onClick = open,
                onLongClick = select,
                onLongClickLabel = if (node.directory) "选择文件夹" else "选择文件",
                role = Role.Button,
            )
    val palette = CloudColors
    val (badgeIcon, badgeTint, badgeBg) =
        when {
            node.directory -> Triple("folder", palette.folder, palette.folderContainer)
            node.video -> Triple("video", palette.video, palette.videoContainer)
            node.audio -> Triple("audio", palette.audio, palette.audioContainer)
            node.image -> Triple("image", palette.image, palette.imageContainer)
            else -> Triple("file", palette.document, palette.documentContainer)
        }
    Surface(
        shape = shape,
        color = if (selected) palette.selectedSurface else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().then(interaction).heightIn(min = 66.dp)
                    .padding(
                        start = CloudSpacing.md,
                        end = CloudSpacing.xs,
                        top = 8.dp,
                        bottom = 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(badgeBg)
                        .then(
                            if (node.thumbnail.isNotBlank())
                                Modifier.border(0.75.dp, palette.cardBorder, RoundedCornerShape(11.dp))
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CloudIcon(badgeIcon, badgeTint, 23.dp)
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
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        node.name,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!node.directory && node.video) VideoProgress(model, node)
                }
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (selectionMode) {
                        Checkbox(checked = selected, onCheckedChange = null)
                    } else {
                        IconButton(
                            onClick = { menu = true },
                            modifier = Modifier.semantics { contentDescription = "文件操作 " + node.name },
                        ) {
                            CloudIcon("more", CloudMuted, 20.dp)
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
            if (showDivider) HorizontalDivider(
                modifier = Modifier.padding(start = 66.dp, end = CloudSpacing.md),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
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
            modifier = Modifier.fillMaxWidth()
                .padding(top = 2.dp)
                .height(3.5.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "播放进度" },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}
