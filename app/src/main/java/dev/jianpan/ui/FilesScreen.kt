package dev.jianpan.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.jianpan.CloudBadgeStyle
import dev.jianpan.CloudBg
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudChip
import dev.jianpan.CloudColors
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudFileLoadingStatus
import dev.jianpan.CloudIcon
import dev.jianpan.CloudIconBadge
import dev.jianpan.CloudInsetDivider
import dev.jianpan.CloudMenuBack
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuLink
import dev.jianpan.CloudMenuNote
import dev.jianpan.CloudMuted
import dev.jianpan.CloudPillTag
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRefresh
import dev.jianpan.CloudShape
import dev.jianpan.CloudSheet
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudType
import dev.jianpan.EmptyContent
import dev.jianpan.FileActionsMenu
import dev.jianpan.FixedColor
import dev.jianpan.LocalClearance
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalReduceMotion
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.LocalWide
import dev.jianpan.Motion
import dev.jianpan.PageFooter
import dev.jianpan.PageLoading
import dev.jianpan.ProviderBadge
import dev.jianpan.PulseDots
import dev.jianpan.SmoothProgress
import dev.jianpan.SortSwitch
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.rememberMiuixBackdrop
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import dev.jianpan.core.PlaybackProgress
import dev.jianpan.core.bytes
import dev.jianpan.core.date
import dev.jianpan.fileBadge
import dev.jianpan.pressable
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbBarDefaults
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingActionButton
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun IconAction(icon: String, label: String, click: () -> Unit) {
    IconButton(
        onClick = click,
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        CloudIcon(icon, CloudColors.primary, CloudSpacing.icon)
    }
}

