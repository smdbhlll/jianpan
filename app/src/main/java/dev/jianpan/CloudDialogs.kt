package dev.jianpan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import dev.jianpan.core.bytes
import dev.jianpan.core.cloudIo
import dev.jianpan.core.cloudPath
import dev.jianpan.core.date
import dev.jianpan.core.parentPath
import dev.jianpan.core.requestError
import dev.jianpan.core.validName
import dev.jianpan.ui.Breadcrumb
import dev.jianpan.ui.CloudModel
import dev.jianpan.ui.IconAction
import dev.jianpan.ui.ProviderIcon
import dev.jianpan.ui.copyPlainText
import dev.jianpan.ui.identity
import dev.jianpan.ui.mixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun CookieDialog(
    close: () -> Unit,
    busy: Boolean = false,
    provider: CloudProvider =
        (LocalContext.current.applicationContext as CloudApp).profile.provider,
    connect: (String) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(submitted, busy) { if (submitted && !busy) close() }
    CloudDialog(
        onDismissRequest = close,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                ProviderIcon(provider)
                Text("${provider.label} · 登录", style = CloudType.titleLarge, color = CloudColors.primary)
            }
        },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
            ) {
                Text(
                    if (provider == CloudProvider.CLOUD115)
                        "粘贴完整 115 Cookie，需包含 UID、CID、SEID，可包含 KID。仅使用本机加密保存的会话。"
                    else "粘贴百度网盘网页中的完整 Cookie，至少需要 BDUSS。Cookie 会用 Android Keystore 加密保存。",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
                CloudTextField(
                    value = value,
                    monospace = true,
                    onValueChange = { value = it },
                    label = { Text("Cookie", style = CloudType.bodySmall) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                )
                CloudTextButton(
                    onClick = {
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let { value = it.toString() }
                    },
                ) {
                    CloudIcon("copy", CloudBlue, CloudSpacing.inset)
                    Spacer(Modifier.size(CloudSpacing.xs))
                    Text("粘贴 Cookie", style = CloudType.labelMedium, color = CloudBlue)
                }
            }
        },
        confirmButton = {
            ActionButton(
                enabled = value.isNotBlank(),
                busy = busy || submitted,
                modifier = Modifier.fillMaxWidth(),
                onClick = { submitted = true; connect(value) },
            ) {
                Text("验证并登录")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") }
        },
    )
}

