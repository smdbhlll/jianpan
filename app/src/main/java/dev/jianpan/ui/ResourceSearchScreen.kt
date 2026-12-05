package dev.jianpan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import dev.jianpan.R
import dev.jianpan.core.*

@Composable
fun ProviderIcon(provider: CloudProvider, size: Dp = 24.dp, description: String? = provider.label) {
    Image(painterResource(if (provider == CloudProvider.BAIDU) R.drawable.provider_baidu else R.drawable.provider_115),
        contentDescription = description, modifier = Modifier.size(size))
}

@Composable
fun ResourceSearchScreen(state: ResourceSearchState, open: (ResourceHit) -> Unit) {
    if (state.submitted.isBlank()) {
        EmptyContent("搜索网盘分享", "输入关键词，查找百度网盘和 115 网盘的公开分享。", icon = "search")
        return
    }
    val hits = state.hits
    val feeds = ResourceFeed.entries
    val clipboard = LocalClipboardManager.current
    val busy = feeds.any { state.status(it).busy }
    key(state.tab, state.submitted) {
        Box(Modifier.fillMaxSize().imePadding().cloudLoadingEdge(busy)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = CloudSpacing.lg,
                        end = CloudSpacing.lg,
                        top = CloudSpacing.xs,
                        bottom = CloudSpacing.lg,
                    ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                if (state.submitted.isNotEmpty()) item {
                    Text(
                        when {
                            busy -> "${state.submitted} · 正在搜索，已找到 ${hits.size} 条"
                            hits.isNotEmpty() -> "${state.submitted} · ${hits.size} 条网盘分享"
                            feeds.any { state.status(it).error.isNotEmpty() } -> "暂未取得匹配结果，可重试来源"
                            feeds.any { state.status(it).showLoadMore } -> "当前页暂无匹配结果，可继续加载更多"
                            else -> "没有找到网盘分享，可更换关键词"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                    )
                }
                items(hits, key = { it.link.url }) { item ->
                val provider = item.link.provider
                CloudCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().clickable { open(item) },
                ) {
                    Column(
                        Modifier.padding(horizontal = CloudSpacing.md, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CloudColors.cardSurfaceMuted,
                                border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                            ) {
                                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    ProviderIcon(provider, 22.dp)
                                }
                            }
                            Text(
                                item.title,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                        ) {
                            Text(
                                item.source + if (item.link.password.isNotEmpty()) " · 含提取码" else "",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = CloudMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { clipboard.setText(AnnotatedString(item.text)) }) { Text("复制") }
                            FilledTonalButton(
                                onClick = { open(item) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 34.dp),
                            ) {
                                Text("预览分享", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            feeds.forEach { feed ->
                val status = state.status(feed)
                if (status.error.isNotEmpty()) {
                    item(key = "${feed.name}:error") {
                        val container =
                            if (status.partial) CloudColors.warningContainer
                            else CloudColors.dangerContainer
                        val content =
                            if (status.partial) CloudColors.warning
                            else CloudColors.danger
                        val retryLabel =
                            if (status.showLoadMore) "重试第 ${status.retryPage} 页"
                            else "重试"
                        Surface(
                            onClick = { state.retry(feed) },
                            enabled = !status.busy,
                            shape = RoundedCornerShape(14.dp),
                            color = container,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "${feed.label}：${status.error} · $retryLabel",
                                color = content,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                if (status.showLoadMore) {
                    item(key = "${feed.name}:more") {
                        OutlinedButton(
                            onClick = { state.loadMore(feed) },
                            enabled = !status.busy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("加载更多 · ${feed.label}")
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun ResourceAccountDialog(model: CloudModel, target: CloudProvider, official: (() -> Unit)?, close: () -> Unit, choose: (String) -> Unit) {
    CloudDialog(onDismissRequest = close, title = { Text("选择${target.label}账号") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "此资源只能保存到${target.label}。切换账号会暂停当前传输，不会自动转存。",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (official != null) TextButton(onClick = official) { Text("不切换账号，在官方分享页查看") }
            LazyColumn(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(model.app.profiles.entries.filter { it.provider == target }) { profile ->
                    Surface(
                        onClick = { choose(profile.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = CloudColors.cardSurfaceMuted,
                        border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ProviderIcon(profile.provider, 22.dp, null)
                            Text(
                                profile.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
            if (model.app.profiles.entries.none { it.provider == target })
                Text("请先到设置添加${target.label}账号。", color = CloudMuted)
        }
    }, confirmButton = { TextButton(onClick = close) { Text("取消") } })
}
