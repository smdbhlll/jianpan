package dev.jianpan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.jianpan.core.*
import dev.jianpan.ui.*
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                ProviderIcon(provider)
                Text("${provider.label} · 登录")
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
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                )
                CloudTextField(
                    value = value,
                    monospace = true,
                    onValueChange = { value = it },
                    label = { Text("Cookie") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                )
                TextButton({
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let { value = it.toString() }
                }) { CloudIcon("copy", CloudBlue, CloudSpacing.inset); Text("粘贴 Cookie") }
            }
        },
        confirmButton = {
            ActionButton(enabled = value.isNotBlank(), busy = busy || submitted, modifier = Modifier.fillMaxWidth(),
                onClick = { submitted = true; connect(value) }) {
                Text("验证并登录")
            }
        },
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") } },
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
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val value = input.text
    val nameError = remember(value) { runCatching { validName(value) }.exceptionOrNull()?.message }
    CloudDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            CloudTextField(
                value = value,
                editing = input,
                onEdit = { input = it },
                onValueChange = {},
                singleLine = true,
                label = { Text(label) },
                isError = value.isNotBlank() && nameError != null,
                supportingText =
                    if (value.isNotBlank() && nameError != null) ({ Text(nameError) }) else null,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            ActionButton(modifier = Modifier.fillMaxWidth(), busy = busy, enabled = nameError == null, onClick = { done(value.trim()) }) {
                Text("确定")
            }
        },
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") } },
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
        sheet = true, sheetHeight = .75f,
        onDismissRequest = close,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    ProviderBadge(model.app.profile.provider)
                    Text(title, Modifier.weight(1f))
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
                        label = { Text(if (model.is115) "115 目录 ID 路径" else "网盘目录") },
                        supportingText =
                            if (input.trim() != path) ({ Text("点击“前往”加载输入的目录") }) else null,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            TextButton(
                                onClick = {
                                    runCatching { cloudPath(input) }
                                        .onSuccess {
                                            input = it
                                            if (path == it) retry++ else path = it
                                        }
                                        .onFailure { error = it.message.orEmpty() }
                                }
                            ) {
                                Text("前往")
                            }
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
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
                    IconButton(onClick = { retry++ }, enabled = !loading, modifier = Modifier.semantics { contentDescription = "刷新目录" }) {
                        CloudIcon("refresh", CloudMuted, CloudSpacing.inset)
                    }
                }
                if (error.isNotBlank()) {
                    Surface(
                        color = CloudColors.dangerContainer,
                        shape = CloudShape.sm,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(error, color = CloudColors.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { retry++ }, enabled = !loading) { Text("重试") }
                        }
                    }
                }
                if (!loading && error.isBlank() && folders.isEmpty())
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            "此目录没有子文件夹，可直接选择。",
                            color = CloudMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                else LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                ) {
                    items(folders, key = { it.identity }, contentType = { "folder" }) { n ->
                        Surface(
                            shape = CloudShape.md,
                            color = CloudColors.cardSurfaceMuted,
                            border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
                            modifier =
                                Modifier.fillMaxWidth().heightIn(min = CloudSpacing.fab).pressable {
                                    path = n.path
                                    input = path
                                },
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
                                    shape = CloudShape.sm,
                                )
                                Text(
                                    n.name,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                CloudIcon("chevron", CloudMuted, CloudSpacing.lg)
                            }
                        }
                    }
                }
                Text(
                    "目标路径：${model.api.displayPath(path)}",
                    style = MaterialTheme.typography.bodySmall,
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
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun FileInfoDialog(node: Node, close: () -> Unit, download: () -> Unit) {
    val context = LocalContext.current
    val rows =
        listOf(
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
        title = { Text("文件信息") },
        text = {
            Surface(
                shape = CloudShape.md,
                color = CloudColors.cardSurfaceMuted,
                border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(CloudSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                ) {
                    rows.forEach { (label, value) ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = value.isNotBlank() && value != "未提供") {
                            context.copyPlainText(label, value, "已复制$label")
                        }.heightIn(min = CloudSpacing.touch), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = CloudMuted,
                            )
                            Text(
                                value,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = download) { Text("下载") } },
        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = close) { Text("关闭") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadDestinationSheet(model: CloudModel, choose: () -> Unit, start: () -> Unit) {
    CloudSheet({ model.pendingDownloads = null }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.inset).padding(bottom = CloudSpacing.xl)) {
            Text("下载到设备", style = MaterialTheme.typography.titleLarge)
            Text(
                "已选 ${model.pendingDownloads.orEmpty().size} 个项目" +
                    if (model.pendingDownloads.orEmpty().mixed) " · 按百度网盘和 115 网盘分目录保存" else "",
                style = MaterialTheme.typography.bodySmall,
                color = CloudMuted,
                modifier = Modifier.padding(top = CloudSpacing.compact, bottom = CloudSpacing.smallIcon),
            )
            Surface(
                onClick = choose,
                shape = CloudShape.task,
                color = CloudColors.cardSurfaceMuted,
                border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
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
                        shape = CloudShape.md,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.stroke)) {
                        Text("保存位置", style = MaterialTheme.typography.labelSmall, color = CloudMuted)
                        Text(
                            model.downloadFolderName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CloudPillTag(
                        "更改",
                        CloudBlue,
                        MaterialTheme.colorScheme.primaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(CloudSpacing.smallIcon))
            ActionButton(
                onClick = { if (model.downloadTree.isBlank()) choose() else start() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (model.downloadTree.isBlank()) "选择下载目录" else "开始下载",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileSelectionTopBar(
    model: CloudModel,
    expandedHeight: Dp = CloudSpacing.touch,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
) {
    TopAppBar(
        title = {
            Text(
                "已选 ${model.selected.size} 项",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(
                onClick = { model.selected = emptySet() },
                modifier = Modifier.semantics { contentDescription = "退出多选" },
            ) {
                CloudIcon("close")
            }
        },
        expandedHeight = expandedHeight,
        windowInsets = windowInsets,
        modifier = Modifier.testTag("compactTopBar"),
        colors = TopAppBarDefaults.topAppBarColors(containerColor = CloudBg),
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
    Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (navigationPadding) Modifier.navigationBarsPadding() else Modifier)
                .testTag("selectionActionBar")
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.navigation).padding(horizontal = CloudSpacing.compact)) {
                listOf(
                        Triple("copy", "copy", "复制"),
                        Triple("move", "move", "移动"),
                        Triple("selectAll", "select", "全选"),
                        Triple("invert", "transfer", "反选"),
                        Triple("more", "more", "更多"),
                    )
                    .forEach { (id, icon, label) ->
                        Box(Modifier.weight(1f)) {
                            val blocked = nodes.mixed && id in setOf("copy", "move")
                            val tint = CloudBlue
                            Column(
                                Modifier.fillMaxWidth()
                                    .alpha(if (blocked) .38f else 1f)
                                    .clip(CloudShape.md)
                                    .clickable(enabled = !model.busy && nodes.isNotEmpty()) {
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
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                            if (id == "more")
                                FileActionsMenu(
                                    nodes,
                                    more && !model.busy,
                                    { more = false },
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
    select: () -> Unit,
    overflowOnly: Boolean = false,
) {
    if (!expanded || nodes.isEmpty()) return
    val single = nodes.singleOrNull()
    val palette = CloudColors
    CloudSheet(close) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = CloudSpacing.inset).padding(bottom = CloudSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
                if (single != null) {
                    val (icon, tint, background) = palette.fileBadge(single)
                    CloudIconBadge(icon, tint, background)
                } else {
                    CloudIconBadge("select", CloudBlue, palette.selectedSurface)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                    Text(single?.name ?: "已选 ${nodes.size} 项", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (single != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            ProviderBadge(CloudProvider.from(single.provider))
                            Text(if (single.directory) "文件夹" else "${bytes(single.size)} · ${date(single.modified)}", style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                        }
                    } else {
                        val totalBytes = remember(nodes) { nodes.filterNot { it.directory }.sumOf { it.size } }
                        val summary = if (nodes.mixed) "跨网盘 · 共 ${nodes.size} 个项目"
                            else "${CloudProvider.from(nodes.first().provider).label} · 共 ${nodes.size} 个项目"
                        Text(if (totalBytes > 0) "$summary · ${bytes(totalBytes)}" else summary,
                            style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                    }
                }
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
                    val blocked = nodes.mixed && id in setOf("move", "copy", "share") || id == "rename" && single == null
                    Surface(
                        shape = CloudShape.md,
                        color = palette.cardSurfaceMuted,
                        border = BorderStroke(CloudSpacing.hairline, palette.cardBorder),
                        modifier = Modifier.weight(1f).alpha(if (blocked) .38f else 1f)
                            .clip(CloudShape.md).pressable { action(id) },
                    ) {
                        Column(
                            Modifier.padding(vertical = CloudSpacing.md, horizontal = CloudSpacing.xs),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                        ) {
                            CloudIconBadge(icon, colors.first, colors.second, boxSize = CloudSpacing.handle, iconSize = CloudSpacing.smallIcon, shape = CloudShape.sm)
                            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            val operations = buildList {
                if (single != null && (single.video || single.audio))
                    add(Triple("play", "video" to "播放", palette.video to palette.videoContainer))
                if (single?.video == true)
                    add(Triple("compatible", "video" to "兼容播放", palette.warning to palette.warningContainer))
                if (single?.text == true)
                    add(Triple("preview", "document" to "预览文本", palette.document to palette.documentContainer))
                if (!overflowOnly) {
                    add(Triple("rename", "rename" to "重命名", palette.image to palette.imageContainer))
                    if (single != null)
                        add(Triple("info", "info" to "详细信息", palette.document to palette.documentContainer))
                    add(Triple("select", "select" to "多选", CloudBlue to palette.selectedSurface))
                }
            }
            if (operations.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth()
                        .clip(CloudShape.lg)
                        .background(palette.cardSurfaceMuted, CloudShape.lg)
                        .border(CloudSpacing.hairline, palette.cardBorder, CloudShape.lg),
                ) {
                    operations.forEachIndexed { index, (id, iconLabel, colors) ->
                        val (icon, label) = iconLabel
                        val blocked = nodes.mixed && id == "copy" || id == "rename" && single == null
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = CloudSpacing.toolbar)
                                .alpha(if (blocked) .38f else 1f)
                                .pressable { if (id == "select") select() else action(id) }
                                .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                        ) {
                            CloudIconBadge(icon, colors.first, colors.second, boxSize = CloudSpacing.xxl, iconSize = CloudSpacing.smallIcon, shape = CloudShape.sm)
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.primary)
                            CloudIcon("chevron", CloudMuted, CloudSpacing.lg)
                        }
                        if (index < operations.lastIndex) CloudInsetDivider(startIndent = CloudSpacing.toolbar + CloudSpacing.xs)
                    }
                }
            }
            Surface(
                shape = CloudShape.lg,
                color = palette.dangerContainer,
                border = BorderStroke(CloudSpacing.hairline, palette.danger.copy(alpha = 0.22f)),
                modifier = Modifier.fillMaxWidth().clip(CloudShape.lg).pressable { action("delete") },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.control),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm, Alignment.CenterHorizontally),
                ) {
                    CloudIcon("delete", CloudRed, CloudSpacing.inset)
                    Text("删除", color = CloudRed, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