@Composable
internal fun InputDialog(
    title: String,
    label: String,
    initial: String,
    close: () -> Unit,
    directory: Boolean = false,
    busy: Boolean = false,
    done: (String) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val end = initial.lastIndexOf('.').takeIf { !directory && it > 0 } ?: initial.length
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, end)))
    }
    val value = input.text
    val nameError = remember(value) { runCatching { validName(value) }.exceptionOrNull()?.message }
    CloudDialog(
        onDismissRequest = close,
        title = { Text(title, style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            CloudTextField(
                value = value,
                editing = input,
                onEdit = { input = it },
                onValueChange = {},
                singleLine = true,
                label = { Text(label, style = CloudType.bodySmall) },
                isError = value.isNotBlank() && nameError != null,
                supportingText = if (value.isNotBlank() && nameError != null) ({
                    Text(nameError, style = CloudType.bodySmall, color = CloudRed)
                }) else null,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            ActionButton(
                modifier = Modifier.fillMaxWidth(),
                busy = busy,
                enabled = nameError == null,
                onClick = { done(value.trim()) },
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") }
        },
    )
}

@Composable
fun DestinationDialog(
    model: CloudModel,
    title: String,
    close: () -> Unit,
    initialPath: String = model.path,
    done: (String) -> Unit,
) {
    val owner = remember { model.app.session.accountId() }
    var path by remember { mutableStateOf(initialPath) }
    var input by remember { mutableStateOf(initialPath) }
    var folders by remember { mutableStateOf<List<Node>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var loadedPath by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var handledRetry by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var manualPath by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (creating) InputDialog("新建文件夹", "名称", "", { if (!writing) creating = false }, busy = writing) { name ->
        val parent = path
        val api = model.api
        writing = true
        scope.launch {
            try {
                cloudIo {
                    check(owner.isNotBlank() && owner == model.app.session.accountId()) { "账号已变化" }
                    api.mkdir(parent, name)
                    model.app.directoryCache.invalidate(owner, listOf(parent))
                    model.app.searchCache.invalidate()
                }
                retry++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (exception: Exception) {
                error = requestError(exception, "无法新建文件夹")
            } finally {
                writing = false
                creating = false
            }
        }
    }
    LaunchedEffect(path, retry) {
        loading = true
        loadedPath = null
        error = ""
        folders = emptyList()
        try {
            val force = retry != handledRetry
            handledRetry = retry
            val result = cloudIo {
                val cached = model.app.directoryCache.read(owner, path)
                val all =
                    if (!force && cached?.fresh == true) cached.files
                    else {
                        val epoch = model.app.cache.generation
                        model.api.list(path).also {
                            if (owner == model.app.session.accountId())
                                model.app.directoryCache.write(owner, path, it, epoch)
                        }
                    }
                all.filter { it.directory }
            }
            check(owner == model.app.session.accountId()) { "账号已变化，请重新选择目录" }
            folders = result
            loadedPath = path
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = requestError(e, "无法加载目录")
        } finally {
            loading = false
        }
    }
    CloudDialog(
        sheet = true,
        sheetHeight = .75f,
        onDismissRequest = close,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                ) {
                    ProviderBadge(model.app.profile.provider)
                    Text(title, Modifier.weight(1f), style = CloudType.titleLarge, color = CloudColors.primary)
                    IconAction("rename", if (manualPath) "收起路径输入" else "手动输入路径") { manualPath = !manualPath }
                    IconAction("newfolder", "新建文件夹") { creating = true }
                }
                Breadcrumb(path, model.api.displayPath(path)) { path = it; input = it }
            }
        },
        text = {
            Column(
                Modifier.fillMaxSize().loadingPulse(loading),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                if (manualPath) {
                    CloudTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        label = { Text(if (model.is115) "115 目录 ID 路径" else "网盘目录", style = CloudType.bodySmall) },
                        supportingText = if (input.trim() != path) ({
                            Text("点击“前往”加载输入的目录", style = CloudType.bodySmall)
                        }) else null,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            CloudTextButton(
                                onClick = {
                                    runCatching { cloudPath(input) }
                                        .onSuccess {
                                            input = it
                                            if (path == it) retry++ else path = it
                                        }
                                        .onFailure { error = it.message.orEmpty() }
                                },
                            ) {
                                Text("前往", style = CloudType.labelMedium)
                            }
                        },
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudChip("根目录", path == "/") {
                        path = "/"
                        input = path
                    }
                    if (path != "/") {
                        CloudChip("上级", false, leadingIcon = "back") {
                            path = parentPath(path)
                            input = path
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { retry++ },
                        enabled = !loading,
                        modifier = Modifier.semantics { contentDescription = "刷新目录" },
                    ) {
                        CloudIcon("refresh", CloudMuted, CloudSpacing.inset)
                    }
                }
                if (error.isNotBlank()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .cloudSquircle(CloudColors.dangerContainer, CloudRadius.sm)
                            .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(error, color = CloudColors.danger, style = CloudType.bodySmall, modifier = Modifier.weight(1f))
                        CloudTextButton(onClick = { retry++ }, enabled = !loading, color = CloudColors.danger) {
                            Text("重试", style = CloudType.labelMedium)
                        }
                    }
                }
                if (!loading && error.isBlank() && folders.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("此目录没有子文件夹，可直接选择。", color = CloudMuted, style = CloudType.bodySmall)
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth().cloudScrollPhysics(hapticEnd = false),
                        overscrollEffect = null,
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                    ) {
                        items(folders, key = { it.identity }, contentType = { "folder" }) { n ->
                            CloudCard(
                                cornerRadius = CloudRadius.md,
                                containerColor = CloudColors.cardSurfaceMuted,
                                pressFeedback = PressFeedbackType.Sink,
                                onClick = { path = n.path; input = path },
                                modifier = Modifier.fillMaxWidth().heightIn(min = CloudSpacing.fab),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = CloudSpacing.insetSmall, vertical = CloudSpacing.insetSmall),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                                ) {
                                    CloudIconBadge(
                                        "folder",
                                        CloudColors.folder,
                                        CloudColors.folderContainer,
                                        boxSize = CloudSpacing.xxl,
                                        iconSize = CloudSpacing.smallIcon,
                                        cornerRadius = CloudRadius.sm,
                                    )
                                    Text(
                                        n.name,
                                        Modifier.weight(1f),
                                        style = CloudType.bodyMedium,
                                        color = CloudColors.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    CloudIcon("chevron", CloudMuted, CloudSpacing.lg)
                                }
                            }
                        }
                    }
                }
                Text(
                    "目标路径：${model.api.displayPath(path)}",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            ActionButton(
                enabled = !loading && error.isBlank() && loadedPath == path && input.trim() == path,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "确认选择目录" },
                onClick = {
                    if (owner.isNotBlank() && owner == model.app.session.accountId()) done(path)
                    else error = "账号已变化，请重新选择目录"
                },
            ) {
                Text("选择此目录")
            }
        },
        dismissButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") }
        },
    )
}

