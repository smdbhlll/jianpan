package dev.jianpan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text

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
        Surface(
            modifier = Modifier.fillMaxSize().expandFrom(LocalRevealOrigin.current),
            color = CloudBg,
            contentColor = CloudColors.primary,
        ) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = CloudSpacing.toolbar)
                        .padding(horizontal = CloudSpacing.compact),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudTextButton(onClick = close) { Text("返回") }
                    Text(
                        node.name,
                        Modifier.weight(1f),
                        style = CloudType.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CloudColors.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (document != null)
                        CloudTextButton(
                            onClick = {
                                model.app.copyPlainText(node.name, document!!.content, "已复制全文")
                            }
                        ) {
                            Text("复制全文")
                        }
                }
                Spacer(Modifier.fillMaxWidth().height(CloudSpacing.xs).loadingPulse(loading))
                Text(
                    "${bytes(node.size)} · ${document?.encoding ?: "文本预览"}",
                    Modifier.padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
                if (failure.isNotEmpty())
                    Column(Modifier.padding(CloudSpacing.inset)) {
                        Text(failure, style = CloudType.bodyMedium, color = CloudColors.primary)
                        CloudTextButton(
                            onClick = {
                                close()
                                model.download(listOf(node))
                            }
                        ) {
                            Text("下载文件")
                        }
                    }
                CloudCard(
                    cornerRadius = CloudRadius.lg,
                    modifier =
                        Modifier.weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
                ) {
                    SelectionContainer(Modifier.fillMaxSize()) {
                        LazyColumn(
                            Modifier.fillMaxSize().cloudScrollPhysics(),
                            contentPadding = PaddingValues(CloudSpacing.lg),
                        ) {
                            if (document?.content?.isEmpty() == true)
                                item("empty", "empty") {
                                    Text("空文本文件", style = CloudType.bodyMedium, color = CloudMuted)
                                }
                            itemsIndexed(
                                parts,
                                key = { index, _ -> index },
                                contentType = { _, _ -> "paragraph" },
                            ) { _, part ->
                                Text(
                                    part,
                                    fontFamily = FontFamily.Monospace,
                                    style = CloudType.bodyMedium,
                                    color = CloudColors.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