@Composable
internal fun FavoriteButton(model: CloudModel, node: Node, favorite: Boolean) {
    val label = if (favorite) "取消收藏" else "收藏"
    IconButton(
        onClick = { model.fusion.toggleFavorite(node) },
        minWidth = CloudSpacing.handle,
        minHeight = CloudSpacing.handle,
        modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "$label ${node.name}" },
    ) {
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
    val parts = remember(path) { path.split('/').filter { it.isNotBlank() } }
    val names = remember(display) { display.split('/').filter { it.isNotBlank() } }
    val items = remember(parts, names) {
        buildList {
            add(BreadcrumbItem(path = "/", text = "根目录"))
            parts.forEachIndexed { index, segment ->
                add(BreadcrumbItem(path = segment, text = names.getOrNull(index) ?: segment))
            }
        }
    }
    BreadcrumbBar(
        items = items,
        onItemClick = { index ->
            if (index < parts.size) {
                navigate(parts.take(index).joinToString("/", "/"))
            }
        },
        highlightIndex = items.lastIndex,
        insideMargin = PaddingValues(horizontal = CloudSpacing.none, vertical = CloudSpacing.xs),
        colors = BreadcrumbBarDefaults.breadcrumbBarColors(
            color = CloudMuted,
            highlightColor = CloudBlue,
            separatorColor = CloudColors.tertiary,
            backgroundColor = CloudColors.cardSurfaceMuted,
            highlightBackgroundColor = CloudColors.selectedSurface,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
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
        Box(
            Modifier.heightIn(min = CloudSpacing.handle)
                .semantics {
                    contentDescription = "选择网盘"
                    stateDescription = source?.label ?: "全部网盘"
                    role = Role.DropdownList
                }
                .clip(CloudShape.pill)
                .pressable { expanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.squircleSurface(background, CloudRadius.pill)
                    .heightIn(min = CloudSpacing.xxl)
                    .padding(start = CloudSpacing.md, end = CloudSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = CloudType.labelMedium, color = tint, maxLines = 1)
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
internal fun BrowserFilters(model: CloudModel, searchInput: String? = null) {
    val search = searchInput != null
    var menu by remember { mutableStateOf(false) }
    var types by remember { mutableStateOf(false) }
    val filters = listOf("全部", "视频", "音频", "图片", "其他", "文档")
    Row(
        Modifier.fillMaxWidth().padding(vertical = CloudSpacing.stroke),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
    ) {
        when {
            !search && model.path != "/" -> ProviderBadge(model.app.profile.provider)
            !search -> DriveDropdown(model.fusion.source) { provider ->
                model.fusion.chooseSource(provider)
                model.selected = emptySet()
            }
            model.searchScope == SearchScope.DRIVE -> DriveDropdown(model.searchSource) { provider ->
                val scope = if (provider == null) SearchScope.ALL else SearchScope.DRIVE
                model.changeSearchScope(scope, searchInput, provider)
            }
            model.searchScope == SearchScope.FOLDER -> ProviderBadge(model.currentDrive)
        }
        Spacer(Modifier.width(CloudSpacing.xs))
        if (!search) {
            Box(Modifier.weight(1f)) {
                Breadcrumb(model.path, model.api.displayPath(model.path)) { model.browse(it) }
            }
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                if (model.searchScope == SearchScope.FOLDER) {
                    Text(
                        if (model.currentFolder == "/") "根目录" else model.api.displayPath(model.currentFolder).substringAfterLast('/'),
                        modifier = Modifier.weight(1f, fill = false),
                        style = CloudType.bodySmall,
                        color = CloudMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (model.query.isNotBlank()) {
                    Text(
                        "${model.sortedFiles(true).size} 项",
                        style = CloudType.bodySmall,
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
                holdDownState = menu,
                minWidth = CloudSpacing.handle,
                minHeight = CloudSpacing.handle,
                modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "排序与筛选" },
            ) {
                CloudIcon("sort", if (model.filter != 0) CloudBlue else CloudColors.primary, CloudSpacing.icon)
            }
            SortFilterMenu(model, search, filters, menu, types, { types = it }) { menu = false }
        }
        IconButton(
            onClick = model::toggleGrid,
            minWidth = CloudSpacing.handle,
            minHeight = CloudSpacing.handle,
            modifier = Modifier.size(CloudSpacing.handle).semantics {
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
    CloudDropdownMenu(expanded, dismiss, pageKey = types, alignment = PopupPositionProvider.Align.End) {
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
internal fun FilesScreen(
    model: CloudModel,
    bind: (CloudProvider) -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
    create: (String, CloudProvider) -> Unit,
) {
    val selecting = model.selected.isNotEmpty()
    var menu by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    val angle by animateFloatAsState(if (menu) 45f else 0f, Motion.standard(Motion.fast), label = "fab")
    val topPadding = LocalTopBarPadding.current
    val fabBackdrop = rememberMiuixBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .then(if (fabBackdrop != null) Modifier.layerBackdrop(fabBackdrop) else Modifier)
                .background(CloudBg),
        ) {
            BrowserContent(model, false, bind, open, action, topPadding) { menu = true }
        }
        AnimatedVisibility(
            visible = !selecting,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = CloudSpacing.inset, bottom = LocalClearance.current),
            enter = scaleIn(Motion.snappy()) + fadeIn(Motion.standard()),
            exit = scaleOut(Motion.standard(Motion.fast)) + fadeOut(Motion.standard(Motion.fast)),
        ) {
            GlassFloatingActionButton(
                onClick = { menu = !menu },
                backdrop = fabBackdrop,
                size = CloudSpacing.fab,
                modifier = Modifier.semantics { contentDescription = "更多操作" },
            ) {
                Box(Modifier.rotate(angle)) { CloudIcon("add", FixedColor.white, CloudSpacing.largeIcon) }
            }
        }
    }
    if (menu) CloudSheet({ menu = false; pick = null }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.xs).padding(bottom = CloudSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            val target = if (model.path == "/") model.fusion.source else model.app.profile.provider
            if (pick == null) {
                Text("添加到网盘", style = CloudType.titleLarge, color = CloudColors.primary)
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
                            CloudCard(
                                cornerRadius = CloudRadius.lg,
                                containerColor = CloudColors.cardSurfaceMuted,
                                pressFeedback = PressFeedbackType.Sink,
                                onClick = {
                                    if (target == null && id in listOf("mkdir", "upload")) pick = id
                                    else {
                                        menu = false
                                        create(id, if (id == "offline") CloudProvider.CLOUD115 else target ?: model.app.profile.provider)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(Modifier.padding(CloudSpacing.md), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                                    CloudIconBadge(icon, tint, bg, boxSize = CloudSpacing.tileIcon, iconSize = CloudSpacing.inset, cornerRadius = CloudRadius.md)
                                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                                        Text(label, style = CloudType.titleSmall, color = CloudColors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(subtitle, style = CloudType.labelSmall, color = CloudMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    IconAction("back", "返回") { pick = null }
                    Text("选择目标网盘", style = CloudType.titleLarge, color = CloudColors.primary)
                }
                CloudProvider.entries.forEach { provider ->
                    CloudCard(
                        cornerRadius = CloudRadius.md,
                        containerColor = CloudColors.cardSurfaceMuted,
                        pressFeedback = PressFeedbackType.Sink,
                        onClick = {
                            val operation = pick ?: return@CloudCard
                            pick = null
                            menu = false
                            create(operation, provider)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(CloudSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                        ) {
                            ProviderIcon(provider, CloudSpacing.xl, null)
                            Text(provider.label, Modifier.weight(1f), style = CloudType.titleSmall, color = CloudColors.primary)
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
internal fun BrowserContent(
    model: CloudModel,
    search: Boolean,
    bind: (CloudProvider) -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
    inset: Dp = CloudSpacing.none,
    clearSearch: () -> Unit = {},
    add: () -> Unit = {},
) {
    val fusion = model.fusion
    val source = if (search) model.searchSource else if (model.path != "/") model.app.profile.provider else fusion.source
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
    val scrollBehavior = if (search) null else LocalPageScrollBehavior.current
    Box(Modifier.fillMaxSize().imePadding()) {
        AnimatedContent(
            frame,
            contentKey = { it.path },
            transitionSpec = {
                val direction = if (targetState.path.length > initialState.path.length) 1 else -1
                (slideInHorizontally(Motion.standard(Motion.directory)) { direction * distance } + fadeIn(Motion.standard(Motion.directory))) togetherWith
                    (slideOutHorizontally(Motion.standard(Motion.directory)) { -direction * distance } + fadeOut(Motion.standard(Motion.directory)))
            },
            label = "directory",
        ) { current ->
            val files = current.files
            Crossfade(current.loading && files.isEmpty(), animationSpec = Motion.standard(Motion.reveal), label = "loading") { waiting ->
                if (waiting) {
                    Box(Modifier.padding(top = inset, bottom = LocalClearance.current)) { PageLoading() }
                } else if (files.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize()
                            .padding(top = inset, bottom = LocalClearance.current)
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            !signed -> EmptyContent("连接网盘", "登录后即可浏览和搜索文件", "登录${(source ?: model.app.profile.provider).label}") { bind(source ?: model.app.profile.provider) }
                            failure.isNotEmpty() -> EmptyContent("暂时无法读取", failure, "重试", model::refresh)
                            model.filter != 0 -> EmptyContent("没有匹配的文件", "试试其他文件类型", "清除筛选") { model.filter = 0 }
                            search -> EmptyContent("没有匹配的文件", "试试其他关键词或网盘", "清空关键词", clearSearch)
                            else -> EmptyContent("文件夹为空", "可上传文件或新建文件夹", "添加文件", add)
                        }
                    }
                } else {
                    CloudRefresh(pulled, { pulled = true; model.refresh() }, inset) {
                        Crossfade(model.grid, animationSpec = Motion.standard(), label = "view") { grid ->
                            if (grid) {
                                val columns = if (LocalWide.current) GridCells.Adaptive(CloudSpacing.gridCell) else GridCells.Fixed(if (model.filter == 3) 3 else 2)
                                LazyVerticalGrid(
                                    columns = columns,
                                    modifier = Modifier.fillMaxSize().cloudScrollPhysics(scrollBehavior),
                                    overscrollEffect = null,
                                    contentPadding = padding,
                                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                                ) {
                                    items(files, key = { it.identity }, contentType = { "cover" }) { node ->
                                        FileItem(model, node, true, false, false, node.savedKey in starred, open, action)
                                    }
                                    item(key = "footer", contentType = "footer", span = { GridItemSpan(maxLineSpan) }) {
                                        PageFooter(current.loading, failure.isNotEmpty(), model::refresh)
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize().cloudScrollPhysics(scrollBehavior),
                                    state = current.list,
                                    overscrollEffect = null,
                                    contentPadding = padding,
                                ) {
                                    itemsIndexed(files, key = { _, node -> node.identity }, contentType = { _, node -> if (node.directory) "folder" else "file" }) { index, node ->
                                        FileItem(model, node, false, index == 0, index == files.lastIndex, node.savedKey in starred, open, action)
                                    }
                                    item(key = "footer", contentType = "footer") {
                                        PageFooter(current.loading, failure.isNotEmpty(), model::refresh)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        model.fileOperationLabel?.let {
            CloudFileLoadingStatus(it, Modifier.align(Alignment.TopCenter).padding(top = inset + CloudSpacing.sm)) { PulseDots() }
        }
    }
}

@Composable
private fun FileItem(
    model: CloudModel,
    node: Node,
    grid: Boolean,
    first: Boolean,
    last: Boolean,
    favorite: Boolean,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
) {
    val selected = model.selectionKey(node) in model.selected
    val selecting = model.selected.isNotEmpty()
    var menu by remember(node.identity) { mutableStateOf(false) }
    val palette = CloudColors
    val topRadius = if (grid) CloudRadius.md else if (first) CloudRadius.lg else 0.dp
    val bottomRadius = if (grid) CloudRadius.md else if (last) CloudRadius.lg else 0.dp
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
            CloudIcon(
                if (selected) "select" else "selectoff",
                if (selected) CloudBlue else CloudColors.tertiary,
                CloudSpacing.icon,
                selected,
            )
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
        Box(
            modifier
                .squircleSurface(background, if (grid) CloudRadius.md else CloudRadius.sm)
                .semantics { contentDescription = "文件类型 ${node.name}" },
            contentAlignment = Alignment.Center,
        ) {
            CloudIcon(icon, tint, if (grid) CloudSpacing.tileIcon else CloudSpacing.icon, node.directory)
            val loader = if (foreign) model.fusion.loader else model.app.imageLoader
            if (loader != null && node.thumbnail.isNotBlank()) {
                val request = remember(owner, node) { model.app.thumbnailRequest(owner, node) }
                AsyncImage(request, null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (grid) {
                ProviderBadge(provider, Modifier.align(Alignment.TopStart).padding(CloudSpacing.xs))
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .padding(CloudSpacing.xs)
                        .squircleSurface(palette.cardSurface.copy(.92f), CloudRadius.pill),
                ) {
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
    val itemBg = if (selected) palette.selectedSurface else palette.cardSurface
    val surfaceModifier = if (topRadius == 0.dp && bottomRadius == 0.dp) {
        Modifier.background(itemBg)
    } else {
        Modifier.squircleSurface(itemBg, topRadius, topRadius, bottomRadius, bottomRadius)
            .then(
                if (grid) Modifier.squircleBorder(
                    if (selected) CloudSpacing.outline else CloudSpacing.hairline,
                    if (selected) palette.selectedBorder else palette.cardBorder,
                    CloudRadius.md,
                ) else Modifier,
            )
    }
    val press = Modifier
        .onGloballyPositioned {
            val center = it.boundsInWindow().center
            anchor[0] = TransformOrigin(center.x / view.width.coerceAtLeast(1), center.y / view.height.coerceAtLeast(1))
        }
        .fillMaxWidth()
        .then(surfaceModifier)
        .semantics { if (selecting) { role = Role.Checkbox; this.selected = selected } }
        .pressable(longClick = { model.toggle(node) }) {
            if (selecting) model.toggle(node) else { model.fusion.mediaOrigin = anchor[0]; open(node) }
        }
    Box(press) {
        if (grid) {
            Column(Modifier.fillMaxWidth().padding(bottom = CloudSpacing.sm)) {
                preview(Modifier.fillMaxWidth().aspectRatio(if (model.filter == 3) 1f else 1.55f))
                Text(
                    title,
                    Modifier.padding(horizontal = CloudSpacing.sm).padding(top = CloudSpacing.sm),
                    style = CloudType.titleSmall,
                    color = palette.primary,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = CloudSpacing.sm, end = CloudSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (node.directory) "文件夹" else bytes(node.size),
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = CloudType.bodySmall,
                        color = CloudMuted,
                    )
                    if (!selecting) {
                        IconButton(
                            onClick = { model.fusion.mediaOrigin = anchor[0]; menu = true },
                            minWidth = CloudSpacing.xxl,
                            minHeight = CloudSpacing.xxl,
                            modifier = Modifier.size(CloudSpacing.xxl).semantics { contentDescription = "更多操作 ${node.name}" },
                        ) {
                            CloudIcon("more", CloudMuted, CloudSpacing.smallIcon)
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = CloudSpacing.row + CloudSpacing.xs)
                        .padding(start = CloudSpacing.lg, end = CloudSpacing.xs, top = CloudSpacing.md, bottom = CloudSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    preview(Modifier.size(CloudSpacing.preview))
                    Column(
                        Modifier.weight(1f).padding(start = CloudSpacing.md, end = CloudSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                    ) {
                        Text(
                            title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = CloudType.titleSmall,
                            color = palette.primary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                        ) {
                            ProviderBadge(provider)
                            if (durationLabel != null) {
                                CloudPillTag(durationLabel, CloudColors.primary, CloudColors.cardSurfaceMuted)
                            }
                            val meta = remember(node) {
                                listOfNotNull(date(node.modified).ifBlank { null }, if (node.directory) null else bytes(node.size)).joinToString(" · ")
                            }
                            Text(
                                meta,
                                Modifier.weight(1f),
                                color = CloudMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = CloudType.bodySmall,
                            )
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
                            minWidth = CloudSpacing.handle,
                            minHeight = CloudSpacing.handle,
                            modifier = Modifier.size(CloudSpacing.handle).semantics { contentDescription = "更多操作 ${node.name}" },
                        ) {
                            CloudIcon("more", CloudMuted, CloudSpacing.inset)
                        }
                    }
                }
                if (!last) CloudInsetDivider(startIndent = CloudSpacing.illustration)
            }
        }
    }
    if (menu) {
        FileActionsMenu(
            nodes = listOf(node),
            expanded = true,
            close = { menu = false },
            action = { name -> menu = false; action(name, listOf(node)) },
            select = { menu = false; model.toggle(node) },
        )
    }
}
