package dev.jianpan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.jianpan.*
import dev.jianpan.core.*

@Composable
internal fun SearchCapsule(modifier: Modifier, onIconPosition: (Offset) -> Unit, search: () -> Unit) {
    BoxWithConstraints(modifier.heightIn(min = CloudSpacing.touch).semantics { contentDescription = "搜索文件" }
        .clip(CloudShape.pill).pressable(click = search), contentAlignment = Alignment.Center) {
        val compact = maxWidth < CloudSpacing.recent * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.preview)
            .background(if (CloudColors.isDark) CloudColors.cardSurfaceMuted else CloudColors.cardSurface, CloudShape.pill)
            .padding(horizontal = if (compact) CloudSpacing.md else CloudSpacing.lg), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
            Box(Modifier.onGloballyPositioned { coordinates ->
                onIconPosition(coordinates.positionOnScreen() + Offset(coordinates.size.width / 2f, coordinates.size.height / 2f))
            }) { CloudIcon("search", CloudMuted, CloudSpacing.icon) }
            Text(if (compact) "搜索" else "搜索网盘文件", color = CloudMuted, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun HomeScreen(
    model: CloudModel,
    listState: LazyListState,
    bind: (CloudProvider, Offset) -> Unit,
    share: () -> Unit,
    offline: (Offset) -> Unit,
    open: (Node, Offset) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val app = model.app
    val fusion = model.fusion
    val hidden = model.recentHidden
    val recent = if (hidden) emptyList() else remember(fusion.recentVersion, app.profile.id, app.session.accountId(), fusion.peer, model.hasSession) {
        fusion.recents()
    }
    val grid = model.recentGrid
    var selection by remember(recent, model.searching) { mutableStateOf(emptySet<String>()) }
    val selecting = selection.isNotEmpty()
    fun toggle(node: Node) {
        val key = node.savedKey
        selection = if (key in selection) selection - key else selection + key
    }
    BackHandler(enabled = selecting && model.page == HOME) { selection = emptySet() }
    val width = maxWidth - CloudSpacing.lg * 2
    val gap = CloudSpacing.md
    val columns = if (grid) ((width + gap) / (CloudSpacing.recent + gap)).toInt().coerceIn(2, 4) else 1
    val cellWidth = (width - gap * (columns - 1)) / columns
    val rows = remember(recent, columns) { recent.chunked(columns) }
    fun browse(origin: Offset, provider: CloudProvider? = null) {
        if (model.path != "/") model.browse("/")
        if (provider != null) fusion.chooseSource(provider)
        model.filter = 0
        model.openPage(FILES, origin)
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = LocalClearance.current),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
        item("overview", "overview") {
            Crossfade(model.restoringSession && model.account == null, animationSpec = Motion.standard(Motion.reveal), label = "overview") { loading ->
                if (loading) PageLoading(home = true)
                else Column(Modifier.padding(horizontal = CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    val drives = CloudProvider.entries.map { provider ->
                        val active = provider == app.profile.provider
                        val account = if (active) model.account else fusion.quota
                        val connected = if (active) model.hasSession else fusion.peer?.valid() == true
                        Triple(provider, account, connected)
                    }
                    val connectedDrives = drives.filter { it.third }
                    val disconnectedDrives = drives.filterNot { it.third }
                    if (connectedDrives.size == 1 && disconnectedDrives.size == 1) {
                        val (provider, account, _) = connectedDrives.first()
                        CapacityHero(provider, account, Modifier.fillMaxWidth()) { origin -> browse(origin, provider) }
                        val (other, _, _) = disconnectedDrives.first()
                        ConnectDriveBanner(other, Modifier.fillMaxWidth()) { origin -> bind(other, origin) }
                    } else {
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                            drives.forEach { (provider, account, connected) ->
                                Capacity(
                                    provider = provider,
                                    account = account,
                                    connected = connected,
                                    active = provider == app.profile.provider && connected,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                ) { origin ->
                                    if (connected) browse(origin, provider) else bind(provider, origin)
                                }
                            }
                        }
                    }
                }
            }
        }
        item("tools", "tools") {
            CloudCard(Modifier.padding(horizontal = CloudSpacing.lg).fillMaxWidth()) {
                val tools = listOf(
                    Triple("资源搜索", "web", CloudBlue to CloudColors.selectedSurface),
                    Triple("收藏", "star", CloudColors.warning to CloudColors.warningContainer),
                    Triple("打开分享", "link", CloudColors.archive to CloudColors.archiveContainer),
                    Triple("云下载", "offline", CloudColors.pan115 to CloudColors.pan115Container),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.xs, vertical = CloudSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tools.forEach { (title, icon, colors) ->
                        Column(
                            Modifier.weight(1f).clip(CloudShape.md).launchFromCenter { origin ->
                                when (icon) {
                                    "web" -> model.openPage(RESOURCES, origin)
                                    "star" -> model.openPage(FAVORITES, origin)
                                    "offline" -> offline(origin)
                                    else -> share()
                                }
                            }.padding(vertical = CloudSpacing.sm),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                        ) {
                            CloudIconBadge(
                                icon = icon,
                                tint = colors.first,
                                containerColor = colors.second,
                                boxSize = CloudSpacing.tileIcon,
                                iconSize = CloudSpacing.inset,
                                shape = CloudShape.md,
                            )
                            Text(
                                title,
                                style = MaterialTheme.typography.labelMedium,
                                color = CloudColors.primary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        stickyHeader("recent-header", "heading") {
            Column(Modifier.fillMaxWidth().background(CloudBg)) {
                Row(Modifier.fillMaxWidth().padding(start = CloudSpacing.inset, end = CloudSpacing.md),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (selecting) "已选 ${selection.size} 项" else "最近访问", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (selecting) {
                        IconAction("close", "取消选择访问记录") { selection = emptySet() }
                        IconButton({
                            fusion.forgetRecents(selection)
                            selection = emptySet()
                        }, Modifier.semantics { contentDescription = "删除选中的访问记录" }) {
                            CloudIcon("delete", CloudRed, CloudSpacing.icon)
                        }
                    }
                    IconButton(model::toggleRecentVisibility, Modifier.semantics { contentDescription = if (hidden) "显示最近访问" else "隐藏最近访问" }) {
                        CloudIcon(if (hidden) "hidden" else "visible", if (hidden) CloudBlue else CloudMuted, CloudSpacing.icon)
                    }
                    IconButton(model::toggleRecentGrid, Modifier.semantics { contentDescription = if (grid) "最近访问切换为列表" else "最近访问切换为网格" }) {
                        CloudIcon(if (grid) "list" else "grid", if (grid) CloudBlue else CloudMuted, CloudSpacing.icon)
                    }
                }
                HorizontalDivider(thickness = CloudSpacing.hairline, color = CloudColors.divider)
            }
        }
        if (hidden) return@LazyColumn
        if (recent.isEmpty()) {
            item("recent-empty", "empty") {
                CloudCard(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg)) {
                    Column(Modifier.fillMaxWidth().padding(CloudSpacing.md), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                        Box(Modifier.size(CloudSpacing.heroImage, CloudSpacing.row), contentAlignment = Alignment.Center) {
                            Box(Modifier.offset(x = -CloudSpacing.control).rotate(-12f)) { CloudIcon("folder", CloudColors.selectedSurface, CloudSpacing.illustration, true) }
                            Box(Modifier.offset(x = CloudSpacing.insetSmall, y = CloudSpacing.tiny).rotate(8f)) { CloudIcon("folder", CloudColors.baidu.copy(.8f), CloudSpacing.artwork, true) }
                            Box(Modifier.align(Alignment.BottomEnd).background(CloudColors.cardSurface, CloudShape.pill).padding(CloudSpacing.stroke)) {
                                CloudIcon("resume", CloudBlue, CloudSpacing.emphasis)
                            }
                        }
                        Text("还没有访问记录", style = MaterialTheme.typography.titleSmall)
                        Text("打开的视频、音频、图片和文本会显示在这里", color = CloudMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        Row(Modifier.heightIn(min = CloudSpacing.touch).clip(CloudShape.pill).launchFromCenter { browse(it) }
                            .padding(horizontal = CloudSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                            Text("浏览文件", color = CloudBlue, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.width(CloudSpacing.xs))
                            CloudIcon("forward", CloudBlue, CloudSpacing.smallIcon)
                        }
                    }
                }
            }
        } else items(rows, key = { it.first().identity }, contentType = { if (grid) "recent-grid" else "recent-list" }) { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
                row.forEach { node ->
                    key(node.identity) {
                        val checked = node.savedKey in selection
                        val cell = Modifier.width(cellWidth).fillMaxHeight().semantics { if (selecting) selected = checked }
                        SavedFile(model, node, grid, cell, open = { file, origin ->
                            if (selecting) toggle(file) else open(file, origin)
                        }, selected = checked, longClick = { toggle(node) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun FavoritesScreen(model: CloudModel, open: (Node, Offset) -> Unit) {
    val favorites = rememberFavorites(model)
    if (favorites.isEmpty()) {
        EmptyContent("还没有收藏", "点击文件或文件夹右侧的星标，收藏到本机。", "浏览文件") { model.openPage(FILES) }
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(CloudSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
        items(favorites, key = { it.savedKey }) { node ->
            SavedFile(model, node, false, Modifier.fillMaxWidth(), open) { FavoriteButton(model, node, true) }
        }
    }
}

@Composable
private fun SavedFile(model: CloudModel, node: Node, grid: Boolean, modifier: Modifier, open: (Node, Offset) -> Unit,
    selected: Boolean = false, longClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val app = model.app
    val foreign = node.provider != app.profile.provider.id
    val owner = if (!foreign) app.session.accountId() else model.fusion.peer?.owner.orEmpty()
    val progress = remember(owner, node, model.fusion.recentVersion) {
        if (!node.directory && node.video && owner.isNotBlank()) app.playbackHistory.read(owner, node) else null
    }
    val caption = when {
        progress?.completed == true -> "已看完"
        progress != null -> "继续播放 · ${(progress.watchedFraction * 100).toInt()}%"
        node.directory -> "文件夹"
        else -> bytes(node.size)
    }
    val durationLabel = remember(progress) {
        progress?.takeIf { it.durationMs > 0 }?.let { formatVideoDuration(it.durationMs) }
    }
    val (icon, tint, background) = CloudColors.fileBadge(node)
    val provider = CloudProvider.from(node.provider)
    val host = LocalView.current
    val loader = if (foreign) model.fusion.loader else app.imageLoader
    val thumbnail: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(boxModifier.clip(if (grid) CloudShape.md else CloudShape.sm).background(background), contentAlignment = Alignment.Center) {
            CloudIcon(icon, tint, if (grid) CloudSpacing.tileIcon else CloudSpacing.icon, node.directory)
            if (loader != null && node.thumbnail.isNotBlank()) {
                val request = remember(owner, node) {
                    val key = fileCacheKey(owner, "thumbnail", node)
                    ImageRequest.Builder(app).data(CachedImage(node.thumbnail, key)).memoryCacheKey(key).build()
                }
                AsyncImage(request, null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (grid) {
                ProviderBadge(provider, Modifier.align(Alignment.TopStart).padding(CloudSpacing.xs))
                if (selected) Box(Modifier.align(Alignment.TopEnd).padding(CloudSpacing.xs)
                    .background(CloudColors.cardSurface.copy(.92f), CloudShape.pill).padding(CloudSpacing.tiny)) {
                    CloudIcon("select", CloudBlue, CloudSpacing.smallIcon, true)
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
    CloudCard(modifier.clip(CloudShape.lg).launchFromCenter(longClick) { origin ->
        val location = IntArray(2)
        host.getLocationOnScreen(location)
        model.fusion.mediaOrigin = TransformOrigin((origin.x - location[0]) / host.width.coerceAtLeast(1),
            (origin.y - location[1]) / host.height.coerceAtLeast(1))
        open(node, origin)
    }, selected = selected) {
        Box(Modifier.fillMaxWidth()) {
            if (grid) {
                Column(Modifier.fillMaxWidth().padding(bottom = CloudSpacing.md)) {
                    thumbnail(Modifier.fillMaxWidth().aspectRatio(1.55f))
                    Text(
                        node.name,
                        Modifier.padding(horizontal = CloudSpacing.sm).padding(top = CloudSpacing.sm),
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        caption,
                        Modifier.padding(horizontal = CloudSpacing.sm).padding(top = CloudSpacing.xs),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (progress == null) CloudMuted else CloudBlue,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(start = CloudSpacing.md, end = if (trailing == null) CloudSpacing.md else CloudSpacing.sm)
                    .padding(vertical = CloudSpacing.md),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                    thumbnail(Modifier.size(CloudSpacing.preview))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                        Text(node.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.compact)) {
                            ProviderBadge(provider)
                            if (durationLabel != null) {
                                CloudPillTag(durationLabel, CloudColors.primary, CloudColors.cardSurfaceMuted)
                            }
                            Text(caption, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (progress == null) CloudMuted else CloudBlue,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (progress != null) {
                            PlaybackProgressBar(progress, Modifier.fillMaxWidth().padding(top = CloudSpacing.thin))
                        }
                    }
                    trailing?.invoke()
                    if (selected) CloudIcon("select", CloudBlue, CloudSpacing.icon, true)
                }
            }
        }
    }
}

@Composable
private fun CapacityHero(provider: CloudProvider, account: Account?, modifier: Modifier, click: (Offset) -> Unit) {
    val baidu = provider == CloudProvider.BAIDU
    val color = if (baidu) CloudColors.baidu else CloudColors.pan115
    val start = if (baidu) CloudColors.heroBaiduStart else CloudColors.hero115Start
    val fraction = if (account != null && account.total > 0) (account.used.toFloat() / account.total).coerceIn(0f, 1f) else 0f
    CloudCard(modifier.clip(CloudShape.lg).launchFromCenter(open = click)) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(start, CloudColors.cardSurface)))
                .padding(CloudSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                ProviderIcon(provider, CloudSpacing.xxl, null)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                        Text(account?.name?.ifBlank { provider.label } ?: provider.label,
                            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if ((account?.vip ?: 0) > 0) CloudPillTag("会员", color, if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container)
                    }
                    Text(provider.label, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                }
                Row(
                    Modifier.background(if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container, CloudShape.pill)
                        .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.compact),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                ) {
                    Text("浏览", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
                    CloudIcon("forward", color, CloudSpacing.control)
                }
            }
            if (account != null) {
                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bytes(account.used), style = MaterialTheme.typography.headlineSmall)
                        val summary = if (account.total > 0) {
                            val remain = (account.total - account.used).coerceAtLeast(0L)
                            "可用 ${bytes(remain)} · 共 ${bytes(account.total)}"
                        } else "总容量未知"
                        Text(summary, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                    }
                    if (account.total > 0) SmoothProgress(fraction, color = if (fraction >= .9f) CloudColors.warning else color)
                }
            } else {
                Text("暂未获取容量 · 点击浏览文件", style = MaterialTheme.typography.bodySmall, color = CloudMuted)
            }
        }
    }
}

@Composable
private fun ConnectDriveBanner(provider: CloudProvider, modifier: Modifier, click: (Offset) -> Unit) {
    val baidu = provider == CloudProvider.BAIDU
    val color = if (baidu) CloudColors.baidu else CloudColors.pan115
    val tint = if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container
    CloudCard(modifier.clip(CloudShape.lg).launchFromCenter(open = click)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            ProviderIcon(provider, CloudSpacing.xl, null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
                Text("绑定${provider.label}", style = MaterialTheme.typography.titleSmall)
                Text("双网盘聚合浏览与搜索", style = MaterialTheme.typography.bodySmall, color = CloudMuted)
            }
            Row(
                Modifier.background(tint, CloudShape.pill).padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.compact),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
            ) {
                CloudIcon("add", color, CloudSpacing.control)
                Text("绑定", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Capacity(
    provider: CloudProvider,
    account: Account?,
    connected: Boolean,
    active: Boolean,
    modifier: Modifier,
    click: (Offset) -> Unit,
) {
    val baidu = provider == CloudProvider.BAIDU
    val color = if (baidu) CloudColors.baidu else CloudColors.pan115
    val tint = if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container
    val start = if (baidu) CloudColors.heroBaiduStart else CloudColors.hero115Start
    val compact = LocalDensity.current.fontScale > 1.15f
    CloudCard(
        modifier.clip(CloudShape.lg).launchFromCenter(open = click),
        borderColor = if (active) color.copy(alpha = 0.28f) else CloudColors.cardBorder,
    ) {
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(if (connected) start else CloudColors.cardSurface, CloudColors.cardSurface)))
                .padding(if (compact) CloudSpacing.md else CloudSpacing.lg),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    ProviderIcon(provider, CloudSpacing.xl, null)
                    Column(Modifier.weight(1f)) {
                        Text(provider.label, style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (account != null && account.name.isNotBlank()) {
                            Text(account.name, style = MaterialTheme.typography.labelSmall, color = CloudMuted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(CloudSpacing.md))
            if (account != null) {
                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    val fraction = if (account.total > 0) account.used.toFloat() / account.total else 0f
                    Text(bytes(account.used), style = MaterialTheme.typography.titleLarge)
                    SmoothProgress(fraction, color = if (fraction >= .9f) CloudColors.warning else color)
                    Text(if (account.total > 0) "共 ${bytes(account.total)} · ${(fraction * 100).toInt()}%" else "总容量未知",
                        style = MaterialTheme.typography.bodySmall, color = CloudMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    Text(if (connected) "暂未获取容量" else "登录后查看容量", style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                    Row(Modifier.fillMaxWidth().background(tint, CloudShape.sm).padding(vertical = CloudSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs, Alignment.CenterHorizontally)) {
                        CloudIcon(if (connected) "folder" else "add", color, CloudSpacing.smallIcon)
                        Text(if (connected) "浏览文件" else "绑定账号", style = MaterialTheme.typography.labelMedium, color = color)
                    }
                }
            }
        }
    }
}
