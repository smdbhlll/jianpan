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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import kotlinx.coroutines.CancellationException

@Composable
fun CookieDialog(
    close: () -> Unit,
    provider: CloudProvider =
        (LocalContext.current.applicationContext as CloudApp).profile.provider,
    connect: (String) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    CloudDialog(
        onDismissRequest = close,
        title = {
            Text(if (provider == CloudProvider.CLOUD115) "使用 CK 登录 115" else "使用 CK / Cookie 登录")
        },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    onValueChange = { value = it },
                    label = { Text("Cookie") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                )
            }
        },
        confirmButton = {
            FilledTonalButton(enabled = value.isNotBlank(), onClick = { connect(value) }) {
                Text("连接")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun InputDialog(
    title: String,
    label: String,
    initial: String,
    close: () -> Unit,
    done: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    val nameError = remember(value) { runCatching { validName(value) }.exceptionOrNull()?.message }
    CloudDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            CloudTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text(label) },
                isError = value.isNotBlank() && nameError != null,
                supportingText =
                    if (value.isNotBlank() && nameError != null) ({ Text(nameError) }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            FilledTonalButton(enabled = nameError == null, onClick = { done(value.trim()) }) {
                Text("确定")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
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
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(
                Modifier.cloudLoadingEdge(loading).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            path = "/"
                            input = path
                        }
                    ) {
                        Text("根目录")
                    }
                    if (path != "/")
                        TextButton(
                            onClick = {
                                path = parentPath(path)
                                input = path
                            }
                        ) {
                            Text("上级目录")
                        }
                    TextButton(onClick = { retry++ }, enabled = !loading) { Text("刷新") }
                }
                if (error.isNotBlank()) {
                    Surface(
                        color = CloudColors.dangerContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(error, color = CloudColors.danger, fontSize = 12.sp)
                            TextButton(onClick = { retry++ }, enabled = !loading) {
                                Text("重试加载目录")
                            }
                        }
                    }
                }
                if (!loading && error.isBlank() && folders.isEmpty())
                    Text(
                        "此目录没有子文件夹，可直接选择。",
                        color = CloudMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                LazyColumn(
                    Modifier.heightIn(max = 240.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(folders, key = { it.path }) { n ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CloudColors.cardSurfaceMuted,
                            border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                            modifier =
                                Modifier.fillMaxWidth().clickable {
                                    path = n.path
                                    input = path
                                },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CloudIconBadge(
                                    "folder",
                                    CloudColors.folder,
                                    CloudColors.folderContainer,
                                    boxSize = 32.dp,
                                    iconSize = 17.dp,
                                    shape = RoundedCornerShape(9.dp),
                                )
                                Text(
                                    n.name,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                CloudIcon("chevron", CloudMuted, 16.dp)
                            }
                        }
                    }
                }
                Text(
                    "选择后保存到：${model.api.displayPath(path)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = !loading && error.isBlank() && loadedPath == path && input.trim() == path,
                modifier = Modifier.semantics { contentDescription = "确认选择目录" },
                onClick = {
                    if (owner.isNotBlank() && owner == model.app.session.accountId()) done(path)
                    else error = "账号已变化，请重新选择目录"
                },
            ) {
                Text("选择此目录")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun FileInfoDialog(node: Node, close: () -> Unit, download: () -> Unit) {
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
        title = { Text("文件信息") },
        text = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CloudColors.cardSurfaceMuted,
                border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rows.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            HorizontalDivider(
                                thickness = 0.75.dp,
                                color = CloudColors.cardBorder.copy(alpha = 0.7f),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
        confirmButton = { FilledTonalButton(onClick = download) { Text("下载") } },
        dismissButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadDestinationSheet(model: CloudModel, choose: () -> Unit, start: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { model.pendingDownloads = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CloudColors.cardSurface,
        sheetMaxWidth = 640.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("下载到设备", style = MaterialTheme.typography.titleLarge)
            Text(
                "已选 " + model.pendingDownloads.orEmpty().size + " 个项目",
                style = MaterialTheme.typography.bodySmall,
                color = CloudMuted,
                modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
            )
            Surface(
                onClick = choose,
                shape = RoundedCornerShape(16.dp),
                color = CloudColors.cardSurfaceMuted,
                border = BorderStroke(0.85.dp, CloudColors.cardBorder),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CloudIconBadge(
                        "folder",
                        CloudColors.folder,
                        CloudColors.folderContainer,
                        boxSize = 40.dp,
                        iconSize = 20.dp,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { if (model.downloadTree.isBlank()) choose() else start() },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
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
    expandedHeight: Dp = 48.dp,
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
        actions = {
            TextButton(onClick = { model.selectDisplayedFiles() }) {
                Text("全选", maxLines = 1)
            }
            TextButton(onClick = { model.selectDisplayedFiles(invert = true) }) {
                Text("反选", maxLines = 1)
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
    Surface(color = CloudColors.navSurface) {
        Column(
            Modifier.fillMaxWidth()
                .cloudLoadingEdge(model.busy)
                .then(if (navigationPadding) Modifier.navigationBarsPadding() else Modifier)
                .testTag("selectionActionBar")
        ) {
            HorizontalDivider(thickness = 0.75.dp, color = CloudColors.cardBorder)
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 6.dp)) {
                listOf(
                        Triple("download", "download", "下载"),
                        Triple("share", "share", "分享"),
                        Triple("move", "move", "移动"),
                        Triple("delete", "delete", "删除"),
                        Triple("more", "more", "更多"),
                    )
                    .forEach { (id, icon, label) ->
                        Box(Modifier.weight(1f)) {
                            val tint = if (id == "delete") CloudRed else CloudBlue
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !model.busy && nodes.isNotEmpty()) {
                                        if (id == "more") more = true else action(id, nodes)
                                    }
                                    .padding(vertical = 8.dp)
                                    .semantics { contentDescription = "已选文件$label" },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                CloudIcon(icon, if (model.busy) CloudMuted else tint, 21.dp)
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
    val single = nodes.singleOrNull()
    CloudDropdownMenu(expanded && nodes.isNotEmpty(), close) {
        Text(
            single?.name ?: "已选 ${nodes.size} 项",
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        HorizontalDivider(thickness = 0.75.dp, color = CloudColors.cardBorder)
        val operations =
            buildList<Triple<String, String, String>> {
                add(Triple("download", "download", "下载"))
                add(Triple("share", "share", "分享"))
                if (single != null && (single.video || single.audio))
                    add(Triple("play", "video", "播放"))
                if (single?.text == true) add(Triple("preview", "file", "预览文本"))
                if (single?.video == true) add(Triple("compatible", "video", "兼容播放"))
                if (single != null) add(Triple("rename", "rename", "重命名"))
                add(Triple("move", "move", "移动"))
                add(Triple("copy", "copy", "复制"))
                if (single != null) add(Triple("info", "info", "详细信息"))
                add(Triple("select", "check", "多选"))
                add(Triple("delete", "delete", "删除"))
            }
        operations.forEach { (id, icon, label) ->
            if (overflowOnly && id in setOf("download", "share", "move", "delete", "select"))
                return@forEach
            if (id == "delete") HorizontalDivider(thickness = 0.75.dp, color = CloudColors.cardBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        label,
                        color =
                            if (id == "delete") CloudRed else MaterialTheme.colorScheme.onSurface,
                    )
                },
                leadingIcon = {
                    CloudIcon(icon, if (id == "delete") CloudRed else CloudMuted, 19.dp)
                },
                onClick = { if (id == "select") select() else action(id) },
            )
        }
    }
}
