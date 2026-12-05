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
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
                            if (model.restoringSession) "正在恢复网盘" else "暂时无法连接网盘",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        if (!model.restoringSession) {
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
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.verticalGradient(listOf(CloudColors.heroStart, CloudColors.cardSurface))
                        )
                        .border(1.dp, CloudColors.cardBorder, RoundedCornerShape(28.dp))
                        .padding(horizontal = CloudSpacing.xl, vertical = CloudSpacing.xxl),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(84.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(CloudColors.cardSurface)
                                .border(1.dp, CloudColors.cardBorder, RoundedCornerShape(24.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CloudIconBadge(
                                "folder",
                                CloudBlue,
                                MaterialTheme.colorScheme.primaryContainer,
                                boxSize = 58.dp,
                                iconSize = 30.dp,
                                shape = RoundedCornerShape(18.dp),
                            )
                        }
                        Spacer(Modifier.height(CloudSpacing.xl))
                        Text(
                            "你的文件，轻松掌握",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            if (model.is115) "连接 115 网盘，开始浏览与播放" else "连接百度网盘，开始浏览与播放",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CloudMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = CloudSpacing.sm, bottom = CloudSpacing.xl),
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = CloudSpacing.xl),
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            listOf(
                                Triple("folder", "文件管理", CloudColors.folder to CloudColors.folderContainer),
                                Triple("video", "视频播放", CloudColors.video to CloudColors.videoContainer),
                                Triple("account", "多账号", CloudColors.document to CloudColors.documentContainer),
                            ).forEach { (icon, label, colors) ->
                                Surface(
                                    Modifier.weight(1f),
                                    shape = RoundedCornerShape(16.dp),
                                    color = CloudColors.cardSurfaceMuted,
                                    border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                                ) {
                                    Column(
                                        Modifier.padding(vertical = CloudSpacing.md, horizontal = CloudSpacing.xs),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                                    ) {
                                        CloudIconBadge(
                                            icon,
                                            colors.first,
                                            colors.second,
                                            boxSize = 34.dp,
                                            iconSize = 18.dp,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = login,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                        ) {
                            Text(
                                if (model.is115) "使用 CK 登录 115" else "账号密码登录",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Text(
                            if (model.is115) "CK 仅加密保存在本机" else "在百度官方页面输入账号密码并完成验证",
                            style = MaterialTheme.typography.bodySmall,
                            color = CloudMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        if (!model.is115) {
                            Spacer(Modifier.height(CloudSpacing.xs))
                            TextButton(onClick = cookie) { Text("使用 CK / Cookie 登录") }
                        }
                    }
                }
            }
            return
        }
        val files = model.sortedFiles(false)
        val listState = model.listState(false)
        val pullState = rememberPullToRefreshState()
        val loadingFiles = model.listingLoading || model.busy
        PullToRefreshBox(
            isRefreshing = loadingFiles,
            onRefresh = { if (!loadingFiles) model.refresh() },
            state = pullState,
            indicator = {
                if (!model.searching) {
                    if (loadingFiles) {
                        CloudFileLoadingStatus(
                            label = model.fileOperationLabel ?: "正在读取文件",
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = CloudSpacing.sm),
                        )
                    } else {
                        PullToRefreshDefaults.Indicator(
                            state = pullState,
                            isRefreshing = false,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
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
                        top = CloudSpacing.xs,
                        bottom = CloudSpacing.lg,
                    ),
            ) {
                item(key = "browser-location", contentType = "location") {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(bottom = CloudSpacing.sm)
                            .heightIn(min = 38.dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        if (model.path != "/") {
                            Surface(
                                onClick = { model.browse(parentPath(model.path)) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    "‹ 上级",
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        Text(
                            if (model.path == "/") "全部文件" else model.api.displayPath(model.path),
                            Modifier.weight(1f),
                            color = CloudMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        CloudPillTag(
                            "${files.size} 项",
                            color = CloudMuted,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        if (model.filter != 0) {
                            Surface(
                                onClick = { model.filter = 0 },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    listOf("全部", "视频", "音频", "图片", "其他")[model.filter] + " ×",
                                    color = CloudBlue,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                if (files.isEmpty() && !model.busy && !model.listingLoading)
                    item {
                        Box(Modifier.fillParentMaxHeight(.75f).fillMaxWidth()) {
                            EmptyContent("文件夹为空", "下拉刷新，或上传文件、新建文件夹")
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
                        first = index == 0,
                        last = index == files.lastIndex,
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
    first: Boolean,
    last: Boolean,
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
    val topRadius = if (first) 16.dp else 0.dp
    val bottomRadius = if (last) 16.dp else 0.dp
    Surface(
        shape = RoundedCornerShape(topRadius, topRadius, bottomRadius, bottomRadius),
        color = if (selected) palette.selectedSurface else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().then(interaction),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 66.dp)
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
                        .semantics { contentDescription = "文件类型 " + node.name }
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
            if (!last) HorizontalDivider(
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
