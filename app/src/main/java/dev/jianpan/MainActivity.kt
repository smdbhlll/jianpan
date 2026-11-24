package dev.jianpan

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model: CloudModel by viewModels()
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        applyCloudWindowTheme()
        super.onCreate(savedInstanceState)
        enableCloudEdgeToEdge()
        if (savedInstanceState != null) incoming = savedInstanceState.getString("pendingIncoming")
        else if (acceptIntent(intent)) {
            finish()
            return
        }
        setContent { CloudScreen(model, incoming) { incoming = null } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        model.syncSession()
    }

    private fun acceptIntent(intent: Intent): Boolean {
        val value =
            when (intent.action) {
                Intent.ACTION_VIEW ->
                    intent.dataString ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                Intent.ACTION_PROCESS_TEXT ->
                    intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                        ?: intent.dataString
                else ->
                    intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: intent.dataString
            } ?: return false
        if (intent.data?.scheme.equals("magnet", true) || CloudDownloadLink.looksLikeLink(value)) {
            startActivity(Intent(intent).setClass(this, CloudDownloadActivity::class.java))
            return true
        }
        val link = runCatching {
            ShareLink.parse(value)
        }
            .getOrElse {
                model.error = it.message ?: "分享链接无效"
                return false
            }
        (application as CloudApp).ensureProvider(link.provider)
        model.syncSession()
        incoming = value
        return false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        model.saveBrowseState()
        outState.putString("pendingIncoming", incoming)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        model.saveBrowseState()
        super.onStop()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudScreen(model: CloudModel, incoming: String?, consume: () -> Unit) {
    // Key the remembered dialog state itself, not only the rendered children.
    var accountLogin by remember { mutableStateOf(false) }
    var resourceProfile by rememberSaveable { mutableStateOf("") }
    var resourceLink by rememberSaveable { mutableStateOf<String?>(null) }
    key(model.app.profile.id) {
        CloudScreenContent(model, incoming, consume, accountLogin, { accountLogin = it },
            resourceLink.takeIf { model.app.profile.id == resourceProfile }, { resourceLink = null },
        ) { target, link ->
            if (target != model.app.profile.id) model.switchProfile(target)
            resourceProfile = target
            resourceLink = link
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudScreenContent(
    model: CloudModel,
    incoming: String?,
    consume: () -> Unit,
    accountLogin: Boolean,
    requestAccountLogin: (Boolean) -> Unit,
    resourceLink: String?,
    consumeResource: () -> Unit,
    routeResource: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val managementOwner = model.app.session.accountId()
    var managementPage by
        rememberSaveable(model.app.profile.id, managementOwner) {
            mutableStateOf<ManagementPage?>(null)
        }
    val settingsList = rememberLazyListState()
    LaunchedEffect(model.page) { if (model.page != 2) managementPage = null }
    val snackbar = remember { SnackbarHostState() }
    var more by remember { mutableStateOf(false) }
    var morePage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model.page, model.path, model.searching) {
        more = false
        morePage = null
    }
    val barState = rememberTopAppBarState()
    val scrollBehavior =
        TopAppBarDefaults.enterAlwaysScrollBehavior(
            barState,
            canScroll = { !model.searching && model.selected.isEmpty() },
        )
    LaunchedEffect(
        model.page,
        model.searching,
        model.path,
        model.filter,
        model.selected.isNotEmpty(),
    ) {
        barState.heightOffset = 0f
        barState.contentOffset = 0f
    }
    var cookieDialog by remember { mutableStateOf(false) }
    var cloudDownload by rememberSaveable { mutableStateOf<String?>(null) }
    var searchSave by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudRequestVersion by rememberSaveable { mutableIntStateOf(0) }
    fun openCloudDownload(link: String) {
        cloudRequestVersion++
        cloudDownload = link
    }
    var newFolder by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Node?>(null) }
    var deletion by remember { mutableStateOf<List<Node>?>(null) }
    var destination by remember { mutableStateOf<Pair<String, List<Node>>?>(null) }
    var sharing by remember { mutableStateOf<List<Node>?>(null) }
    var openLink by rememberSaveable { mutableStateOf<String?>(null) }
    var switchResource by rememberSaveable { mutableStateOf<String?>(null) }
    val login =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == android.app.Activity.RESULT_OK) model.verify()
        }
    fun officialShare(text: String, code: String = "", verifyBaidu: Boolean = false) {
        runCatching {
            val link = ShareLink.parse(text)
            val uri = Uri.parse(link.url).buildUpon().apply {
                val password = code.ifBlank { link.password }
                if (password.isNotBlank()) appendQueryParameter(if (link.provider == CloudProvider.CLOUD115) "password" else "pwd", password)
            }.build()
            if (verifyBaidu && link.provider == CloudProvider.BAIDU) {
                login.launch(Intent(context, LoginActivity::class.java).putExtra("shareUrl", uri.toString()))
            } else {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                    selector = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/"))
                })
            }
        }.onFailure { model.error = if (it is android.content.ActivityNotFoundException) "没有可用的浏览器，请复制链接在官方端查看" else requestError(it, "无法打开官方分享页") }
    }
    fun requestResource(value: String, provider: CloudProvider) {
        if (provider == model.app.profile.provider) routeResource(model.app.profile.id, value)
        else switchResource = value
    }
    LaunchedEffect(resourceLink, model.hasSession) {
        if (resourceLink != null && model.hasSession && resourceLink.startsWith("magnet:")) {
            searchSave = resourceLink
            consumeResource()
        }
    }
    var details by remember { mutableStateOf<Node?>(null) }
    var textPreview by remember { mutableStateOf<Node?>(null) }
    var picture by remember { mutableStateOf<Node?>(null) }
    var exportTask by remember { mutableStateOf<Transfer?>(null) }
    val downloadFolderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) model.chooseDownloadTree(uri)
        }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val upload =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
            if (list.isNotEmpty()) model.upload(list)
        }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream")
        ) { uri ->
            val task = exportTask
            if (uri != null && task != null) model.export(task, uri)
            exportTask = null
        }
    fun doLogin() {
        if (model.is115) cookieDialog = true
        else login.launch(Intent(context, LoginActivity::class.java))
    }
    LaunchedEffect(accountLogin) {
        if (accountLogin) {
            doLogin()
            requestAccountLogin(false)
        }
    }
    fun action(name: String, nodes: List<Node>) {
        when (name) {
            "rename" -> rename = nodes.singleOrNull()
            "delete" -> deletion = nodes
            "copy",
            "move" -> destination = name to nodes
            "share" -> sharing = nodes
            "download" -> {
                model.download(nodes)
            }
            "preview" -> textPreview = nodes.singleOrNull()
            "info" -> details = nodes.singleOrNull()
            "compatible" -> nodes.singleOrNull()?.let { model.play(it, true) }
            "play" -> nodes.singleOrNull()?.let { model.play(it) }
        }
    }
    LaunchedEffect(incoming) {
        if (incoming != null) {
            managementPage = null
            if (model.is115 && CloudDownloadLink.looksLikeLink(incoming))
                runCatching { CloudDownloadLink.fromText(incoming) }
                    .onSuccess { openCloudDownload(it.url) }
                    .onFailure { model.error = it.message ?: "下载链接无效" }
            else {
                consumeResource()
                model.closeShare()
                openLink = incoming
            }
            consume()
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { model.message }
            .collect { text ->
                if (text.isNotBlank()) {
                    model.message = ""
                    snackbar.showSnackbar(text)
                }
            }
    }
    BackHandler(
        enabled =
            model.selected.isNotEmpty() ||
                model.searching ||
                model.path != "/" && model.page == 0 ||
                model.page == 3
    ) {
        when {
            model.selected.isNotEmpty() -> model.selected = emptySet()
            model.searching -> model.closeSearch()
            model.page == 3 -> model.page = 0
            else -> model.browse(parentPath(model.path))
        }
    }
    CloudTheme {
        key(model.app.profile.id) {
            Box(Modifier.fillMaxSize().background(CloudBg)) {
                AnimatedVisibility(
                    visible = !model.searching && managementPage == null,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(120)),
                ) {
                    Scaffold(
                        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                        containerColor = CloudBg,
                        topBar = {
                            CollapsingSearchHeader(barState, model.page == 3) {
                                if (model.page == 0 && model.selected.isNotEmpty()) {
                                    FileSelectionTopBar(model)
                                } else TopAppBar(
                                    title = {
                                        Text(
                                            if (model.page == 0) "我的网盘"
                                            else
                                                when (model.page) {
                                                    1 -> "传输"
                                                    2 -> "设置"
                                                    3 -> "资源搜索"
                                                    else -> "我的网盘"
                                                },
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 20.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    expandedHeight = 48.dp,
                                    windowInsets =
                                        if (model.page == 3) WindowInsets(0, 0, 0, 0)
                                        else TopAppBarDefaults.windowInsets,
                                    scrollBehavior = if (model.page == 3) null else scrollBehavior,
                                    modifier = Modifier.testTag("compactTopBar"),
                                    colors =
                                        TopAppBarDefaults.topAppBarColors(
                                            containerColor = CloudBg,
                                            scrolledContainerColor = CloudBg,
                                        ),
                                    actions = {
                                        if (model.page == 0)
                                            IconButton(
                                                onClick = {
                                                    model.beginSearch()
                                                },
                                                modifier =
                                                    Modifier.semantics {
                                                        contentDescription = "搜索文件"
                                                    },
                                            ) {
                                                CloudIcon("search")
                                            }
                                        Box {
                                            IconButton(
                                                onClick = {
                                                    morePage = null
                                                    more = true
                                                },
                                                modifier =
                                                    Modifier.semantics {
                                                        contentDescription = "更多操作"
                                                    },
                                            ) {
                                                CloudIcon("more")
                                            }
                                            CloudDropdownMenu(
                                                expanded = more,
                                                onDismissRequest = { more = false },
                                                pageKey = morePage,
                                            ) {
                                                when (morePage) {
                                                    "sort" -> {
                                                        CloudMenuBack("排序方式") { morePage = null }
                                                        Row(
                                                            Modifier.fillMaxWidth()
                                                                .toggleable(
                                                                    value =
                                                                        model.onlyCurrentFolderSort,
                                                                    role = Role.Switch,
                                                                    onValueChange =
                                                                        model::
                                                                            setOnlyCurrentFolderSort,
                                                                )
                                                                .padding(
                                                                    horizontal = 16.dp,
                                                                    vertical = 4.dp,
                                                                ),
                                                            verticalAlignment =
                                                                Alignment.CenterVertically,
                                                            horizontalArrangement =
                                                                Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            Text("仅当前文件夹", Modifier.weight(1f))
                                                            Switch(
                                                                model.onlyCurrentFolderSort,
                                                                onCheckedChange = null,
                                                            )
                                                        }
                                                        if (model.onlyCurrentFolderSort) {
                                                            Row(
                                                                Modifier.fillMaxWidth()
                                                                    .toggleable(
                                                                        value =
                                                                            model
                                                                                .sortIncludesChildren,
                                                                        role = Role.Switch,
                                                                        onValueChange =
                                                                            model::
                                                                                setSortIncludesChildren,
                                                                    )
                                                                    .padding(
                                                                        horizontal = 16.dp,
                                                                        vertical = 4.dp,
                                                                    ),
                                                                verticalAlignment =
                                                                    Alignment.CenterVertically,
                                                                horizontalArrangement =
                                                                    Arrangement.spacedBy(8.dp),
                                                            ) {
                                                                Text(
                                                                    "同时应用于子文件夹",
                                                                    Modifier.weight(1f),
                                                                )
                                                                Switch(
                                                                    model.sortIncludesChildren,
                                                                    onCheckedChange = null,
                                                                )
                                                            }
                                                        }
                                                        CloudMenuNote(model.sortSourceDescription)
                                                        HorizontalDivider(
                                                            color =
                                                                MaterialTheme.colorScheme
                                                                    .outlineVariant
                                                        )
                                                        listOf("按名称", "按修改时间", "按大小")
                                                            .forEachIndexed { i, label ->
                                                                CloudMenuChoice(
                                                                    label +
                                                                        if (model.sort == i)
                                                                            (if (
                                                                                model.sortDescending
                                                                            )
                                                                                " ↓"
                                                                            else " ↑")
                                                                        else "",
                                                                    model.sort == i,
                                                                ) {
                                                                    model.changeSort(i)
                                                                }
                                                            }
                                                        CloudMenuNote("再次点击已选项切换升降序")
                                                    }
                                                    "filter" -> {
                                                        CloudMenuBack("筛选文件类型") { morePage = null }
                                                        listOf("全部", "视频", "音频", "图片", "其他")
                                                            .forEachIndexed { i, label ->
                                                                CloudMenuChoice(
                                                                    label,
                                                                    model.filter == i,
                                                                ) {
                                                                    model.filter = i
                                                                    more = false
                                                                }
                                                            }
                                                    }
                                                    else -> {
                                                        if (
                                                            model.page == 0 && model.account != null
                                                        ) {
                                                            CloudMenuLink(
                                                                "筛选文件类型",
                                                                listOf(
                                                                    "全部",
                                                                    "视频",
                                                                    "音频",
                                                                    "图片",
                                                                    "其他",
                                                                )[model.filter],
                                                            ) {
                                                                morePage = "filter"
                                                            }
                                                            CloudMenuLink(
                                                                "排序方式 " +
                                                                    if (model.sortDescending) "↓"
                                                                    else "↑",
                                                                listOf("按名称", "按修改时间", "按大小")[
                                                                    model.sort] +
                                                                    if (model.onlyCurrentFolderSort)
                                                                        " · 仅当前文件夹"
                                                                    else "",
                                                            ) {
                                                                morePage = "sort"
                                                            }
                                                            DropdownMenuItem(
                                                                text = { Text("新建文件夹") },
                                                                leadingIcon = {
                                                                    CloudIcon(
                                                                        "folder",
                                                                        CloudMuted,
                                                                        20.dp,
                                                                    )
                                                                },
                                                                onClick = {
                                                                    more = false
                                                                    newFolder = true
                                                                },
                                                            )
                                                            DropdownMenuItem(
                                                                text = { Text("上传文件") },
                                                                leadingIcon = {
                                                                    CloudIcon(
                                                                        "upload",
                                                                        CloudMuted,
                                                                        20.dp,
                                                                    )
                                                                },
                                                                onClick = {
                                                                    more = false
                                                                    upload.launch(arrayOf("*/*"))
                                                                },
                                                            )
                                                        }
                                                        if (model.is115 && model.account != null)
                                                            DropdownMenuItem(
                                                                text = { Text("115 云下载") },
                                                                leadingIcon = {
                                                                    CloudIcon(
                                                                        "download",
                                                                        CloudMuted,
                                                                        20.dp,
                                                                    )
                                                                },
                                                                onClick = {
                                                                    more = false
                                                                    openCloudDownload("")
                                                                },
                                                            )
                                                        DropdownMenuItem(
                                                            text = { Text("打开分享链接") },
                                                            leadingIcon = {
                                                                CloudIcon(
                                                                    "share",
                                                                    CloudMuted,
                                                                    20.dp,
                                                                )
                                                            },
                                                            onClick = {
                                                                more = false
                                                                openLink = ""
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                )
                                if (model.page == 3) ResourceSearchControls(model.resourceSearch, model.magnetSearch)
                            }
                        },
                        bottomBar = {
                            if (model.page == 0 && model.selected.isNotEmpty()) {
                                SelectionActionBar(model, ::action, navigationPadding = true)
                            } else CloudNavigation(model.page) { model.page = it }
                        },
                    ) { padding ->
                        Box(
                            Modifier.fillMaxSize().padding(padding),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Box(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize()) {
                                when (model.page) {
                                    0 ->
                                        FilesScreen(
                                            model,
                                            login = { doLogin() },
                                            cookie = { cookieDialog = true },
                                            open = { n ->
                                                when {
                                                    n.directory -> model.browse(n.path)
                                                    n.video || n.audio -> model.play(n)
                                                    n.image -> picture = n
                                                    n.text -> textPreview = n
                                                    else -> details = n
                                                }
                                            },
                                            action = ::action,
                                        )
                                    1 ->
                                        TransfersScreen(model) { t ->
                                            exportTask = t
                                            export.launch(t.node.name)
                                        }
                                    2 ->
                                        SettingsScreen(
                                            model,
                                            { doLogin() },
                                            { cookieDialog = true },
                                            {
                                                downloadFolderPicker.launch(
                                                    DocumentDownloads.initialLocation(
                                                        model.downloadTree
                                                    )
                                                )
                                            },
                                            { provider ->
                                                model.addAccount(provider)
                                                requestAccountLogin(true)
                                            },
                                            settingsList,
                                            { managementPage = it },
                                        )
                                    3 -> if (model.resourceSearch.tab == ResourceTab.MAGNET)
                                        MagnetSearchScreen(
                                            model.magnetSearch,
                                            save = { requestResource(it, CloudProvider.CLOUD115) },
                                        )
                                    else ResourceSearchScreen(model.resourceSearch) { requestResource(it.text, it.link.provider) }
                                }
                            }
                        }
                    }
                }
                when (managementPage) {
                    ManagementPage.RECYCLE -> RecycleBinScreen(model) { managementPage = null }
                    ManagementPage.OFFLINE -> OfflineTasksScreen(model) { managementPage = null }
                    null -> Unit
                }
                AnimatedVisibility(
                    visible = model.searching && managementPage == null,
                    enter = slideInVertically(tween(300)) { -it } + fadeIn(tween(180)),
                    exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(150)),
                ) {
                    SearchScreen(
                        model,
                        close = { model.closeSearch() },
                        open = { n ->
                            when {
                                n.directory -> model.browse(n.path)
                                n.video || n.audio -> model.play(n)
                                n.image -> picture = n
                                n.text -> textPreview = n
                                else -> details = n
                            }
                        },
                        action = ::action,
                    )
                }
                SnackbarHost(
                    snackbar,
                    Modifier.align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(bottom = if (model.searching) 8.dp else 60.dp),
                )
                if (model.pendingDownloads != null)
                    DownloadDestinationSheet(
                        model,
                        choose = {
                            downloadFolderPicker.launch(
                                DocumentDownloads.initialLocation(model.downloadTree)
                            )
                        },
                        start = {
                            if (Build.VERSION.SDK_INT >= 33)
                                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            model.confirmDownload()
                        },
                    )
                switchResource?.let { value ->
                    val target = if (value.startsWith("magnet:")) CloudProvider.CLOUD115 else ShareLink.parse(value).provider
                    ResourceAccountDialog(model, target, if (value.startsWith("magnet:")) null else ({ officialShare(value) }), { switchResource = null }) { profile ->
                        switchResource = null
                        routeResource(profile, value)
                    }
                }
                if (resourceLink != null && !model.hasSession && !cookieDialog)
                    CloudDialog(onDismissRequest = consumeResource, title = { Text("登录${model.app.profile.provider.label}") },
                        text = { Column {
                            Text("搜索无需登录。请先登录目标账号，再打开或保存这条资源。")
                            if (!resourceLink.startsWith("magnet:")) TextButton(onClick = { officialShare(resourceLink) }) { Text("先在官方分享页查看") }
                        } },
                        confirmButton = { TextButton(onClick = { doLogin() }) { Text("登录") } },
                        dismissButton = { TextButton(onClick = consumeResource) { Text("取消") } })
                searchSave?.let { value ->
                    MagnetSaveDialog(model, value) { searchSave = null }
                }
                cloudDownload?.let { value ->
                    key(cloudRequestVersion) {
                        CloudDownloadDialog(model, value, login = { doLogin() }) {
                            cloudDownload = null
                        }
                    }
                }
                if (cookieDialog)
                    CookieDialog({ cookieDialog = false }) { ck ->
                        cookieDialog = false
                        model.loginCookie(ck)
                    }
                if (newFolder)
                    InputDialog("新建文件夹", "名称", "", { newFolder = false }) { name ->
                        newFolder = false
                        model.mkdir(name)
                    }
                rename?.let { node ->
                    InputDialog("重命名", "名称", node.name, { rename = null }) { name ->
                        rename = null
                        model.manage("rename", listOf(node), newName = name)
                    }
                }
                deletion?.let { list ->
                    CloudDialog(
                        onDismissRequest = { deletion = null },
                        title = { Text("删除 ${list.size} 个项目？") },
                        text = { Text("所选文件和文件夹将从网盘删除。请确认选择内容。") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    deletion = null
                                    model.manage("delete", list)
                                }
                            ) {
                                Text("删除", color = CloudRed)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { deletion = null }) { Text("取消") }
                        },
                    )
                }
                destination?.let { (op, list) ->
                    DestinationDialog(
                        model,
                        if (op == "move") "移动到" else "复制到",
                        { destination = null },
                    ) { target ->
                        destination = null
                        model.manage(op, list, target)
                    }
                }
                sharing?.let { list -> CreateShareDialog(model, list) { sharing = null } }
                val searchedShare = resourceLink?.takeIf { model.hasSession && !it.startsWith("magnet:") }
                (searchedShare ?: openLink)?.let { initial ->
                    key(initial) {
                        OpenShareDialog(model, initial, searchedShare != null,
                            { if (searchedShare != null) consumeResource() else openLink = null },
                            { url, code -> officialShare(url, code, verifyBaidu = !model.is115) })
                    }
                }
                model.shareListing?.let { listing -> ShareBrowserDialog(model) { officialShare(listing.link.url, listing.link.password) } }
                details?.let { node ->
                    FileInfoDialog(node, { details = null }) {
                        details = null
                        model.download(listOf(node))
                    }
                }
                picture?.let { node -> PictureDialog(model, node) { picture = null } }
                textPreview?.let { node -> TextPreviewDialog(model, node) { textPreview = null } }
                if (model.error.isNotBlank())
                    CloudDialog(
                        onDismissRequest = { model.error = "" },
                        title = { Text("操作提示") },
                        text = { Text(model.error) },
                        confirmButton = {
                            TextButton(onClick = { model.error = "" }) { Text("知道了") }
                        },
                    )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsingSearchHeader(
    state: TopAppBarState,
    enabled: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!enabled) {
        Column(content = content)
        return
    }
    // Keep the system status bar clear while the entire app header scrolls away.
    Column(Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
        Layout(content = { Column(content = content) }, modifier = Modifier.clipToBounds()) {
            measurables,
            constraints ->
            val header = measurables.single().measure(constraints.copy(minHeight = 0))
            state.heightOffsetLimit = -header.height.toFloat()
            val offset = state.heightOffset.toInt()
            layout(header.width, (header.height + offset).coerceAtLeast(0)) {
                header.placeRelative(0, offset)
            }
        }
    }
}

@Composable
private fun SearchPanel(model: CloudModel, close: () -> Unit) {
    var value by remember(model.query) { mutableStateOf(model.query) }
    var managing by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val selectionMode = model.selected.isNotEmpty()
    LaunchedEffect(Unit) {
        delay(320)
        if (model.selected.isEmpty()) focus.requestFocus()
    }
    LaunchedEffect(selectionMode) {
        if (selectionMode) keyboard?.hide()
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        if (selectionMode) {
            FileSelectionTopBar(model, expandedHeight = 56.dp, windowInsets = WindowInsets(0, 0, 0, 0))
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = {
                    keyboard?.hide()
                    close()
                },
                modifier = Modifier.semantics { contentDescription = "关闭搜索" },
            ) {
                CloudIcon("back")
            }
            CloudTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                placeholder = { Text("搜索整个网盘的文件名") },
                modifier = Modifier.weight(1f).focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions =
                    KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            model.search(value)
                        }
                    ),
                trailingIcon = {
                    TextButton(
                        onClick = {
                            if (value.isNotBlank()) {
                                keyboard?.hide()
                                model.search(value)
                            }
                        }
                    ) {
                        Text("搜索")
                    }
                },
            )
        }
        if (!selectionMode && value.isBlank() && model.history.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("搜索历史", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        managing = !managing
                        picked = emptySet()
                    }
                ) {
                    Text(if (managing) "完成" else "管理")
                }
                if (managing) {
                    TextButton(onClick = { picked = model.history.toSet() }) { Text("全选") }
                    TextButton(
                        onClick = {
                            model.removeHistory(picked)
                            picked = emptySet()
                        }
                    ) {
                        Text("删除 ${picked.size}")
                    }
                }
            }
            LazyColumn(Modifier.heightIn(max = 230.dp)) {
                items(model.history, key = { it }) { word ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (managing)
                                picked = if (word in picked) picked - word else picked + word
                            else {
                                value = word
                                model.search(word)
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (managing)
                            Checkbox(
                                word in picked,
                                { picked = if (word in picked) picked - word else picked + word },
                            )
                        Text(
                            word,
                            Modifier.weight(1f).padding(12.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = { model.removeHistory(setOf(word)) },
                            modifier = Modifier.semantics { contentDescription = "删除历史 $word" },
                        ) {
                            Text("×", fontSize = 20.sp)
                        }
                    }
                }
            }
        }
        if (model.query.isNotBlank())
            Text(
                "“${model.query}”的搜索结果 · ${model.searchResults.size} 项",
                fontSize = 13.sp,
                color = CloudMuted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
    }
}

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
        properties =
            DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (provider == CloudProvider.CLOUD115)
                        "粘贴完整 115 Cookie，需包含 UID、CID、SEID，可包含 KID。仅使用本机加密保存的会话。"
                    else "粘贴百度网盘网页中的完整 Cookie，至少需要 BDUSS。Cookie 会用 Android Keystore 加密保存。",
                    fontSize = 13.sp,
                    color = CloudMuted,
                )
                CloudTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Cookie") },
                    visualTransformation =
                        androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    minLines = 3,
                    maxLines = 6,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { connect(value) }) { Text("连接") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
private fun InputDialog(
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
            TextButton(enabled = nameError == null, onClick = { done(value.trim()) }) { Text("确定") }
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
                Row {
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
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) {
                    Text(error, color = CloudRed, fontSize = 12.sp)
                    TextButton(onClick = { retry++ }, enabled = !loading) { Text("重试加载目录") }
                }
                if (!loading && error.isBlank() && folders.isEmpty())
                    Text(
                        "此目录没有子文件夹，可直接选择。",
                        color = CloudMuted,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(folders, key = { it.path }) { n ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    path = n.path
                                    input = path
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CloudIcon("folder", Color(0xFFD99400))
                            Text(
                                n.name,
                                Modifier.padding(start = 10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    "选择后保存到：${model.api.displayPath(path)}",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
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
private fun OpenShareDialog(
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CloudTextField(
                    value = value,
                    enabled = !reading,
                    onValueChange = { input ->
                        val pasted = runCatching { ShareLink.parse(input) }.getOrNull()
                        if (pasted != null && (pasted.password.isNotEmpty() ||
                            pasted.url != runCatching { ShareLink.parse(value).url }.getOrNull())) pwd = pasted.password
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
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    if (reading) "正在读取分享文件，不会自动保存…" else "先查看分享，再勾选需要保存的项目。需要验证时可打开官方页面。",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (reading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failure.isNotEmpty()) Text(failure, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { official(value, pwd) }, enabled = value.isNotBlank()) { Text("官方页面") }
            }
        },
        confirmButton = {
            TextButton(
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
private fun CreateShareDialog(model: CloudModel, nodes: List<Node>, close: () -> Unit) {
    var pwd by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(7) }
    var result by remember { mutableStateOf("") }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    CloudDialog(
        onDismissRequest = close,
        title = { Text("创建分享") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("已选 ${nodes.size} 个项目")
                CloudTextField(
                    value = pwd,
                    onValueChange = { pwd = it.take(4) },
                    singleLine = true,
                    label = { Text("提取码（留空随机生成）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "有效期",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 10.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "1天", 7 to "7天", 30 to "30天", 0 to "永久").forEach { (d, s) ->
                        FilterChip(
                            selected = days == d,
                            onClick = { days = d },
                            label = { Text(s) },
                        )
                    }
                }
                if (result.isNotBlank())
                    CloudTextField(
                        value = result,
                        onValueChange = {},
                        readOnly = true,
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
            }
        },
        confirmButton = {
            if (result.isBlank())
                TextButton(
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
                TextButton(
                    onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(result))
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
private fun FileInfoDialog(node: Node, close: () -> Unit, download: () -> Unit) {
    CloudDialog(
        onDismissRequest = close,
        title = { Text("文件信息") },
        text = {
            Text(
                "名称：${node.name}\n路径：${node.path}\n类型：${if(node.directory)"文件夹" else node.extension.uppercase()}\n大小：${bytes(node.size)}\n修改时间：${date(node.modified)}\n文件 ID：${node.remoteId}\n${if (node.provider == "115") "SHA1：${node.sha1.ifBlank { "未提供" }}" else "MD5：${node.md5.ifBlank { "未提供" }}"}"
            )
        },
        confirmButton = { TextButton(onClick = download) { Text("下载") } },
        dismissButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}

@Composable
private fun ShareBrowserDialog(model: CloudModel, official: () -> Unit) {
    val share = model.shareListing ?: return
    var destination by
        rememberSaveable(model.app.session.accountId(), share.link.url) {
            mutableStateOf(model.path)
        }
    var chooseDestination by remember { mutableStateOf(false) }
    var previewId by rememberSaveable(share.link.url, share.directory) { mutableStateOf<String?>(null) }
    CloudDialog(
        onDismissRequest = model::closeShare,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareProviderIcon(share.link.provider)
            Text("分享内容")
        } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    (listOf("分享根目录") + model.shareFolders.map { it.name }).joinToString(" / "),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = CloudBlue,
                )
                Text(
                    "本层 ${share.nodes.size} 项 · 已选 ${model.shareSelected.size} 项",
                    fontSize = 12.sp,
                    color = CloudMuted,
                )
                Text("点名称查看内容，勾选要保存的项目。", style = MaterialTheme.typography.bodySmall)
                Row {
                    if (model.shareFolders.isNotEmpty()) TextButton(enabled = !model.busy, onClick = { model.shareDirectory(null) }) { Text("返回上级") }
                    TextButton(onClick = official) { Text("官方分享页") }
                }
                if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (share.nodes.isEmpty()) Text("此目录没有文件")
                key(share.directory) { LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(share.nodes, key = { it.remoteId }) { n ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !model.busy) {
                                if (n.directory) model.shareDirectory(n) else previewId = n.remoteId
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = n.remoteId in model.shareSelected || model.shareParentSelected,
                                enabled = !model.busy && !model.shareParentSelected,
                                onCheckedChange = { model.toggleShareNode(n) },
                                modifier = Modifier.semantics { contentDescription = "勾选 ${n.name}" },
                            )
                            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                Text(n.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (n.directory) "文件夹" else listOfNotNull(n.extension.uppercase().ifBlank { null }, bytes(n.size)).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                            }
                            CloudIcon("chevron", CloudMuted, 18.dp)
                        }
                    }
                } }
                CloudFolderField("保存目录", model.api.displayPath(destination), !model.busy) {
                    chooseDestination = true
                }
            }
        },
        confirmButton = {
            Button(
                enabled =
                    !model.busy && model.shareSelected.isNotEmpty() && destination.isNotBlank(),
                onClick = { model.saveShare(destination) },
            ) {
                Text(if (model.is115) "保存到 115" else "保存到百度")
            }
        },
        dismissButton = { TextButton(onClick = model::closeShare) { Text("关闭") } },
    )
    previewId?.let { id -> share.nodes.find { it.remoteId == id }?.let { node ->
        ShareFilePreviewDialog(model, share, node, official) { previewId = null }
    } }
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

@Composable
private fun SearchScreen(
    model: CloudModel,
    close: () -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
) {
    Surface(Modifier.fillMaxSize().semantics { paneTitle = "搜索文件" }, color = CloudBg) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            SearchPanel(model, close)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (model.searchLoading && model.searchResults.isEmpty())
                    CircularProgressIndicator(
                        Modifier.size(28.dp).align(Alignment.Center),
                        strokeWidth = 2.dp,
                    )
                else if (
                    model.query.isNotBlank() &&
                        !model.searchLoading &&
                        model.searchResults.isEmpty()
                )
                    EmptyContent("没有匹配的文件", "换个关键词试试")
                else
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = model.listState(true),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(model.sortedFiles(true), key = { it.path }) { n ->
                            FileItem(
                                model,
                                n,
                                n.path in model.selected,
                                model.selected.isNotEmpty(),
                                open = { open(n) },
                                select = { model.toggle(n) },
                                action = { name -> action(name, listOf(n)) },
                            )
                        }
                    }
            }
            if (model.selected.isNotEmpty()) SelectionActionBar(model, action)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadDestinationSheet(model: CloudModel, choose: () -> Unit, start: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { model.pendingDownloads = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CloudBg,
        sheetMaxWidth = 640.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("下载到设备", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "已选 " + model.pendingDownloads.orEmpty().size + " 个项目",
                color = CloudMuted,
                modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
            )
            Surface(
                onClick = choose,
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudIcon("folder", CloudBlue, 28.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("保存位置", fontSize = 12.sp, color = CloudMuted)
                        Text(model.downloadFolderName, maxLines = 2)
                    }
                    Text("更改", color = CloudBlue)
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { if (model.downloadTree.isBlank()) choose() else start() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(if (model.downloadTree.isBlank()) "选择下载目录" else "开始下载")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSelectionTopBar(
    model: CloudModel,
    expandedHeight: Dp = 48.dp,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
) {
    TopAppBar(
        title = {
            Text(
                "已选 ${model.selected.size} 项",
                style = MaterialTheme.typography.titleMedium,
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
private fun SelectionActionBar(
    model: CloudModel,
    action: (String, List<Node>) -> Unit,
    navigationPadding: Boolean = false,
) {
    var more by remember { mutableStateOf(false) }
    val nodes = model.selection()
    LaunchedEffect(model.selected) { more = false }
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (navigationPadding) Modifier.navigationBarsPadding() else Modifier)
                .testTag("selectionActionBar")
        ) {
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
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
                                    .clickable(enabled = !model.busy && nodes.isNotEmpty()) {
                                        if (id == "more") more = true else action(id, nodes)
                                    }
                                    .padding(vertical = 8.dp)
                                    .semantics { contentDescription = "已选文件$label" },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CloudIcon(icon, if (model.busy) CloudMuted else tint, 22.dp)
                                Text(
                                    label,
                                    color = if (model.busy) CloudMuted else tint,
                                    fontSize = 12.sp,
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
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
            if (id == "delete") HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DropdownMenuItem(
                text = {
                    Text(
                        label,
                        color =
                            if (id == "delete") CloudRed else MaterialTheme.colorScheme.onSurface,
                    )
                },
                leadingIcon = {
                    CloudIcon(icon, if (id == "delete") CloudRed else CloudMuted, 20.dp)
                },
                onClick = { if (id == "select") select() else action(id) },
            )
        }
    }
}
