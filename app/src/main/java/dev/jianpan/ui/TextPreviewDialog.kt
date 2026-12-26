package dev.jianpan.ui

import android.net.Uri
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jianpan.*
import dev.jianpan.core.*
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val markdown = node.extension in setOf("md", "markdown", "mdown")
    var render by rememberSaveable(node.path) { mutableStateOf(markdown) }
    val parts = remember(document, render) { if (render) emptyList() else document?.content?.chunked(4000).orEmpty() }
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
                Row(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${bytes(node.size)} · ${document?.encoding ?: "文本预览"}",
                        Modifier.weight(1f).padding(vertical = CloudSpacing.sm),
                        style = CloudType.bodySmall,
                        color = CloudMuted,
                    )
                    if (document != null) CloudTextButton(onClick = { render = !render }) {
                        Text(if (render) "查看原文" else "渲染 Markdown")
                    }
                }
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
                    if (render && !document?.content.isNullOrEmpty()) {
                        MarkdownPreview(document!!.content) { render = false }
                    } else SelectionContainer(Modifier.fillMaxSize()) {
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

@Composable
private fun MarkdownPreview(source: String, showSource: () -> Unit) {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    val color = CloudColors.primary.toArgb()
    val linkColor = CloudBlue.toArgb()
    val markwon = remember(context, handler) {
        Markwon.builder(context)
            .usePlugin(TablePlugin.create(context))
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.linkResolver { _, link ->
                        val uri = Uri.parse(link)
                        if (uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank()) {
                            runCatching { handler.openUri(link) }
                        }
                    }
                }
            })
            .build()
    }
    var rendered by remember(source, markwon) { mutableStateOf<android.text.Spanned?>(null) }
    LaunchedEffect(source, markwon) {
        try {
            rendered = withContext(Dispatchers.Default) { markwon.toMarkdown(source) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            showSource()
        } catch (_: StackOverflowError) {
            showSource()
        }
    }
    val parsed = rendered
    if (parsed == null) {
        Text("正在渲染…", Modifier.padding(CloudSpacing.lg), color = CloudMuted)
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CloudSpacing.lg)) {
        key(parsed, color) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    TextView(ctx).apply {
                        setTextColor(color)
                        setLinkTextColor(linkColor)
                        textSize = 16f
                        setLineSpacing(0f, 1.25f)
                        setTextIsSelectable(true)
                        markwon.setParsedMarkdown(this, parsed)
                    }
                },
            )
        }
    }
}