@Composable
internal fun FileInfoDialog(node: Node, close: () -> Unit, download: () -> Unit) {
    val context = LocalContext.current
    val rows = listOf(
        "名称" to node.name,
        "路径" to node.path,
        "类型" to if (node.directory) "文件夹" else node.extension.uppercase().ifBlank { "文件" },
        "大小" to bytes(node.size),
        "修改时间" to date(node.modified),
        "文件 ID" to node.remoteId,
        (if (node.provider == "115") "SHA1" else "MD5") to
            (if (node.provider == "115") node.sha1 else node.md5).ifBlank { "未提供" },
    )
    CloudDialog(
        onDismissRequest = close,
        sheet = true,
        title = { Text("文件信息", style = CloudType.titleLarge, color = CloudColors.primary) },
        text = {
            CloudCard(
                cornerRadius = CloudRadius.md,
                containerColor = CloudColors.cardSurfaceMuted,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(CloudSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                ) {
                    rows.forEachIndexed { index, (label, value) ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = value.isNotBlank() && value != "未提供") {
                                    context.copyPlainText(label, value, "已复制$label")
                                }
                                .heightIn(min = CloudSpacing.touch),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                        ) {
                            Text(label, style = CloudType.labelSmall, color = CloudMuted)
                            Text(value, style = CloudType.bodySmall, color = CloudColors.primary)
                        }
                        if (index < rows.lastIndex) CloudInsetDivider(startIndent = CloudSpacing.none)
                    }
                }
            }
        },
        confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = download) { Text("下载") } },
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("关闭") } },
    )
}

@Composable
internal fun DownloadDestinationSheet(model: CloudModel, choose: () -> Unit, start: () -> Unit) {
    CloudSheet({ model.pendingDownloads = null }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.xs).padding(bottom = CloudSpacing.xl)) {
            Text("下载到设备", style = CloudType.titleLarge, color = CloudColors.primary)
            Text(
                "已选 ${model.pendingDownloads.orEmpty().size} 个项目" +
                    if (model.pendingDownloads.orEmpty().mixed) " · 按百度网盘和 115 网盘分目录保存" else "",
                style = CloudType.bodySmall,
                color = CloudMuted,
                modifier = Modifier.padding(top = CloudSpacing.compact, bottom = CloudSpacing.smallIcon),
            )
            CloudCard(
                cornerRadius = CloudRadius.task,
                containerColor = CloudColors.cardSurfaceMuted,
                pressFeedback = PressFeedbackType.Sink,
                onClick = choose,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(CloudSpacing.control),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                ) {
                    CloudIconBadge(
                        "folder",
                        CloudColors.folder,
                        CloudColors.folderContainer,
                        boxSize = CloudSpacing.tileIcon,
                        iconSize = CloudSpacing.inset,
                        cornerRadius = CloudRadius.md,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.stroke)) {
                        Text("保存位置", style = CloudType.labelSmall, color = CloudMuted)
                        Text(
                            model.downloadFolderName,
                            style = CloudType.bodyMedium,
                            color = CloudColors.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CloudPillTag("更改", CloudBlue, MiuixTheme.colorScheme.primaryContainer)
                }
            }
            Spacer(Modifier.height(CloudSpacing.smallIcon))
            ActionButton(
                onClick = { if (model.downloadTree.isBlank()) choose() else start() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (model.downloadTree.isBlank()) "选择下载目录" else "开始下载",
                    style = CloudType.labelLarge,
                )
            }
        }
    }
}

