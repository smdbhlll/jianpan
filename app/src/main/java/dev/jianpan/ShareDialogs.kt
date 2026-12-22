package dev.jianpan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import dev.jianpan.core.PanApi
import dev.jianpan.core.ShareLink
import dev.jianpan.core.bytes
import dev.jianpan.core.requestError
import dev.jianpan.ui.CloudModel
import dev.jianpan.ui.ProviderIcon
import dev.jianpan.ui.ShareFilePreviewDialog
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun OpenShareDialog(
    model: CloudModel,
    initial: String,
    autoRead: Boolean,
    close: () -> Unit,
    route: (ShareLink) -> Unit,
    official: (String, String) -> Unit,
) {
    fun parse(input: String) = if (input.isBlank()) null else runCatching { ShareLink.parse(input) }.getOrNull()
    val parsed = remember(initial) { parse(initial) }
    var value by rememberSaveable(initial) { mutableStateOf(parsed?.url ?: initial) }
    val detected = remember(value) { parse(value) }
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
        sheet = true,
        onDismissRequest = close,
        title = {
            Text(
                when (detected?.provider) {
                    CloudProvider.CLOUD115 -> "打开 115 分享"
                    CloudProvider.BAIDU -> "打开百度网盘分享"
                    null -> "打开分享"
                },
                style = CloudType.titleLarge,
                color = CloudColors.primary,
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                CloudTextField(
                    value = value,
                    enabled = !reading,
                    onValueChange = { input ->
                        val pasted = parse(input)
                        if (pasted?.url != detected?.url || pasted?.password != detected?.password)
                            pwd = pasted?.password.orEmpty()
                        failure = ""
                        value = input
                    },
                    label = { Text("分享链接", style = CloudType.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                CloudTextField(
                    value = pwd,
                    enabled = !reading,
                    onValueChange = { pwd = it.trim().take(4); failure = "" },
                    label = { Text("提取码（可留空）", style = CloudType.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (reading) "正在读取分享文件，不会自动保存…"
                    else if (detected == null) "粘贴百度网盘或 115 网盘的分享内容，自动识别网盘和提取码。"
                    else if (detected.provider != model.app.profile.provider) "打开时将切换至${detected.provider.label}，暂停当前传输，不会自动保存。"
                    else "先查看分享，再勾选需要保存的项目。需要验证时可打开官方页面。",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
                if (failure.isNotEmpty()) {
                    Text(
                        failure,
                        color = CloudColors.danger,
                        style = CloudType.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                            .cloudSquircle(CloudColors.dangerContainer, CloudRadius.sm)
                            .padding(CloudSpacing.insetSmall),
                    )
                }
                CloudTextButton(onClick = { official(value, pwd) }, enabled = detected != null && !reading) {
                    Text("官方页面", style = CloudType.labelMedium)
                }
            }
        },
        confirmButton = {
            ActionButton(
                modifier = Modifier.fillMaxWidth(),
                busy = reading,
                enabled = value.isNotBlank() && !reading,
                onClick = {
                    failure = ""
                    if (detected != null && (detected.provider != model.app.profile.provider || !model.hasSession)) {
                        close()
                        route(detected.copy(password = pwd.ifBlank { detected.password }))
                    } else reading = true
                },
            ) {
                Text("打开并读取")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") }
        },
    )
}

@Composable
internal fun CreateShareDialog(model: CloudModel, nodes: List<Node>, close: () -> Unit) {
    var pwd by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(7) }
    var result by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    CloudDialog(
        sheet = true,
        onDismissRequest = close,
        title = { Text("创建分享", style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                CloudPillTag(
                    "已选 ${nodes.size} 个项目",
                    CloudBlue,
                    MiuixTheme.colorScheme.primaryContainer,
                )
                CloudTextField(
                    value = pwd,
                    onValueChange = { pwd = it.take(4) },
                    singleLine = true,
                    label = { Text("提取码（留空随机生成）", style = CloudType.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("有效期", style = CloudType.labelMedium, color = CloudMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    listOf(1 to "1天", 7 to "7天", 30 to "30天", 0 to "永久").forEach { (d, s) ->
                        CloudChip(s, days == d) { days = d }
                    }
                }
                if (result.isNotBlank()) {
                    CloudTextField(
                        value = result,
                        onValueChange = {},
                        readOnly = true,
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (result.isBlank()) {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    busy = model.busy,
                    enabled = !model.busy,
                    onClick = {
                        model.share(nodes, pwd.ifBlank { PanApi.randomSharePassword() }, days) {
                            result = it
                        }
                    },
                ) {
                    Text("生成分享")
                }
            } else {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    busy = model.busy,
                    onClick = {
                        clipboard.setText(AnnotatedString(result))
                        close()
                    },
                ) {
                    Text("复制并关闭")
                }
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") }
        },
    )
}

@Composable
internal fun ShareBrowserDialog(model: CloudModel, official: () -> Unit) {
    val share = model.shareListing ?: return
    var destination by rememberSaveable(model.app.session.accountId(), share.link.url) {
        mutableStateOf(model.path)
    }
    var chooseDestination by remember { mutableStateOf(false) }
    var previewId by rememberSaveable(share.link.url, share.directory) { mutableStateOf<String?>(null) }
    CloudDialog(
        sheet = true,
        onDismissRequest = model::closeShare,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                ProviderIcon(share.link.provider, CloudSpacing.icon)
                Text("分享内容", style = CloudType.titleLarge, color = CloudColors.primary)
            }
        },
        text = {
            Column(
                Modifier.loadingPulse(model.busy).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
            ) {
                Text(
                    (listOf("分享根目录") + model.shareFolders.map { it.name }).joinToString(" / "),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = CloudType.labelLarge,
                    color = CloudBlue,
                )
                Text(
                    "本层 ${share.nodes.size} 项 · 已选 ${model.shareSelected.size} 项",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
                Text(
                    "点名称查看内容，勾选要保存的项目。",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    if (model.shareFolders.isNotEmpty()) {
                        CloudTextButton(enabled = !model.busy, onClick = { model.shareDirectory(null) }) {
                            Text("返回上级", style = CloudType.labelMedium)
                        }
                    }
                    CloudTextButton(onClick = official) { Text("官方分享页", style = CloudType.labelMedium) }
                }
                if (share.nodes.isEmpty()) Text("此目录没有文件", color = CloudMuted, style = CloudType.bodyMedium)
                key(share.directory) {
                    LazyColumn(
                        Modifier.heightIn(max = CloudSpacing.dialogBody),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                    ) {
                        items(share.nodes, key = { it.remoteId }, contentType = { "entry" }) { n ->
                            val checked = n.remoteId in model.shareSelected || model.shareParentSelected
                            CloudCard(
                                selected = checked,
                                cornerRadius = CloudRadius.md,
                                containerColor = CloudColors.cardSurfaceMuted,
                                pressFeedback = PressFeedbackType.Sink,
                                onClick = if (!model.busy) {
                                    {
                                        if (n.directory) model.shareDirectory(n)
                                        else previewId = n.remoteId
                                    }
                                } else null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(
                                        start = CloudSpacing.md,
                                        end = CloudSpacing.insetSmall,
                                        top = CloudSpacing.sm,
                                        bottom = CloudSpacing.sm,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                                ) {
                                    Checkbox(
                                        state = ToggleableState(checked),
                                        enabled = !model.busy && !model.shareParentSelected,
                                        onClick = { model.toggleShareNode(n) },
                                        modifier = Modifier.semantics {
                                            contentDescription = "勾选 ${n.name}"
                                        },
                                    )
                                    Column(Modifier.weight(1f).padding(vertical = CloudSpacing.xs)) {
                                        Text(
                                            n.name,
                                            style = CloudType.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = CloudColors.primary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (n.directory) "文件夹"
                                            else listOfNotNull(
                                                n.extension.uppercase().ifBlank { null },
                                                bytes(n.size),
                                            ).joinToString(" · "),
                                            style = CloudType.bodySmall,
                                            color = CloudMuted,
                                        )
                                    }
                                    CloudIcon("chevron", CloudMuted, CloudSpacing.lg)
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
            ActionButton(
                modifier = Modifier.fillMaxWidth(),
                busy = model.busy,
                enabled = !model.busy && model.shareSelected.isNotEmpty() && destination.isNotBlank(),
                onClick = { model.saveShare(destination) },
            ) {
                Text(if (model.is115) "保存到 115" else "保存到百度")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = model::closeShare) { Text("关闭") }
        },
    )
    previewId?.let { id ->
        share.nodes.find { it.remoteId == id }?.let { node ->
            ShareFilePreviewDialog(model, share, node, official) { previewId = null }
        }
    }
    if (chooseDestination) {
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
}
