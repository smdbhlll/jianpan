package dev.jianpan.ui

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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
internal fun HomeScreen(model: CloudModel, listState: LazyListState, bind: (CloudProvider, Offset) -> Unit, offline: (Offset) -> Unit,
    share: (Offset) -> Unit, open: (Node, Offset) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val app = model.app
    val fusion = model.fusion
    val hidden = model.recentHidden
    val recent = if (hidden) emptyList() else remember(fusion.recentVersion, app.profile.id, fusion.peer, model.hasSession) {
        fusion.recents()
    }
    val grid = model.recentGrid
    val width = maxWidth - CloudSpacing.lg * 2
    val gap = CloudSpacing.md
    val columns = if (grid) ((width + gap) / (CloudSpacing.recent + gap)).toInt().coerceIn(2, 4) else 1
    val cellWidth = (width - gap * (columns - 1)) / columns
    val rows = remember(recent, columns) { recent.chunked(columns) }
    fun browse(origin: Offset, provider: CloudProvider? = null, filter: Int = 0) {
        if (model.path != "/") model.browse("/")
        if (provider != null) fusion.chooseSource(provider)
        model.filter = filter
        model.openPage(FILES, origin)
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = LocalClearance.current),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
        item("overview", "overview") {
            Crossfade(model.restoringSession && model.account == null, animationSpec = Motion.standard(Motion.reveal), label = "overview") { loading ->
                if (loading) FileSkeleton(home = true)
                else Column(Modifier.padding(horizontal = CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                        CloudProvider.entries.forEach { provider ->
                            val active = provider == app.profile.provider
                            val account = if (active) model.account else fusion.quota
                            val connected = if (active) model.hasSession else fusion.peer?.valid() == true
                            Capacity(provider, account, connected, Modifier.weight(1f).fillMaxHeight()) { origin ->
                                if (connected) browse(origin, provider) else bind(provider, origin)
                            }
                        }
                    }
                    CloudCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = CloudSpacing.xs, vertical = CloudSpacing.lg)) {
                            val colors = CloudColors
                            val shortcuts = listOf(
                                Triple("video", "视频", colors.video to colors.videoContainer),
                                Triple("image", "图片", colors.image to colors.imageContainer),
                                Triple("document", "文档", colors.document to colors.documentContainer),
                                Triple("audio", "音频", colors.audio to colors.audioContainer),
                                Triple("offline", "离线", colors.pan115 to colors.pan115Container),
                            )
                            shortcuts.forEachIndexed { index, (icon, title, tint) ->
                                Column(Modifier.weight(1f).clip(CloudShape.md).launchFromCenter { origin ->
                                    if (index == 4) offline(origin) else browse(origin, filter = listOf(1, 3, 5, 2)[index])
                                }, horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                                    CloudIconBadge(icon, tint.first, tint.second, shape = CloudShape.md, iconSize = CloudSpacing.xl)
                                    Text(title, style = MaterialTheme.typography.bodySmall, color = colors.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
        item("tools", "tools") {
            CloudCard(Modifier.padding(horizontal = CloudSpacing.lg).fillMaxWidth()) {
                Row(Modifier.padding(CloudSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    listOf("资源搜索" to "web", "打开分享" to "link").forEachIndexed { index, (title, icon) ->
                        Row(Modifier.weight(1f).heightIn(min = CloudSpacing.touch).clip(CloudShape.md).launchFromCenter { origin ->
                            if (index == 0) model.openPage(RESOURCES, origin) else share(origin)
                        }, verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.CenterHorizontally)) {
                            CloudIcon(icon, if (index == 0) CloudBlue else CloudColors.archive, CloudSpacing.icon)
                            Text(title, style = MaterialTheme.typography.titleSmall)
                        }
                        if (index == 0) VerticalDivider(Modifier.height(CloudSpacing.xl), thickness = CloudSpacing.hairline, color = CloudColors.divider)
                    }
                }
            }
        }
        item("recent-header", "heading") {
            Row(Modifier.fillMaxWidth().padding(start = CloudSpacing.inset, end = CloudSpacing.lg),
                verticalAlignment = Alignment.CenterVertically) {
                Text("最近访问", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconAction(if (hidden) "hidden" else "visible", if (hidden) "显示最近访问" else "隐藏最近访问", model::toggleRecentVisibility)
                IconAction(if (grid) "list" else "grid", if (grid) "最近访问切换为列表" else "最近访问切换为网格", model::toggleRecentGrid)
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
                        Text("打开的文件和续播进度会显示在这里", color = CloudMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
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
                        RecentFile(model, node, grid, Modifier.width(cellWidth).fillMaxHeight(), open)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentFile(model: CloudModel, node: Node, grid: Boolean, modifier: Modifier, open: (Node, Offset) -> Unit) {
    val app = model.app
    val owner = if (node.provider == app.profile.provider.id) app.session.accountId() else model.fusion.peer?.owner.orEmpty()
    val progress = remember(owner, node, model.fusion.recentVersion) {
        if (node.video && owner.isNotBlank()) app.playbackHistory.read(owner, node) else null
    }
    val caption = when {
        progress?.completed == true -> "已看完"
        progress != null -> "继续播放 · ${(progress.watchedFraction * 100).toInt()}%"
        node.directory -> "文件夹"
        else -> bytes(node.size)
    }
    val (icon, tint, background) = CloudColors.fileBadge(node)
    val provider = CloudProvider.from(node.provider)
    val host = LocalView.current
    CloudCard(modifier.clip(CloudShape.lg).launchFromCenter { origin ->
        val location = IntArray(2)
        host.getLocationOnScreen(location)
        model.fusion.mediaOrigin = TransformOrigin((origin.x - location[0]) / host.width.coerceAtLeast(1),
            (origin.y - location[1]) / host.height.coerceAtLeast(1))
        open(node, origin)
    }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.md, vertical = if (grid) CloudSpacing.lg else CloudSpacing.insetSmall),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            if (!grid) CloudIconBadge(icon, tint, background)
            Column(Modifier.weight(1f), horizontalAlignment = if (grid) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(if (grid) CloudSpacing.sm else CloudSpacing.xs)) {
                if (grid) CloudIconBadge(icon, tint, background)
                Text(node.name, maxLines = if (grid) 2 else 1, overflow = TextOverflow.Ellipsis,
                    textAlign = if (grid) TextAlign.Center else TextAlign.Start, style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.compact)) {
                    ProviderBadge(provider)
                    Text(caption, style = MaterialTheme.typography.bodySmall, color = if (progress == null) CloudMuted else CloudBlue,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (progress != null) SmoothProgress(progress.watchedFraction)
            }
            if (!grid) CloudIcon("chevron", CloudColors.tertiary, CloudSpacing.smallIcon)
        }
    }
}

@Composable
private fun Capacity(provider: CloudProvider, account: Account?, connected: Boolean, modifier: Modifier, click: (Offset) -> Unit) {
    val color = if (provider == CloudProvider.BAIDU) CloudColors.baidu else CloudColors.pan115
    val tint = if (provider == CloudProvider.BAIDU) CloudColors.baiduContainer else CloudColors.pan115Container
    val compact = LocalDensity.current.fontScale > 1.15f
    CloudCard(modifier.clip(CloudShape.lg).launchFromCenter(click)) {
        Column(Modifier.padding(if (compact) CloudSpacing.md else CloudSpacing.lg), verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                ProviderIcon(provider, CloudSpacing.xl, null)
                Text(provider.label, style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall)
            }
            if (account != null) {
                val fraction = if (account.total > 0) account.used.toFloat() / account.total else 0f
                Text(bytes(account.used), style = MaterialTheme.typography.titleLarge)
                SmoothProgress(fraction, color = if (fraction >= .9f) CloudColors.warning else color)
                Text(if (account.total > 0) "共 ${bytes(account.total)} · ${(fraction * 100).toInt()}%" else "总容量未知",
                    style = MaterialTheme.typography.bodySmall, color = CloudMuted)
            } else {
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