@Composable
internal fun FileSelectionTopBar(
    model: CloudModel,
    defaultWindowInsetsPadding: Boolean = false,
) {
    SmallTopAppBar(
        title = "已选 ${model.selected.size} 项",
        color = CloudBg,
        defaultWindowInsetsPadding = defaultWindowInsetsPadding,
        navigationIcon = {
            IconButton(
                onClick = { model.selected = emptySet() },
                modifier = Modifier.padding(start = CloudSpacing.sm).semantics { contentDescription = "退出多选" },
            ) {
                CloudIcon("close", CloudColors.primary, CloudSpacing.icon)
            }
        },
        modifier = Modifier.testTag("compactTopBar"),
    )
}

@Composable
internal fun SelectionActionBar(
    model: CloudModel,
    action: (String, List<Node>) -> Unit,
    navigationPadding: Boolean = false,
) {
    var more by remember { mutableStateOf(false) }
    val nodes = model.selection()
    LaunchedEffect(model.selected) { more = false }
    Column(
        Modifier.fillMaxWidth()
            .then(if (navigationPadding) Modifier.navigationBarsPadding() else Modifier)
            .testTag("selectionActionBar"),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = CloudSpacing.navigation)
                .padding(horizontal = CloudSpacing.compact),
        ) {
            listOf(
                Triple("copy", "copy", "复制"),
                Triple("move", "move", "移动"),
                Triple("selectAll", "select", "全选"),
                Triple("invert", "transfer", "反选"),
                Triple("more", "more", "更多"),
            ).forEach { (id, icon, label) ->
                Box(Modifier.weight(1f)) {
                    val blocked = nodes.mixed && id in setOf("copy", "move")
                    val tint = CloudBlue
                    Column(
                        Modifier.fillMaxWidth()
                            .alpha(if (blocked) .38f else 1f)
                            .clip(CloudShape.md)
                            .pressable(enabled = !model.busy && nodes.isNotEmpty()) {
                                when (id) {
                                    "selectAll" -> model.selectDisplayedFiles()
                                    "invert" -> model.selectDisplayedFiles(invert = true)
                                    "more" -> more = true
                                    else -> action(id, nodes)
                                }
                            }
                            .padding(vertical = CloudSpacing.sm)
                            .semantics { contentDescription = "已选文件$label" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.stroke),
                    ) {
                        CloudIcon(icon, if (model.busy) CloudMuted else tint, CloudSpacing.icon)
                        Text(
                            label,
                            color = if (model.busy) CloudMuted else tint,
                            style = CloudType.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    if (id == "more") {
                        FileActionsMenu(
                            nodes = nodes,
                            expanded = more && !model.busy,
                            close = { more = false },
                            action = { name ->
                                more = false
                                action(name, nodes)
                            },
                            select = { more = false },
                            overflowOnly = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FileActionsMenu(
    nodes: List<Node>,
    expanded: Boolean,
    close: () -> Unit,
    action: (String) -> Unit,
    select: (() -> Unit)? = null,
    overflowOnly: Boolean = false,
    zoomLabel: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
) {
    if (!expanded || nodes.isEmpty()) return
    val single = nodes.singleOrNull()
    val palette = CloudColors
    CloudSheet(close) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CloudSpacing.xs)
                .padding(bottom = CloudSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            ) {
                if (single != null) {
                    val (icon, tint, background) = palette.fileBadge(single)
                    CloudIconBadge(icon, tint, background)
                } else {
                    CloudIconBadge("select", CloudBlue, palette.selectedSurface)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    Text(
                        single?.name ?: "已选 ${nodes.size} 项",
                        style = CloudType.titleMedium,
                        color = palette.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (single != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProviderBadge(CloudProvider.from(single.provider))
                            Text(
                                if (single.directory) "文件夹" else "${bytes(single.size)} · ${date(single.modified)}",
                                style = CloudType.bodySmall,
                                color = CloudMuted,
                            )
                        }
                    } else {
                        val totalBytes = remember(nodes) { nodes.filterNot { it.directory }.sumOf { it.size } }
                        val summary = if (nodes.mixed) "跨网盘 · 共 ${nodes.size} 个项目"
                        else "${CloudProvider.from(nodes.first().provider).label} · 共 ${nodes.size} 个项目"
                        Text(
                            if (totalBytes > 0) "$summary · ${bytes(totalBytes)}" else summary,
                            style = CloudType.bodySmall,
                            color = CloudMuted,
                        )
                    }
                }
                headerAction?.invoke()
            }
            val quickActions = buildList {
                add(Triple("download", "download" to "下载", CloudBlue to palette.selectedSurface))
                add(Triple("share", "share" to "分享", palette.archive to palette.archiveContainer))
                if (overflowOnly) {
                    if (single != null) {
                        add(Triple("rename", "rename" to "重命名", palette.image to palette.imageContainer))
                        add(Triple("info", "info" to "详细信息", palette.document to palette.documentContainer))
                    }
                } else {
                    add(Triple("move", "move" to "移动", palette.folder to palette.folderContainer))
                    add(Triple("copy", "copy" to "复制", palette.document to palette.documentContainer))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                quickActions.forEach { (id, iconLabel, colors) ->
                    val (icon, label) = iconLabel
                    val blocked = nodes.mixed && id in setOf("move", "copy", "share", "rename")
                    CloudCard(
                        cornerRadius = CloudRadius.md,
                        containerColor = palette.cardSurfaceMuted,
                        pressFeedback = PressFeedbackType.Sink,
                        onClick = { action(id) },
                        modifier = Modifier.weight(1f).alpha(if (blocked) .38f else 1f),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = CloudSpacing.md, horizontal = CloudSpacing.xs),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                        ) {
                            CloudIconBadge(
                                icon,
                                colors.first,
                                colors.second,
                                boxSize = CloudSpacing.handle,
                                iconSize = CloudSpacing.smallIcon,
                                cornerRadius = CloudRadius.sm,
                            )
                            Text(
                                label,
                                style = CloudType.labelMedium,
                                color = palette.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            val operations = buildList {
                if (zoomLabel != null)
                    add(Triple("zoom", "image" to zoomLabel, palette.image to palette.imageContainer))
                if (single != null && (single.video || single.audio))
                    add(Triple("play", "video" to "播放", palette.video to palette.videoContainer))
                if (single?.video == true)
                    add(Triple("compatible", "video" to "兼容播放", palette.warning to palette.warningContainer))
                if (single?.text == true)
                    add(Triple("preview", "document" to "预览文本", palette.document to palette.documentContainer))
                if (single == null || !overflowOnly) {
                    val label = if (single == null) "批量重命名" else "重命名"
                    add(Triple("rename", "rename" to label, palette.image to palette.imageContainer))
                }
                if (!overflowOnly) {
                    if (single != null)
                        add(Triple("info", "info" to "详细信息", palette.document to palette.documentContainer))
                    if (select != null)
                        add(Triple("select", "select" to "多选", CloudBlue to palette.selectedSurface))
                }
            }
            if (operations.isNotEmpty()) {
                CloudCard(
                    cornerRadius = CloudRadius.lg,
                    containerColor = palette.cardSurfaceMuted,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    operations.forEachIndexed { index, (id, iconLabel, colors) ->
                        val (icon, label) = iconLabel
                        val blocked = nodes.mixed && id == "rename"
                        ArrowPreference(
                            title = label,
                            modifier = Modifier.alpha(if (blocked) .38f else 1f),
                            startAction = {
                                Box(Modifier.padding(end = CloudSpacing.md)) {
                                    CloudIconBadge(
                                        icon,
                                        colors.first,
                                        colors.second,
                                        boxSize = CloudSpacing.xxl,
                                        iconSize = CloudSpacing.smallIcon,
                                        cornerRadius = CloudRadius.sm,
                                    )
                                }
                            },
                            onClick = { if (id == "select") select?.invoke() else action(id) },
                        )
                        if (index < operations.lastIndex) {
                            CloudInsetDivider(startIndent = CloudSpacing.toolbar + CloudSpacing.xs)
                        }
                    }
                }
            }
            CloudCard(
                cornerRadius = CloudRadius.lg,
                containerColor = palette.dangerContainer,
                borderColor = palette.danger.copy(alpha = 0.22f),
                pressFeedback = PressFeedbackType.Sink,
                onClick = { action("delete") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.control),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.CenterHorizontally),
                ) {
                    CloudIcon("delete", CloudRed, CloudSpacing.inset)
                    Text("删除", color = CloudRed, style = CloudType.labelLarge)
                }
            }
        }
    }
}
