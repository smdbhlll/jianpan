package dev.jianpan.ui

import dev.jianpan.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import coil.compose.AsyncImage
import dev.jianpan.CloudDialog
import dev.jianpan.cloudLoadingEdge
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException

@Composable
fun ShareFilePreviewDialog(model: CloudModel, share: ShareListing, node: Node, official: () -> Unit, close: () -> Unit) {
    val source = remember(share, node) { sharePreviewSource(share.link, node) }
    var image by remember(node) { mutableStateOf<ByteArray?>(null) }
    var text by remember(node) { mutableStateOf<String?>(null) }
    var failure by remember(node) { mutableStateOf("") }
    LaunchedEffect(share, node) {
        if (source == null) return@LaunchedEffect
        val http = model.app.http
        try {
            val data = cloudIo { readSharePreview(http, share.link, node, source) }
            if (node.text && !source.thumbnail) text = cloudIo { decodeText(data).content }
            else image = data
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            failure = requestError(error, "无法读取预览")
        }
    }
    val loading = failure.isEmpty() && source != null && text == null && image == null
    CloudDialog(sheet = true, onDismissRequest = close, title = { Text("文件预览") }, text = {
        Column(
            Modifier.cloudLoadingEdge(loading).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Text(node.name, style = MaterialTheme.typography.titleMedium)
            Text("${share.link.provider.label} · ${bytes(node.size)}", style = MaterialTheme.typography.bodySmall)
            when {
                failure.isNotEmpty() -> Text("$failure。可在官方分享页查看。")
                source == null -> Text("网盘没有为此文件提供可直接显示的内容。可打开官方分享页，找到「${node.name}」查看。")
                text != null -> SelectionContainer { Text(text!!.take(16000).ifEmpty { "空文本文件" }) }
                image != null -> {
                    if (source.thumbnail) Text("分享预览图（非原文件）", style = MaterialTheme.typography.bodySmall)
                    AsyncImage(image, contentDescription = node.name, modifier = Modifier.fillMaxWidth().height(CloudSpacing.picker),
                        onError = { failure = "网盘未返回可显示的图片" })
                }
                else -> Unit
            }
            if ((text?.length ?: 0) > 16000) Text("仅显示前 16000 个字符", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("返回文件列表") } },
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = official) { Text("官方分享页") } })
}
