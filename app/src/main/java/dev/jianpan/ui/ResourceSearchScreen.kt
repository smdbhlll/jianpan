package dev.jianpan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import dev.jianpan.*
import dev.jianpan.R
import dev.jianpan.core.*

@Composable
fun ProviderIcon(provider: CloudProvider, size: Dp = CloudSpacing.xl, description: String? = provider.label) {
    Image(painterResource(if (provider == CloudProvider.BAIDU) R.drawable.provider_baidu else R.drawable.provider_115),
        contentDescription = description, modifier = Modifier.size(size))
}

@Composable
fun ResourceSearchScreen(state: ResourceSearchState, open: (ResourceHit) -> Unit) {
    val hits = state.hits
    val feeds = ResourceFeed.entries
    val clipboard = LocalClipboardManager.current
    val busy = feeds.any { state.status(it).busy }
    key(state.tab, state.submitted) {
        Box(Modifier.fillMaxSize().imePadding().loadingPulse(busy)) {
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
                if (state.submitted.isNotEmpty()) item("summary", "summary") {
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
                items(hits, key = { it.link.url }, contentType = { "entry" }) { item ->
                val provider = item.link.provider
                CloudCard(
                    shape = CloudShape.lg,
                    modifier = Modifier.fillMaxWidth().clip(CloudShape.lg).pressable { open(item) },
                ) {
                    Column(
                        Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProviderBadge(provider)
                            Text(
                                item.title,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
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
                            ActionButton(secondary = true, compact = true, onClick = { open(item) }) {
                                Text("预览分享", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            feeds.forEach { feed ->
                val status = state.status(feed)
                if (status.error.isNotEmpty()) {
                    item(key = "${feed.name}:error", contentType = "failure") {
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
                            shape = CloudShape.md,
                            color = container,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "${feed.label}：${status.error} · $retryLabel",
                                color = content,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = CloudSpacing.control, vertical = CloudSpacing.insetSmall),
                            )
                        }
                    }
                }
                if (status.showLoadMore) {
                    item(key = "${feed.name}:more", contentType = "pagination") {
                        OutlinedButton(
                            onClick = { state.loadMore(feed) },
                            enabled = !status.busy,
                            shape = CloudShape.md,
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
    CloudDialog(sheet = true, onDismissRequest = close, title = { Text("选择${target.label}账号") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
            Text(
                "此资源只能保存到${target.label}。切换账号会暂停当前传输，不会自动转存。",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (official != null) TextButton(onClick = official) { Text("不切换账号，在官方分享页查看") }
            LazyColumn(Modifier.heightIn(max = CloudSpacing.picker), verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact)) {
                items(model.app.profiles.entries.filter { it.provider == target }, key = { it.id }, contentType = { "profile" }) { profile ->
                    Surface(
                        onClick = { choose(profile.id) },
                        shape = CloudShape.md,
                        color = CloudColors.cardSurfaceMuted,
                        border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                        ) {
                            ProviderIcon(profile.provider, CloudSpacing.icon, null)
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
    }, confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("取消") } })
}
