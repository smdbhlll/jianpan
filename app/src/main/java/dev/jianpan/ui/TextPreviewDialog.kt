package dev.jianpan.ui

import dev.jianpan.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jianpan.CloudBg
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudMuted
import dev.jianpan.CloudSpacing
import dev.jianpan.cloudLoadingEdge
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException

@Composable
fun TextPreviewDialog(model: CloudModel, node: Node, close: () -> Unit) {
    var document by remember(node.path) { mutableStateOf<TextDocument?>(null) }
    var failure by remember(node.path) { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(node) {
        try {
            document = cloudIo {
                TextPreview(model.app.http, model.api, model.app.cache)
                    .read(model.app.session.accountId(), node)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = requestError(e, "无法预览文本")
        } finally {
            loading = false
        }
    }
    val parts = remember(document) { document?.content?.chunked(4000).orEmpty() }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize().expandFrom(LocalRevealOrigin.current), color = CloudBg) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = CloudSpacing.toolbar).padding(horizontal = CloudSpacing.compact),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    TextButton(onClick = close) { Text("返回") }
                    Text(
                        node.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (document != null)
                        TextButton(
                            onClick = {
                                model.app.copyPlainText(node.name, document!!.content, "已复制全文")
                            }
                        ) {
                            Text("复制全文")
                        }
                }
                Spacer(Modifier.fillMaxWidth().height(CloudSpacing.xs).cloudLoadingEdge(loading))
                Text(
                    "${bytes(node.size)} · ${document?.encoding ?: "文本预览"}",
                    Modifier.padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                if (failure.isNotEmpty())
                    Column(Modifier.padding(CloudSpacing.inset)) {
                        Text(failure)
                        TextButton(
                            onClick = {
                                close()
                                model.download(listOf(node))
                            }
                        ) {
                            Text("下载文件")
                        }
                    }
                CloudCard(
                    shape = CloudShape.lg,
                    modifier =
                        Modifier.weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
                ) {
                    SelectionContainer(Modifier.fillMaxSize()) {
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(CloudSpacing.lg)) {
                            if (document?.content?.isEmpty() == true)
                                item("empty", "empty") { Text("空文本文件", color = CloudMuted) }
                            itemsIndexed(parts, key = { index, _ -> index }, contentType = { _, _ -> "paragraph" }) { _, part ->
                                Text(
                                    part,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
