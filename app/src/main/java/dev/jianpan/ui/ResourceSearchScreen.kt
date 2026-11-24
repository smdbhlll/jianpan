package dev.jianpan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.CloudDialog
import dev.jianpan.R
import dev.jianpan.core.*

@Composable
fun ShareProviderIcon(provider: CloudProvider) {
    Image(painterResource(if (provider == CloudProvider.BAIDU) R.drawable.provider_baidu else R.drawable.provider_115),
        contentDescription = provider.label, modifier = Modifier.size(24.dp))
}

@Composable
fun ResourceSearchScreen(state: ResourceSearchState, open: (ResourceHit) -> Unit) {
    val hits = state.hits
    val feeds = ResourceFeed.entries
    val clipboard = LocalClipboardManager.current
    key(state.tab, state.submitted) {
        LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                val busy = feeds.any { state.status(it).busy }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(when {
                    state.submitted.isEmpty() -> "一起搜索百度和 115 的公开分享，不会搜索你的私人文件。"
                    busy -> "${state.submitted} · 正在搜索，已找到 ${hits.size} 条"
                    hits.isNotEmpty() -> "${state.submitted} · ${hits.size} 条网盘分享"
                    feeds.any { state.status(it).error.isNotEmpty() } -> "暂未取得匹配结果，可重试来源"
                    else -> "没有找到网盘分享，可更换关键词"
                }, style = MaterialTheme.typography.bodySmall)
            }
            items(hits, key = { it.link.url }) { item ->
                val provider = item.link.provider
                OutlinedCard(onClick = { open(item) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ShareProviderIcon(provider)
                            Text(item.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.source + if (item.link.password.isNotEmpty()) " · 含提取码" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { clipboard.setText(AnnotatedString(item.text)) }) { Text("复制") }
                            TextButton(onClick = { open(item) }) { Text("预览分享") }
                        }
                    }
                }
            }
            items(feeds) { feed ->
                val status = state.status(feed)
                if (status.error.isNotEmpty()) TextButton(onClick = { state.load(feed, status.retryPage) }) {
                    Text("${feed.label}：${status.error} · 重试")
                } else if (status.more) OutlinedButton(onClick = { state.load(feed, status.page + 1) }, enabled = !status.busy) {
                    Text("加载更多 · ${feed.label}")
                }
            }
        }
    }
}

@Composable
fun ResourceAccountDialog(model: CloudModel, target: CloudProvider, official: (() -> Unit)?, close: () -> Unit, choose: (String) -> Unit) {
    CloudDialog(onDismissRequest = close, title = { Text("选择${target.label}账号") }, text = {
        Column {
            Text("此资源只能保存到${target.label}。切换账号会暂停当前传输，不会自动转存。")
            if (official != null) TextButton(onClick = official) { Text("不切换账号，在官方分享页查看") }
            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                items(model.app.profiles.entries.filter { it.provider == target }) { profile ->
                    TextButton(onClick = { choose(profile.id) }) { Text(profile.name) }
                }
            }
            TextButton(onClick = { choose(model.app.profiles.add(target).id) }) { Text("添加${target.label}账号") }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("取消") } })
}
