package dev.jianpan.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.jianpan.*
import dev.jianpan.core.*

@Composable
internal fun IconAction(icon: String, label: String, click: () -> Unit) {
    IconButton(click, Modifier.semantics { contentDescription = label }) { CloudIcon(icon, CloudColors.primary, CloudSpacing.icon) }
}

@Composable
internal fun FavoriteButton(model: CloudModel, node: Node, favorite: Boolean) {
    val label = if (favorite) "取消收藏" else "收藏"
    IconButton({ model.fusion.toggleFavorite(node) }, Modifier.size(CloudSpacing.handle).semantics { contentDescription = "$label ${node.name}" }) {
        CloudIcon("star", if (favorite) CloudColors.warning else CloudMuted, CloudSpacing.icon, favorite)
    }
}

internal fun formatVideoDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    else "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Composable
internal fun PlaybackProgressBar(
    progress: PlaybackProgress,
    modifier: Modifier = Modifier,
    onMedia: Boolean = false,
) {
    SmoothProgress(
        value = progress.watchedFraction,
        modifier = modifier.semantics { contentDescription = "播放进度" },
        color = CloudBlue,
        height = CloudSpacing.tiny,
        trackColor = if (onMedia) FixedColor.white.copy(alpha = 0.28f) else CloudColors.cardSurfaceMuted,
    )
}

@Composable
internal fun Breadcrumb(path: String, display: String, navigate: (String) -> Unit) {
    val scroll = rememberScrollState()
    val parts = path.split('/').filter { it.isNotBlank() }
    val names = display.split('/').filter { it.isNotBlank() }
    LaunchedEffect(path, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue, Motion.standard()) }
    Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.handle).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        for (index in 0..parts.size) {
            val current = index == parts.size
            if (index > 0) CloudIcon("chevron", CloudColors.tertiary, CloudSpacing.lg)
            Text(if (index == 0) "根目录" else names.getOrNull(index - 1) ?: parts[index - 1],
                style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                color = if (current) CloudColors.primary else CloudMuted, maxLines = 1,
                modifier = Modifier.clip(CloudShape.sm).clickable(enabled = !current) {
                    navigate(parts.take(index).joinToString("/", "/"))
                }.padding(horizontal = CloudSpacing.xs, vertical = CloudSpacing.sm))
        }
    }
}

