package dev.jianpan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import dev.jianpan.ui.ProviderIcon
import dev.jianpan.ui.ShareFilePreviewDialog
import kotlinx.coroutines.CancellationException

@Composable
internal fun OpenShareDialog(
    model: CloudModel,
    initial: String,
    autoRead: Boolean,
    close: () -> Unit,
    official: (String, String) -> Unit,
) {
    val parsed = remember(initial) { runCatching { ShareLink.parse(initial) }.getOrNull() }
    var value by rememberSaveable(initial) { mutableStateOf(parsed?.url ?: initial) }
    var pwd by rememberSaveable(initial) { mutableStateOf(parsed?.password.orEmpty()) }
    var reading by rememberSaveable { mutableStateOf(autoRead) }
    var failure by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(reading) {
        if (reading) {
            try {
                model.openShare(value, pwd)
                close()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failure = requestError(error, "无法读取分享")
                reading = false
            }
        }
    }
    CloudDialog(
        onDismissRequest = close,
        title = { Text(if (model.is115) "打开 115 分享" else "打开百度网盘分享") },
        text = {
            Column(
                Modifier.cloudLoadingEdge(reading).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CloudTextField(
                    value = value,
                    enabled = !reading,
                    onValueChange = { input ->
                        val pasted = runCatching { ShareLink.parse(input) }.getOrNull()
                        if (
                            pasted != null &&
                                (pasted.password.isNotEmpty() ||
                                    pasted.url != runCatching { ShareLink.parse(value).url }.getOrNull())
                        )
                            pwd = pasted.password
                        value = input
                    },
                    label = { Text("分享链接") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                CloudTextField(
                    value = pwd,
                    enabled = !reading,
                    onValueChange = { pwd = it.trim().take(4) },
                    label = { Text("提取码（可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (reading) "正在读取分享文件，不会自动保存…"
                    else "先查看分享，再勾选需要保存的项目。需要验证时可打开官方页面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                if (failure.isNotEmpty())
                    Surface(
                        color = CloudColors.dangerContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            failure,
                            color = CloudColors.danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                TextButton(onClick = { official(value, pwd) }, enabled = value.isNotBlank()) {
                    Text("官方页面")
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = value.isNotBlank() && !reading,
                onClick = {
                    failure = ""
                    reading = true
                },
            ) {
                Text("打开并读取")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun CreateShareDialog(model: CloudModel, nodes: List<Node>, close: () -> Unit) {
    var pwd by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(7) }
    var result by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    CloudDialog(
        onDismissRequest = close,
        title = { Text("创建分享") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CloudPillTag(
                    "已选 ${nodes.size} 个项目",
                    CloudBlue,
                    MaterialTheme.colorScheme.primaryContainer,
                )
                CloudTextField(
                    value = pwd,
                    onValueChange = { pwd = it.take(4) },
                    singleLine = true,
                    label = { Text("提取码（留空随机生成）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("有效期", style = MaterialTheme.typography.labelMedium, color = CloudMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "1天", 7 to "7天", 30 to "30天", 0 to "永久").forEach { (d, s) ->
                        FilterChip(
                            selected = days == d,
                            onClick = { days = d },
                            label = { Text(s) },
                            shape = CircleShape,
                        )
                    }
                }
                if (result.isNotBlank())
                    CloudTextField(
                        value = result,
                        onValueChange = {},
                        readOnly = true,
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
            }
        },
        confirmButton = {
            if (result.isBlank())
                FilledTonalButton(
                    enabled = !model.busy,
                    onClick = {
                        model.share(nodes, pwd.ifBlank { PanApi.randomSharePassword() }, days) {
                            result = it
                        }
                    },
                ) {
                    Text("生成分享")
                }
            else
                FilledTonalButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(result))
                        close()
                    }
                ) {
                    Text("复制并关闭")
                }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun ShareBrowserDialog(model: CloudModel, official: () -> Unit) {
    val share = model.shareListing ?: return
    var destination by
        rememberSaveable(model.app.session.accountId(), share.link.url) {
            mutableStateOf(model.path)
        }
    var chooseDestination by remember { mutableStateOf(false) }
    var previewId by rememberSaveable(share.link.url, share.directory) { mutableStateOf<String?>(null) }
    CloudDialog(
        onDismissRequest = model::closeShare,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProviderIcon(share.link.provider, 22.dp)
                Text("分享内容")
            }
        },
        text = {
            Column(
                Modifier.cloudLoadingEdge(model.busy).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    (listOf("分享根目录") + model.shareFolders.map { it.name }).joinToString(" / "),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = CloudBlue,
                )
                Text(
                    "本层 ${share.nodes.size} 项 · 已选 ${model.shareSelected.size} 项",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                Text(
                    "点名称查看内容，勾选要保存的项目。",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (model.shareFolders.isNotEmpty())
                        TextButton(enabled = !model.busy, onClick = { model.shareDirectory(null) }) {
                            Text("返回上级")
                        }
                    TextButton(onClick = official) { Text("官方分享页") }
                }
                if (share.nodes.isEmpty()) Text("此目录没有文件", color = CloudMuted)
                key(share.directory) {
                    LazyColumn(
                        Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(share.nodes, key = { it.remoteId }) { n ->
                            val checked = n.remoteId in model.shareSelected || model.shareParentSelected
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color =
                                    if (checked) CloudColors.selectedSurface
                                    else CloudColors.cardSurfaceMuted,
                                border =
                                    BorderStroke(
                                        0.75.dp,
                                        if (checked) CloudColors.selectedBorder
                                        else CloudColors.cardBorder,
                                    ),
                                modifier =
                                    Modifier.fillMaxWidth().clickable(enabled = !model.busy) {
                                        if (n.directory) model.shareDirectory(n)
                                        else previewId = n.remoteId
                                    },
                            ) {
                                Row(
                                    Modifier.padding(end = 10.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        enabled = !model.busy && !model.shareParentSelected,
                                        onCheckedChange = { model.toggleShareNode(n) },
                                        modifier =
                                            Modifier.semantics {
                                                contentDescription = "勾选 ${n.name}"
                                            },
                                    )
                                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                        Text(
                                            n.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (n.directory) "文件夹"
                                            else listOfNotNull(
                                                    n.extension.uppercase().ifBlank { null },
                                                    bytes(n.size),
                                                )
                                                .joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CloudMuted,
                                        )
                                    }
                                    CloudIcon("chevron", CloudMuted, 16.dp)
                                }
                            }
                        }
                    }
                }
                CloudFolderField("保存目录", model.api.displayPath(destination), !model.busy) {
                    chooseDestination = true
                }
            }
        },
        confirmButton = {
            Button(
                enabled =
                    !model.busy && model.shareSelected.isNotEmpty() && destination.isNotBlank(),
                shape = CircleShape,
                onClick = { model.saveShare(destination) },
            ) {
                Text(if (model.is115) "保存到 115" else "保存到百度")
            }
        },
        dismissButton = { TextButton(onClick = model::closeShare) { Text("关闭") } },
    )
    previewId?.let { id ->
        share.nodes.find { it.remoteId == id }?.let { node ->
            ShareFilePreviewDialog(model, share, node, official) { previewId = null }
        }
    }
    if (chooseDestination)
        DestinationDialog(
            model,
            "选择分享保存目录",
            { chooseDestination = false },
            initialPath = destination,
        ) {
            destination = it
            chooseDestination = false
        }
}
