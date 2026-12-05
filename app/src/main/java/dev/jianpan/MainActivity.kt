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
import androidx.compose.foundation.lazy.itemsIndexed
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
    var exportTaskId by rememberSaveable { mutableStateOf<String?>(null) }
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
            val task = exportTaskId?.let(model.app.transfers::get)
            if (uri != null && task != null) model.export(task, uri)
            exportTaskId = null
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
                                    navigationIcon = { if (model.page == 0) HomeAccountSwitcher(model) },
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
                                                        SortSwitch(
                                                            "文件夹靠前",
                                                            model.foldersFirst,
                                                            model::updateFoldersFirst,
                                                        )
                                                        SortSwitch(
                                                            "仅当前文件夹",
                                                            model.onlyCurrentFolderSort,
                                                            model::setOnlyCurrentFolderSort,
                                                        )
                                                        if (model.onlyCurrentFolderSort) {
                                                            SortSwitch(
                                                                "同时应用于子文件夹",
                                                                model.sortIncludesChildren,
                                                                model::setSortIncludesChildren,
                                                            )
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
                            } else CloudNavigation(model.page, model::openPage)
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
                                            exportTaskId = t.id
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

@Composable
private fun SortSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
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
        } else Row(
            Modifier.padding(top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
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
            Row(
                Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "搜索历史",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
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
            CloudCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(model.history, key = { it }) { word ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    if (managing)
                                        picked = if (word in picked) picked - word else picked + word
                                    else {
                                        value = word
                                        model.search(word)
                                    }
                                }
                                .padding(horizontal = 4.dp),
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
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(
                                onClick = { model.removeHistory(setOf(word)) },
                                modifier = Modifier.semantics { contentDescription = "删除历史 $word" },
                            ) {
                                CloudIcon("close", CloudMuted, 16.dp)
                            }
                        }
                    }
                }
            }
        }
        if (model.query.isNotBlank())
            Text(
                "“${model.query}”的搜索结果 · ${model.searchResults.size} 项",
                style = MaterialTheme.typography.bodySmall,
                color = CloudMuted,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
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
                if (
                    model.query.isNotBlank() &&
                        !model.searchLoading &&
                        model.searchResults.isEmpty()
                )
                    EmptyContent("没有匹配的文件", "换个关键词试试")
                else if (!model.searchLoading || model.searchResults.isNotEmpty())
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = model.listState(true),
                        contentPadding =
                            PaddingValues(
                                horizontal = CloudSpacing.lg,
                                vertical = CloudSpacing.sm,
                            ),
                    ) {
                        val results = model.sortedFiles(true)
                        itemsIndexed(results, key = { _, node -> node.path }) { index, n ->
                            FileItem(
                                model,
                                n,
                                n.path in model.selected,
                                model.selected.isNotEmpty(),
                                open = { open(n) },
                                select = { model.toggle(n) },
                                action = { name -> action(name, listOf(n)) },
                                first = index == 0,
                                last = index == results.lastIndex,
                            )
                        }
                    }
                if (model.searching) {
                    val loadingLabel = model.fileOperationLabel ?: "正在搜索文件".takeIf { model.searchLoading }
                    if (loadingLabel != null) {
                        CloudFileLoadingStatus(
                            label = loadingLabel,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = CloudSpacing.sm),
                        )
                    }
                }
            }
            if (model.selected.isNotEmpty()) SelectionActionBar(model, action)
        }
    }
}

