package dev.jianpan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.jianpan.ActionButton
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import dev.jianpan.LocalClearance
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.ProviderBadge
import dev.jianpan.R
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.ResourceFeed
import dev.jianpan.core.ResourceHit
import dev.jianpan.loadingPulse
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun ProviderIcon(provider: CloudProvider, size: Dp = CloudSpacing.xl, description: String? = provider.label) {
    Image(
        painterResource(if (provider == CloudProvider.BAIDU) R.drawable.provider_baidu else R.drawable.provider_115),
        contentDescription = description,
        modifier = Modifier.size(size),
    )
}

@Composable
fun ResourceSearchScreen(state: ResourceSearchState, open: (ResourceHit) -> Unit) {
    val hits = state.hits
    val feeds = ResourceFeed.entries
    val clipboard = LocalClipboardManager.current
    val busy = feeds.any { state.status(it).busy }
    val topPadding = LocalTopBarPadding.current
    key(state.tab, state.submitted) {
        Box(Modifier.fillMaxSize().imePadding().loadingPulse(busy)) {
            LazyColumn(
                Modifier.fillMaxSize().cloudScrollPhysics(LocalPageScrollBehavior.current),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    start = CloudSpacing.lg,
                    end = CloudSpacing.lg,
                    top = topPadding + CloudSpacing.xs,
                    bottom = LocalClearance.current,
                ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                if (state.submitted.isNotEmpty()) {
                    item("summary", "summary") {
                        Text(
                            when {
                                busy -> "${state.submitted} · 正在搜索，已找到 ${hits.size} 条"
                                hits.isNotEmpty() -> "${state.submitted} · ${hits.size} 条网盘分享"
                                feeds.any { state.status(it).error.isNotEmpty() } -> "暂未取得匹配结果，可重试来源"
                                feeds.any { state.status(it).showLoadMore } -> "当前页暂无匹配结果，可继续加载更多"
                                else -> "没有找到网盘分享，可更换关键词"
                            },
                            style = CloudType.bodySmall,
                            color = CloudMuted,
                        )
                    }
                }
                items(hits, key = { it.link.url }, contentType = { "entry" }) { item ->
                    val provider = item.link.provider
                    CloudCard(
                        cornerRadius = CloudRadius.lg,
                        pressFeedback = PressFeedbackType.Sink,
                        onClick = { open(item) },
                        modifier = Modifier.fillMaxWidth().animateItem(),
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
                                    style = CloudType.titleSmall,
                                    color = CloudColors.primary,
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
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                CloudTextButton(onClick = { clipboard.setText(AnnotatedString(item.text)) }) {
                                    Text("复制", style = CloudType.labelMedium)
                                }
                                ActionButton(secondary = true, compact = true, onClick = { open(item) }) {
                                    Text("预览分享", style = CloudType.labelMedium)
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
                            CloudCard(
                                cornerRadius = CloudRadius.md,
                                containerColor = container,
                                borderColor = content.copy(alpha = 0.25f),
                                pressFeedback = if (!status.busy) PressFeedbackType.Sink else PressFeedbackType.None,
                                onClick = if (!status.busy) ({ state.retry(feed) }) else null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "${feed.label}：${status.error} · $retryLabel",
                                    color = content,
                                    style = CloudType.bodySmall,
                                    modifier = Modifier.padding(horizontal = CloudSpacing.control, vertical = CloudSpacing.insetSmall),
                                )
                            }
                        }
                    }
                    if (status.showLoadMore) {
                        item(key = "${feed.name}:more", contentType = "pagination") {
                            ActionButton(
                                onClick = { state.loadMore(feed) },
                                enabled = !status.busy,
                                secondary = true,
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
fun ResourceAccountDialog(
    model: CloudModel,
    target: CloudProvider,
    official: (() -> Unit)?,
    close: () -> Unit,
    choose: (String) -> Unit,
) {
    CloudDialog(
        sheet = true,
        onDismissRequest = close,
        title = { Text("选择${target.label}账号", style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                Text(
                    "此资源只能保存到${target.label}。切换账号会暂停当前传输，不会自动转存。",
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
                if (official != null) {
                    CloudTextButton(onClick = official) {
                        Text("不切换账号，在官方分享页查看", style = CloudType.labelMedium)
                    }
                }
                LazyColumn(
                    Modifier.heightIn(max = CloudSpacing.picker),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                ) {
                    items(model.app.profiles.entries.filter { it.provider == target }, key = { it.id }, contentType = { "profile" }) { profile ->
                        CloudCard(
                            cornerRadius = CloudRadius.md,
                            containerColor = CloudColors.cardSurfaceMuted,
                            pressFeedback = PressFeedbackType.Sink,
                            onClick = { choose(profile.id) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                            ) {
                                ProviderIcon(profile.provider, CloudSpacing.icon, null)
                                Text(profile.name, style = CloudType.bodyMedium, color = CloudColors.primary)
                            }
                        }
                    }
                }
                if (model.app.profiles.entries.none { it.provider == target }) {
                    Text("请先到设置添加${target.label}账号。", color = CloudMuted, style = CloudType.bodySmall)
                }
            }
        },
        confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("取消") } },
    )
}