@Composable
private fun DriveDropdown(source: CloudProvider?, choose: (CloudProvider?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val (label, tint, background) = when (source) {
        null -> Triple("全部", CloudBlue, CloudColors.selectedSurface)
        CloudProvider.BAIDU -> Triple("百度", CloudColors.baidu, CloudColors.baiduContainer)
        CloudProvider.CLOUD115 -> Triple("115", CloudColors.pan115, CloudColors.pan115Container)
    }
    Box {
        Box(Modifier.heightIn(min = CloudSpacing.touch).semantics {
            contentDescription = "选择网盘"
            stateDescription = source?.label ?: "全部网盘"
            role = Role.DropdownList
        }.clip(CloudShape.pill).pressable { expanded = true }, contentAlignment = Alignment.Center) {
            Row(Modifier.background(background, CloudShape.pill).heightIn(min = CloudSpacing.xxl)
                .padding(start = CloudSpacing.md, end = CloudSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
                CloudIcon("down", tint, CloudSpacing.smallIcon)
            }
        }
        CloudDropdownMenu(expanded, { expanded = false }) {
            listOf(null, CloudProvider.BAIDU, CloudProvider.CLOUD115).forEach { provider ->
                CloudMenuChoice(provider?.label ?: "全部网盘", provider == source) {
                    expanded = false
                    choose(provider)
                }
            }
        }
    }
}

@Composable
internal fun BrowserFilters(model: CloudModel, search: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    var types by remember { mutableStateOf(false) }
    val filters = listOf("全部", "视频", "音频", "图片", "其他", "文档")
    Row(
        Modifier.fillMaxWidth().padding(vertical = CloudSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
    ) {
        if (!search && model.path != "/") ProviderBadge(model.app.profile.provider)
        else DriveDropdown(if (search) model.fusion.searchSource else model.fusion.source) { provider ->
            model.fusion.chooseSource(provider, search)
            model.selected = emptySet()
            if (search && model.query.isNotBlank()) model.search(model.query)
        }
        Spacer(Modifier.width(CloudSpacing.xs))
        if (!search) {
            Box(Modifier.weight(1f)) {
                Breadcrumb(model.path, model.api.displayPath(model.path)) { model.browse(it) }
            }
        } else {
            Box(Modifier.weight(1f)) {
                if (model.query.isNotBlank()) {
                    Text(
                        "${model.sortedFiles(true).size} 项",
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (model.filter != 0) {
            CloudChip(filters[model.filter] + " ×", true) { model.filter = 0 }
        }
        Box {
            IconButton(
                onClick = { types = false; menu = true },
                modifier = Modifier.size(CloudSpacing.tileIcon).semantics { contentDescription = "排序与筛选" },
            ) {
                CloudIcon("sort", if (model.filter != 0) CloudBlue else CloudColors.primary, CloudSpacing.icon)
            }
            SortFilterMenu(model, search, filters, menu, types, { types = it }) { menu = false }
        }
        IconButton(
            onClick = model::toggleGrid,
            modifier = Modifier.size(CloudSpacing.tileIcon).semantics {
                contentDescription = if (model.grid) "列表视图" else "网格视图"
            },
        ) {
            CloudIcon(if (model.grid) "list" else "grid", CloudColors.primary, CloudSpacing.icon)
        }
    }
}

@Composable
private fun SortFilterMenu(
    model: CloudModel,
    search: Boolean,
    filters: List<String>,
    expanded: Boolean,
    types: Boolean,
    setTypes: (Boolean) -> Unit,
    dismiss: () -> Unit,
) {
    CloudDropdownMenu(expanded, dismiss, pageKey = types) {
        if (types) {
            CloudMenuBack("筛选文件类型") { setTypes(false) }
            filters.forEachIndexed { index, label ->
                CloudMenuChoice(label, model.filter == index) { model.filter = index; dismiss() }
            }
        } else {
            CloudMenuLink("筛选文件类型", filters[model.filter]) { setTypes(true) }
            CloudMenuNote("排序方式 · 再次点击切换升降序")
            listOf("按名称", "按修改时间", "按大小").forEachIndexed { index, label ->
                val suffix = if (model.sort != index) "" else if (model.sortDescending) " ↓" else " ↑"
                CloudMenuChoice(label + suffix, model.sort == index) { model.changeSort(index) }
            }
            SortSwitch("文件夹靠前", model.foldersFirst, model::updateFoldersFirst)
            if (!search) {
                SortSwitch("仅当前文件夹", model.onlyCurrentFolderSort, model::setOnlyCurrentFolderSort)
                if (model.onlyCurrentFolderSort) SortSwitch("同时应用于子文件夹", model.sortIncludesChildren, model::setSortIncludesChildren)
                CloudMenuNote(model.sortSourceDescription)
            }
        }
    }
}

@Composable
internal fun FilesScreen(model: CloudModel, bind: (CloudProvider) -> Unit, open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit, create: (String, CloudProvider) -> Unit) {
    val selecting = model.selected.isNotEmpty()
    var menu by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    val angle by animateFloatAsState(if (menu) 45f else 0f, Motion.standard(Motion.fast), label = "fab")
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!selecting) {
                Column(Modifier.fillMaxWidth().background(CloudBg)) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg)) {
                        BrowserFilters(model)
                    }
                    HorizontalDivider(thickness = CloudSpacing.hairline, color = CloudColors.divider)
                }
            }
            Box(Modifier.weight(1f)) {
                BrowserContent(model, false, bind, open, action, CloudSpacing.none) { menu = true }
            }
        }
        AnimatedVisibility(!selecting, Modifier.align(Alignment.BottomEnd).padding(end = CloudSpacing.inset, bottom = LocalClearance.current),
            enter = scaleIn(Motion.snappy()) + fadeIn(Motion.standard()), exit = scaleOut(Motion.standard(Motion.fast))) {
            FloatingActionButton({ menu = !menu }, Modifier.size(CloudSpacing.fab).semantics { contentDescription = "更多操作" },
                shape = CloudShape.task, containerColor = CloudBlue, contentColor = FixedColor.white) {
                Box(Modifier.rotate(angle)) { CloudIcon("add", FixedColor.white, CloudSpacing.largeIcon) }
            }
        }
    }
    if (menu) CloudSheet({ menu = false; pick = null }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.inset).padding(bottom = CloudSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            val target = if (model.path == "/") model.fusion.source else model.app.profile.provider
            if (pick == null) {
                Text("添加到网盘", style = MaterialTheme.typography.titleLarge)
                val entries = listOf(
                    Triple("mkdir", "newfolder" to "新建文件夹", Triple("在当前目录创建", CloudColors.folder, CloudColors.folderContainer)),
                    Triple("upload", "upload" to "上传文件", Triple("从本机选择文件", CloudBlue, CloudColors.selectedSurface)),
                    Triple("offline", "offline" to "115 云下载", Triple("磁力或 ed2k 离线", CloudColors.pan115, CloudColors.pan115Container)),
                    Triple("share", "link" to "打开分享链接", Triple("识别百度或 115 分享", CloudColors.archive, CloudColors.archiveContainer)),
                )
                entries.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                        row.forEach { (id, iconTitle, meta) ->
                            val (icon, label) = iconTitle
                            val (subtitle, tint, bg) = meta
                            Surface(
                                shape = CloudShape.lg,
                                color = CloudColors.cardSurfaceMuted,
                                border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
                                modifier = Modifier.weight(1f).clip(CloudShape.lg).pressable {
                                    if (target == null && id in listOf("mkdir", "upload")) pick = id
                                    else {
                                        menu = false
                                        create(id, if (id == "offline") CloudProvider.CLOUD115 else target ?: model.app.profile.provider)
                                    }
                                },
                            ) {
                                Column(Modifier.padding(CloudSpacing.md), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                                    CloudIconBadge(icon, tint, bg, boxSize = CloudSpacing.tileIcon, iconSize = CloudSpacing.inset, shape = CloudShape.md)
                                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                                        Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CloudMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    IconAction("back", "返回") { pick = null }
                    Text("选择目标网盘", style = MaterialTheme.typography.titleLarge)
                }
                CloudProvider.entries.forEach { provider ->
                    Surface(
                        shape = CloudShape.md,
                        color = CloudColors.cardSurfaceMuted,
                        border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
                        modifier = Modifier.fillMaxWidth().clip(CloudShape.md).pressable {
                            val operation = pick ?: return@pressable
                            pick = null
                            menu = false
                            create(operation, provider)
                        },
                    ) {
                        Row(Modifier.padding(CloudSpacing.md), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                            ProviderIcon(provider, CloudSpacing.xl, null)
                            Text(provider.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            CloudIcon("chevron", CloudMuted, CloudSpacing.lg)
                        }
                    }
                }
            }
        }
    }
}

private class DirectoryFrame(val path: String, val files: List<Node>, val loading: Boolean, val list: LazyListState)

@Composable
internal fun BrowserContent(model: CloudModel, search: Boolean, bind: (CloudProvider) -> Unit,
    open: (Node) -> Unit, action: (String, List<Node>) -> Unit, inset: androidx.compose.ui.unit.Dp = CloudSpacing.none,
    clearSearch: () -> Unit = {}, add: () -> Unit = {}) {
    val fusion = model.fusion
    val source = if (search) fusion.searchSource else if (model.path != "/") model.app.profile.provider else fusion.source
    val activeVisible = source == null || source == model.app.profile.provider
    val peerVisible = source != model.app.profile.provider
    val loading = activeVisible && (if (search) model.searchLoading else model.listingLoading || model.restoringSession) || peerVisible && fusion.loading
    val signed = when (source) {
        null -> model.hasSession || fusion.peer != null
        model.app.profile.provider -> model.hasSession
        else -> fusion.peer != null
    }
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(loading, pulled) { if (pulled && !loading) { kotlinx.coroutines.delay(Motion.fast.toLong()); pulled = false } }
    val distance = with(LocalDensity.current) { if (LocalReduceMotion.current) 0 else CloudSpacing.xl.roundToPx() }
    val space = LocalClearance.current + if (!search) CloudSpacing.row else CloudSpacing.sm
    val padding = PaddingValues(start = CloudSpacing.lg, end = CloudSpacing.lg, top = inset + CloudSpacing.sm, bottom = space)
    val failure = (if (search) model.searchFailure else model.listingFailure).takeIf { activeVisible && it.isNotEmpty() }
        ?: fusion.failure.takeIf { peerVisible }.orEmpty()
    val path = if (search) "search" else model.path
    val entries = model.sortedFiles(search)
    val favorites = rememberFavorites(model)
    val starred = remember(favorites) { favorites.mapTo(hashSetOf()) { it.savedKey } }
    val listState = model.listState(search)
    val frame = remember(path, entries, loading, listState) { DirectoryFrame(path, entries, loading, listState) }
    Box(Modifier.fillMaxSize().imePadding()) {
        AnimatedContent(frame, contentKey = { it.path }, transitionSpec = {
            val direction = if (targetState.path.length > initialState.path.length) 1 else -1
            (slideInHorizontally(Motion.standard(Motion.directory)) { direction * distance } + fadeIn(Motion.standard(Motion.directory))) togetherWith
                (slideOutHorizontally(Motion.standard(Motion.directory)) { -direction * distance } + fadeOut(Motion.standard(Motion.directory)))
        }, label = "directory") { current ->
            val files = current.files
            Crossfade(current.loading && files.isEmpty(), animationSpec = Motion.standard(Motion.reveal), label = "loading") { waiting ->
                if (waiting) Box(Modifier.padding(top = inset, bottom = LocalClearance.current)) { PageLoading() }
                else if (files.isEmpty()) Box(Modifier.fillMaxSize().padding(top = inset, bottom = LocalClearance.current)
                    .verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    when {
                        !signed -> EmptyContent("连接网盘", "登录后即可浏览和搜索文件", "登录${(source ?: model.app.profile.provider).label}") { bind(source ?: model.app.profile.provider) }
                        failure.isNotEmpty() -> EmptyContent("暂时无法读取", failure, "重试", model::refresh)
                        model.filter != 0 -> EmptyContent("没有匹配的文件", "试试其他文件类型", "清除筛选") { model.filter = 0 }
                        search -> EmptyContent("没有匹配的文件", "试试其他关键词或网盘", "清空关键词", clearSearch)
                        else -> EmptyContent("文件夹为空", "可上传文件或新建文件夹", "添加文件", add)
                    }
                } else CloudRefresh(pulled, { pulled = true; model.refresh() }, inset) {
                    Crossfade(model.grid, animationSpec = Motion.standard(), label = "view") { grid ->
                        if (grid) {
                            val columns = if (LocalWide.current) GridCells.Adaptive(CloudSpacing.gridCell) else GridCells.Fixed(if (model.filter == 3) 3 else 2)
                            LazyVerticalGrid(columns, Modifier.fillMaxSize(), contentPadding = padding,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md), verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                                items(files, key = { it.identity }, contentType = { "cover" }) { node ->
                                    FileItem(model, node, true, false, false, node.savedKey in starred, open, action)
                                }
                                item(key = "footer", contentType = "footer", span = { GridItemSpan(maxLineSpan) }) { PageFooter(current.loading, failure.isNotEmpty(), model::refresh) }
                            }
                        } else LazyColumn(Modifier.fillMaxSize(), state = current.list, contentPadding = padding) {
                            itemsIndexed(files, key = { _, node -> node.identity }, contentType = { _, node -> if (node.directory) "folder" else "file" }) { index, node ->
                                FileItem(model, node, false, index == 0, index == files.lastIndex, node.savedKey in starred, open, action)
                            }
                            item(key = "footer", contentType = "footer") { PageFooter(current.loading, failure.isNotEmpty(), model::refresh) }
                        }
                    }
                }
            }
        }
        model.fileOperationLabel?.let { CloudFileLoadingStatus(it, Modifier.align(Alignment.TopCenter).padding(top = inset)) { PulseDots() } }
    }
}

@Composable
private fun FileItem(model: CloudModel, node: Node, grid: Boolean, first: Boolean, last: Boolean, favorite: Boolean,
    open: (Node) -> Unit, action: (String, List<Node>) -> Unit) {
    val selected = model.selectionKey(node) in model.selected
    val selecting = model.selected.isNotEmpty()
    var menu by remember(node.identity) { mutableStateOf(false) }
    val palette = CloudColors
    val shape = if (grid) CloudShape.md else CloudShape.lg.copy(
        topStart = if (first) CloudShape.lg.topStart else ZeroCornerSize,
        topEnd = if (first) CloudShape.lg.topEnd else ZeroCornerSize,
        bottomStart = if (last) CloudShape.lg.bottomStart else ZeroCornerSize,
        bottomEnd = if (last) CloudShape.lg.bottomEnd else ZeroCornerSize)
    val match = if (model.searching) model.query else ""
    val highlight = CloudBlue
    val title = remember(node.name, match, highlight) {
        buildAnnotatedString {
            append(node.name)
            if (match.isNotBlank()) {
                var index = node.name.indexOf(match, ignoreCase = true)
                while (index >= 0) {
                    addStyle(SpanStyle(highlight, fontWeight = FontWeight.Bold), index, index + match.length)
                    index = node.name.indexOf(match, index + match.length, ignoreCase = true)
                }
            }
        }
    }
    val trailing: @Composable () -> Unit = {
        if (!selecting) FavoriteButton(model, node, favorite)
        else Box(Modifier.size(CloudSpacing.handle), contentAlignment = Alignment.Center) {
            CloudIcon(if (selected) "select" else "selectoff", if (selected) CloudBlue else CloudColors.tertiary,
                CloudSpacing.icon, selected)
        }
    }
    val provider = CloudProvider.from(node.provider)
    val foreign = provider != model.app.profile.provider
    val owner = if (foreign) model.fusion.peer?.owner.orEmpty() else model.app.session.accountId()
    val progress = remember(model.fusion.recentVersion, owner, node) {
        if (!node.directory && node.video && owner.isNotBlank()) model.app.playbackHistory.read(owner, node) else null
    }
    val durationLabel = remember(progress) {
        progress?.takeIf { it.durationMs > 0 }?.let { formatVideoDuration(it.durationMs) }
    }
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        val (icon, tint, background) = palette.fileBadge(node)
        Box(modifier.clip(if (grid) CloudShape.md else CloudShape.sm).background(background)
            .semantics { contentDescription = "文件类型 ${node.name}" }, contentAlignment = Alignment.Center) {
            CloudIcon(icon, tint, if (grid) CloudSpacing.tileIcon else CloudSpacing.icon, node.directory)
            val loader = if (foreign) model.fusion.loader else model.app.imageLoader
            if (loader != null && node.thumbnail.isNotBlank()) {
                val request = remember(owner, node) {
                    val key = fileCacheKey(owner, "thumbnail", node)
                    ImageRequest.Builder(model.app).data(CachedImage(node.thumbnail, key)).memoryCacheKey(key).build()
                }
                AsyncImage(request, null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (grid) {
                ProviderBadge(provider, Modifier.align(Alignment.TopStart).padding(CloudSpacing.xs))
                Box(Modifier.align(Alignment.TopEnd).padding(CloudSpacing.xs).background(palette.cardSurface.copy(.92f), CloudShape.pill)) {
                    trailing()
                }
                if (durationLabel != null) {
                    CloudPillTag(
                        durationLabel,
                        FixedColor.white,
                        FixedColor.black.copy(.72f),
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = CloudSpacing.xs, bottom = if (progress != null) CloudSpacing.sm else CloudSpacing.xs),
                    )
                }
                if (progress != null) {
                    PlaybackProgressBar(progress, Modifier.align(Alignment.BottomCenter), onMedia = true)
                }
            }
        }
    }
    val view = LocalView.current
    val anchor = remember { arrayOf(TransformOrigin.Center) }
    val press = Modifier.onGloballyPositioned {
        val center = it.boundsInWindow().center
        anchor[0] = TransformOrigin(center.x / view.width.coerceAtLeast(1), center.y / view.height.coerceAtLeast(1))
    }.fillMaxWidth().clip(shape).background(if (selected) palette.selectedSurface else palette.cardSurface)
        .then(if (grid) Modifier.border(CloudSpacing.hairline, if (selected) palette.selectedBorder else palette.cardBorder, shape) else Modifier)
        .semantics { if (selecting) { role = Role.Checkbox; this.selected = selected } }
        .pressable(longClick = { model.toggle(node) }) {
            if (selecting) model.toggle(node) else { model.fusion.mediaOrigin = anchor[0]; open(node) }
        }
    Box(press) {
        if (grid) Column(Modifier.fillMaxWidth().padding(bottom = CloudSpacing.sm)) {
            preview(Modifier.fillMaxWidth().aspectRatio(if (model.filter == 3) 1f else 1.55f))
            Text(title, Modifier.padding(horizontal = CloudSpacing.sm).padding(top = CloudSpacing.sm), style = MaterialTheme.typography.titleSmall,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(
                Modifier.fillMaxWidth().padding(start = CloudSpacing.sm, end = CloudSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (node.directory) "文件夹" else bytes(node.size), Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                if (!selecting) {
                    IconButton(
                        onClick = { model.fusion.mediaOrigin = anchor[0]; menu = true },
                        modifier = Modifier.size(CloudSpacing.xxl).semantics { contentDescription = "更多操作 ${node.name}" },
                    ) {
                        CloudIcon("more", CloudMuted, CloudSpacing.smallIcon)
                    }
                }
            }
        } else Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.row + CloudSpacing.xs)
                .padding(start = CloudSpacing.lg, end = CloudSpacing.xs, top = CloudSpacing.md, bottom = CloudSpacing.md),
                verticalAlignment = Alignment.CenterVertically) {
                preview(Modifier.size(CloudSpacing.preview))
                Column(Modifier.weight(1f).padding(start = CloudSpacing.md, end = CloudSpacing.xs), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                        ProviderBadge(provider)
                        if (durationLabel != null) {
                            CloudPillTag(durationLabel, CloudColors.primary, CloudColors.cardSurfaceMuted)
                        }
                        val meta = remember(node) { listOfNotNull(date(node.modified).ifBlank { null }, if (node.directory) null else bytes(node.size)).joinToString(" · ") }
                        Text(meta, Modifier.weight(1f), color = CloudMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    if (progress != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = CloudSpacing.thin),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            PlaybackProgressBar(progress, Modifier.weight(1f))
                            Text(
                                if (progress.completed) "已看完" else "${(progress.watchedFraction * 100).toInt()}%",
                                style = CloudBadgeStyle,
                                color = CloudBlue,
                                maxLines = 1,
                            )
                        }
                    }
                }
                trailing()
                if (!selecting) {
                    IconButton(
                        onClick = { model.fusion.mediaOrigin = anchor[0]; menu = true },
                        modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "更多操作 ${node.name}" },
                    ) {
                        CloudIcon("more", CloudMuted, CloudSpacing.inset)
                    }
                }
            }
            if (!last) CloudInsetDivider(startIndent = CloudSpacing.illustration)
        }
    }
    if (menu) FileActionsMenu(listOf(node), true, { menu = false }, { name -> menu = false; action(name, listOf(node)) },
        select = { menu = false; model.toggle(node) })
}
