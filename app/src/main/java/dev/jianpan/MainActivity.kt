package dev.jianpan

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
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
        enableEdgeToEdge()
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
    key(model.app.profile.id) {
        CloudScreenContent(model, incoming, consume, accountLogin) { accountLogin = it }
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
    LaunchedEffect(model.page, model.searching, model.path, model.selected.isNotEmpty()) {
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
    var details by remember { mutableStateOf<Node?>(null) }
    var textPreview by remember { mutableStateOf<Node?>(null) }
    var picture by remember { mutableStateOf<Node?>(null) }
    var exportTask by remember { mutableStateOf<Transfer?>(null) }
    val downloadFolderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) model.chooseDownloadTree(uri)
        }
    val login =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
            ->
            if (result.resultCode == android.app.Activity.RESULT_OK) model.verify()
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
            else openLink = incoming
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
            Box(Modifier.fillMaxSize()) {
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
                                TopAppBar(
                                    title = {
                                        Text(
                                            if (model.page == 0) "我的网盘"
                                            else
                                                when (model.page) {
                                                    1 -> "传输"
                                                    2 -> "设置"
                                                    3 -> "磁力搜索"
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
                                        TopAppBarDefaults.topAppBarColors(containerColor = CloudBg),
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
                                if (model.page == 3) MagnetSearchControls(model.magnetSearch)
                            }
                        },
                        bottomBar = {
                            if (model.page == 0 && model.selected.isNotEmpty()) {
                                SelectionActionBar(model, ::action, navigationPadding = true)
                            } else
                                Surface(color = MaterialTheme.colorScheme.surface) {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .windowInsetsPadding(WindowInsets.navigationBars)
                                            .height(52.dp)
                                            .testTag("compactBottomBar")
                                    ) {
                                        (listOf(Triple(0, "首页", "home")) +
                                                (if (model.is115)
                                                    listOf(Triple(3, "磁力搜索", "search"))
                                                else emptyList()) +
                                                listOf(
                                                    Triple(1, "传输", "transfer"),
                                                    Triple(2, "设置", "settings"),
                                                ))
                                            .forEach { (i, name, icon) ->
                                                val color =
                                                    if (model.page == i) CloudBlue else CloudMuted
                                                Column(
                                                    Modifier.weight(1f)
                                                        .fillMaxHeight()
                                                        .selectable(
                                                            selected = model.page == i,
                                                            role = Role.Tab,
                                                            onClick = { model.page = i },
                                                        ),
                                                    horizontalAlignment =
                                                        Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center,
                                                ) {
                                                    CloudIcon(icon, color, 21.dp)
                                                    Text(
                                                        name,
                                                        color = color,
                                                        fontSize = 11.sp,
                                                        lineHeight = 14.sp,
                                                        modifier = Modifier.padding(top = 2.dp),
                                                    )
                                                }
                                            }
                                    }
                                }
                        },
                    ) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding)) {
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
                                3 ->
                                    MagnetSearchScreen(
                                        model.magnetSearch,
                                        save = { searchSave = it },
                                    )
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
                if (model.error.isNotBlank())
                    CloudDialog(
                        onDismissRequest = { model.error = "" },
                        title = { Text("操作提示") },
                        text = { Text(model.error) },
                        confirmButton = {
                            TextButton(onClick = { model.error = "" }) { Text("知道了") }
                        },
                    )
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
                openLink?.let { initial ->
                    OpenShareDialog(
                        model,
                        initial,
                        { openLink = null },
                        { url ->
                            runCatching { ShareLink.parse(url).url }
                                .onSuccess {
                                    login.launch(
                                        Intent(context, LoginActivity::class.java)
                                            .putExtra("shareUrl", it)
                                    )
                                }
                                .onFailure { model.error = it.message.orEmpty() }
                        },
                    )
                }
                model.shareListing?.let { ShareBrowserDialog(model) }
                details?.let { node ->
                    FileInfoDialog(node, { details = null }) {
                        details = null
                        model.download(listOf(node))
                    }
                }
                picture?.let { node -> PictureDialog(model, node) { picture = null } }
                textPreview?.let { node -> TextPreviewDialog(model, node) { textPreview = null } }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (
            model.account == null &&
                model.files.isEmpty() &&
                (model.hasSession || model.restoringSession)
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (model.busy || model.restoringSession)
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                Text(
                    if (model.restoringSession) "正在恢复网盘" else "暂时无法连接网盘",
                    Modifier.padding(16.dp),
                    color = CloudMuted,
                )
                if (!model.restoringSession) TextButton(onClick = { model.verify() }) { Text("重试") }
            }
            return
        }
        if (model.account == null && !model.hasSession && !model.restoringSession) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(30.dp))
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
                        CloudIcon("folder", CloudBlue, 56.dp)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("你的文件，轻松掌握", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (model.is115) "连接 115 网盘，开始浏览与播放" else "连接百度网盘，开始浏览与播放",
                    color = CloudMuted,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                Button(
                    onClick = login,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Text(if (model.is115) "使用 CK 登录 115" else "账号密码登录")
                }
                Text(
                    if (model.is115) "CK 仅加密保存在本机" else "在百度官方页面输入账号密码并完成验证",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (!model.is115) TextButton(onClick = cookie) { Text("使用 CK / Cookie 登录") }
            }
            return
        }
        if (model.selected.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { model.selected = emptySet() }) { Text("取消") }
                Text(
                    "已选 " + model.selected.size + " 项",
                    Modifier.weight(1f),
                    fontWeight = FontWeight.Medium,
                )
                TextButton(
                    onClick = { model.selected = model.sortedFiles(false).map { it.path }.toSet() }
                ) {
                    Text("全选")
                }
            }
        }

        val files = model.sortedFiles(false)
        val listState = model.listState(false)
        PullToRefreshBox(
            isRefreshing = model.listingLoading,
            onRefresh = { if (!model.busy && !model.listingLoading) model.refresh() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (model.path != "/" || model.filter != 0)
                    item {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (model.path != "/")
                                TextButton(onClick = { model.browse(parentPath(model.path)) }) {
                                    Text("‹ 上级")
                                }
                            Text(
                                model.api.displayPath(model.path),
                                Modifier.weight(1f),
                                color = CloudMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (model.filter != 0)
                                TextButton(onClick = { model.filter = 0 }) {
                                    Text(
                                        listOf("全部", "视频", "音频", "图片", "其他")[model.filter] + " ×",
                                        fontSize = 12.sp,
                                    )
                                }
                        }
                    }
                if (files.isEmpty())
                    item {
                        if (model.busy || model.listingLoading)
                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                            }
                        else
                            Box(Modifier.fillParentMaxSize()) {
                                EmptyContent("文件夹为空", "下拉刷新，或上传文件、新建文件夹")
                            }
                    }
                items(
                    files,
                    key = { it.path },
                    contentType = { if (it.directory) "folder" else "file" },
                ) { n ->
                    FileItem(
                        model,
                        n,
                        n.path in model.selected,
                        model.selected.isNotEmpty(),
                        open = { if (model.selected.isNotEmpty()) model.toggle(n) else open(n) },
                        select = { model.toggle(n) },
                        action = { name -> action(name, listOf(n)) },
                    )
                }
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
    LaunchedEffect(Unit) {
        delay(320)
        focus.requestFocus()
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
        if (value.isBlank() && model.history.isNotEmpty()) {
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
private fun TransfersScreen(model: CloudModel, export: (Transfer) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var remove by remember { mutableStateOf<Transfer?>(null) }
    val all by model.transfers.collectAsState()
    fun category(t: Transfer) =
        when (t.status) {
            DONE -> 1
            ERROR -> 2
            else -> 0
        }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab, containerColor = CloudBg) {
            listOf("正在下载", "已完成", "错误").forEachIndexed { i, label ->
                Tab(
                    selected = tab == i,
                    onClick = { tab = i },
                    text = { Text("$label (${all.count {category(it)==i}})") },
                )
            }
        }
        Text(
            "上传与下载共用队列 · 支持暂停和继续",
            fontSize = 12.sp,
            color = CloudMuted,
            modifier = Modifier.padding(16.dp),
        )
        val shown = all.filter { category(it) == tab }.asReversed()
        if (shown.isEmpty()) EmptyContent("暂无传输任务", if (tab == 0) "可在文件菜单添加上传或下载任务" else "任务将显示在这里")
        else
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.id }) { t ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CloudIcon(if (t.upload) "upload" else "download", CloudBlue)
                                Text(
                                    t.node.name,
                                    Modifier.weight(1f).padding(horizontal = 10.dp),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = { remove = t },
                                    modifier =
                                        Modifier.semantics {
                                            contentDescription = "移除 ${t.node.name}"
                                        },
                                ) {
                                    Text("×", fontSize = 22.sp, color = CloudMuted)
                                }
                            }
                            Text(
                                "${if(t.upload)"上传" else "下载"} · ${t.status} · ${bytes(t.done)} / ${bytes(t.total)}",
                                fontSize = 12.sp,
                                color = CloudMuted,
                            )
                            if (t.status == ERROR)
                                Text(
                                    t.error,
                                    color = CloudRed,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            if (t.status in setOf(RUNNING, QUEUED, PAUSED))
                                LinearProgressIndicator(
                                    progress = {
                                        if (t.total > 0)
                                            (t.done.toFloat() / t.total).coerceIn(0f, 1f)
                                        else 0f
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (t.status in setOf(RUNNING, QUEUED))
                                    TextButton(onClick = { model.transferAction(t, "pause") }) {
                                        Text("暂停")
                                    }
                                if (t.status in setOf(PAUSED, ERROR))
                                    TextButton(onClick = { model.transferAction(t, "resume") }) {
                                        Text(if (t.status == ERROR) "重试" else "继续")
                                    }
                                if (t.status == DONE && !t.upload) {
                                    TextButton(onClick = { model.transferAction(t, "open") }) {
                                        Text("打开")
                                    }
                                    if (t.treeUri.isBlank())
                                        TextButton(onClick = { export(t) }) { Text("导出到设备") }
                                }
                                if (t.status == DONE && t.upload)
                                    Text(
                                        "已保存到 ${model.api.displayPath(parentPath(t.node.path))}",
                                        fontSize = 12.sp,
                                        color = CloudMuted,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                            }
                        }
                    }
                }
            }
    }
    remove?.let { t ->
        CloudDialog(
            onDismissRequest = { remove = null },
            title = { Text("移除传输记录？") },
            text = {
                Text(if (t.status == DONE && !t.upload) "已完成的下载文件会保留。" else "未完成的传输会停止，并清理临时文件。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        remove = null
                        model.transferAction(t, "remove")
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SettingsScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    chooseDownloadFolder: () -> Unit,
    addAccount: (CloudProvider) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    openManagement: (ManagementPage) -> Unit,
) {
    val context = LocalContext.current
    val owner = model.app.session.accountId()
    var accounts by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    var cloudFolder by remember { mutableStateOf(false) }
    var submissionHistory by remember(owner) { mutableStateOf(false) }
    var filterExpanded by rememberSaveable(owner) { mutableStateOf(false) }
    BackHandler(filterExpanded) { filterExpanded = false }
    if (submissionHistory) CloudSubmissionHistoryDialog(model) { submissionHistory = false }
    LaunchedEffect(Unit) { model.readCacheUsage() }
    LazyColumn(
        Modifier.fillMaxSize().widthIn(max = 900.dp),
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Box {
                AccountCard(model) { accounts = true }
                AccountSwitchMenu(
                    model,
                    accounts,
                    { accounts = false },
                    add = { provider ->
                        accounts = false
                        addAccount(provider)
                    },
                    select = { id ->
                        accounts = false
                        model.switchProfile(id)
                    },
                )
            }
        }
        item {
            SettingsCard("外观") {
                SettingChoice(
                    "主题模式",
                    model.app.themeMode.label,
                    ThemeMode.entries,
                    model.app.themeMode,
                    { it.label },
                ) {
                    model.app.setTheme(it)
                }
            }
        }
        item {
            SettingsCard("账号") {
                SettingAction(
                    "登录信息备份",
                    "使用密码加密导入、导出百度与 115 登录信息",
                    { context.startActivity(Intent(context, LoginBackupActivity::class.java)) },
                )
                if (model.is115) SettingAction("CK 登录 / 更换账号", "本机加密保存完整 115 Cookie", cookie)
                else {
                    SettingAction("账号密码登录", "百度官方页面处理密码和安全验证", login)
                    SettingAction("CK / Cookie 登录", "备用登录方式", cookie)
                }
                if (model.hasSession) SettingAction("刷新账号信息", "会员状态和空间使用情况", { model.verify() })
                if (model.hasSession)
                    SettingAction(
                        "回收站管理",
                        "查看、还原及清理已删除的文件",
                        { openManagement(ManagementPage.RECYCLE) },
                    )
            }
        }
        if (model.is115 && model.hasSession && owner.isNotBlank())
            item {
                val default = model.app.cloudDownloadDefaults.get(owner)
                val filter = model.app.cloudDownloadDefaults.filter(owner)
                SettingsCard("云下载") {
                    SettingAction(
                        "离线任务列表",
                        "查看 115 离线任务与状态",
                        { openManagement(ManagementPage.OFFLINE) },
                    )
                    SettingAction(
                        "默认云下载目录",
                        default?.label ?: "根目录",
                        { cloudFolder = true },
                    )
                    SettingAction("提交记录", "查看本机提交结果与重试", { submissionHistory = true })
                    SettingAction(
                        "磁力文件过滤",
                        if (filterExpanded) "收起过滤设置"
                        else if (filter.enabled) "已启用 · 点击编辑规则" else "未启用 · 点击设置规则",
                        { filterExpanded = !filterExpanded },
                    )
                    if (filterExpanded) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            CloudFilterSettings(model) {
                                filterExpanded = false
                                model.message = "过滤设置已保存"
                            }
                        }
                    }
                }
            }
        item {
            SettingsCard("播放") {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = model.autoBackground,
                            role = Role.Switch,
                            onValueChange = model::updateAutoBackground,
                        )
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("默认后台播放")
                        Text("仅音频模式会自动开启后台播放", fontSize = 12.sp, color = CloudMuted)
                    }
                    Switch(model.autoBackground, onCheckedChange = null)
                }
                if (model.is115)
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(
                                value = model.app.playbackHistory.sync115,
                                role = Role.Switch,
                                onValueChange = model.app.playbackHistory::updateSync115,
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("与 115 同步播放进度")
                            Text("同一账号多端续播；同步失败时保留本机记录", fontSize = 12.sp, color = CloudMuted)
                        }
                        Switch(model.app.playbackHistory.sync115, onCheckedChange = null)
                    }
                if (model.is115)
                    SettingChoice(
                        "HDR / 杜比视界",
                        model.hdrMode.label,
                        dev.jianpan.playback.HdrMode.entries,
                        model.hdrMode,
                        { it.label },
                        "系统 SDR 映射需要 Android 12 及设备支持。切换会结束当前播放，重新打开视频生效。",
                    ) {
                        model.updateHdrMode(it)
                    }
            }
        }
        item {
            SettingsCard("缓存") {
                SettingChoice(
                    "缓存大小上限",
                    "${model.app.cacheLimitMb} MB",
                    listOf(64, 128, 256, 512, 1024),
                    model.app.cacheLimitMb,
                    { "$it MB" },
                ) {
                    model.changeCacheLimit(it)
                }
                SettingAction(
                    "清理缓存",
                    "已用 ${bytes(model.cacheBytes)} · 头像、缩略图、目录与文本预览",
                    { model.clearCache() },
                )
            }
        }
        item {
            SettingsCard("存储与历史") {
                SettingAction("下载位置", model.downloadFolderName, chooseDownloadFolder)
                val context = LocalContext.current
                SettingAction(
                    "外部分享链接跳转",
                    "在系统中添加并允许打开 115 / 百度分享域名",
                    {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                )
                            )
                        }
                            .onFailure { model.error = "请在系统设置 → 应用 → 简盘 → 默认打开中允许打开 115 和百度网盘链接" }
                    },
                )
                SettingAction(
                    "搜索历史",
                    "清空 ${model.history.size} 条历史记录",
                    {
                        model.removeHistory(model.history.toSet())
                        model.message = "搜索历史已清空"
                    },
                )
            }
        }
        if (model.hasSession)
            item {
                OutlinedButton(onClick = { logout = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("退出登录", color = CloudRed)
                }
            }
    }
    if (cloudFolder) {
        val owner = model.app.session.accountId()
        val default = model.app.cloudDownloadDefaults.get(owner)
        DestinationDialog(
            model,
            "选择默认云下载目录",
            { cloudFolder = false },
            initialPath = default?.path ?: "/",
        ) { path ->
            model.app.cloudDownloadDefaults.set(owner, path, model.api.displayPath(path))
            cloudFolder = false
            model.message = "默认云下载目录已保存"
        }
    }
    if (logout)
        CloudDialog(
            onDismissRequest = { logout = false },
            title = { Text("退出当前账号？") },
            text = { Text("传输将暂停，登录状态会从本机清除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        logout = false
                        model.logout()
                    }
                ) {
                    Text("退出")
                }
            },
            dismissButton = { TextButton(onClick = { logout = false }) { Text("取消") } },
        )
}

@Composable
private fun AccountCard(model: CloudModel, openAccounts: () -> Unit) {
    val a = model.account
    val avatars by model.app.avatars.images.collectAsState()
    val owner = model.app.session.accountId()
    val avatar = avatars[owner]
    LaunchedEffect(owner, a?.avatar) { model.app.loadAvatar(a?.avatar.orEmpty()) }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier =
            Modifier.fillMaxWidth().clickable(onClick = openAccounts).semantics {
                contentDescription = "切换账号与网盘"
            },
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    a?.name?.take(1) ?: "云",
                    fontSize = 23.sp,
                    color = CloudBlue,
                    fontWeight = FontWeight.Bold,
                )
                if (avatar != null)
                    Image(
                        bitmap = remember(avatar) { avatar.asImageBitmap() },
                        contentDescription = "账号头像",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(a?.name ?: "未登录", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "${model.app.profile.provider.label} · 切换账号与网盘 ›",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Text(
                    if (a == null) "登录后查看会员和空间" else if (a.vip > 0) "会员用户" else "普通用户",
                    fontSize = 13.sp,
                    color = CloudBlue,
                )
                if (a != null) {
                    LinearProgressIndicator(
                        progress = {
                            if (a.total > 0) (a.used.toFloat() / a.total).coerceIn(0f, 1f) else 0f
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = CloudBlue,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .18f),
                    )
                    Text(
                        "${bytes(a.used)} / ${bytes(a.total)}",
                        fontSize = 12.sp,
                        color = CloudMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingAction(title: String, subtitle: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier =
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics {
                contentDescription = title
            },
        contentPadding = PaddingValues(12.dp),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(title, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, fontSize = 12.sp, color = CloudMuted)
        }
    }
}

@Composable
private fun <T> SettingChoice(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    note: String = "",
    choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingAction(title, subtitle) { expanded = true }
        CloudDropdownMenu(expanded, { expanded = false }) {
            options.forEach { option ->
                CloudMenuChoice(label(option), option == selected) {
                    expanded = false
                    choose(option)
                }
            }
            if (note.isNotBlank()) CloudMenuNote(note)
        }
    }
}

@Composable
private fun FileItem(
    model: CloudModel,
    node: Node,
    selected: Boolean,
    selectionMode: Boolean,
    open: () -> Unit,
    select: () -> Unit,
    action: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier =
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = open, onLongClick = { if (!selected) select() }),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { select() })
            Box(
                Modifier.size(44.dp)
                    .semantics { contentDescription = "文件类型 " + node.name }
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (node.directory) MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CloudIcon(
                    if (node.directory) "folder"
                    else if (node.video) "video"
                    else if (node.audio) "audio" else if (node.image) "image" else "file",
                    if (node.directory) Color(0xFFD99400) else CloudBlue,
                    24.dp,
                )
                if (node.thumbnail.isNotBlank())
                    AsyncImage(
                        model =
                            remember(node, model.app.session.accountId()) {
                                model.app.imageRequest(node)
                            },
                        imageLoader = model.app.imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
            }
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                Text(
                    node.name,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    remember(node.directory, node.size, node.modified) {
                        if (node.directory) "文件夹"
                        else "${bytes(node.size)} · ${date(node.modified)}"
                    },
                    fontSize = 12.sp,
                    color = CloudMuted,
                )
            }
            if (!selectionMode)
                Box {
                    IconButton(
                        onClick = { menu = true },
                        modifier = Modifier.semantics { contentDescription = "文件操作 " + node.name },
                    ) {
                        CloudIcon("more", CloudMuted)
                    }
                    FileActionsMenu(
                        listOf(node),
                        menu,
                        { menu = false },
                        action = { name ->
                            menu = false
                            if (name == "play") model.play(node) else action(name)
                        },
                        select = {
                            menu = false
                            select()
                        },
                    )
                }
        }
    }
}

@Composable
private fun EmptyContent(title: String, subtitle: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CloudIcon("empty", Color(0xFFB9C9E3), 54.dp)
            Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = CloudMuted,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

@Composable
fun CloudIcon(
    name: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    size: androidx.compose.ui.unit.Dp = 24.dp,
) {
    Canvas(Modifier.size(size)) {
        val unit = this.size.width / 24f
        val stroke =
            Stroke(
                width = 1.8f * unit,
                cap = StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
        fun path(vararg points: Float) {
            val p = Path()
            p.moveTo(points[0] * unit, points[1] * unit)
            for (i in 2 until points.size step 2) p.lineTo(points[i] * unit, points[i + 1] * unit)
            drawPath(p, color, style = stroke)
        }
        fun circle(x: Float, y: Float, r: Float) =
            drawCircle(color, r * unit, Offset(x * unit, y * unit), style = stroke)
        when (name) {
            "share" -> {
                circle(5f, 12f, 2.5f)
                circle(19f, 5f, 2.5f)
                circle(19f, 19f, 2.5f)
                path(7f, 11f, 17f, 6f)
                path(7f, 13f, 17f, 18f)
            }
            "chevron" -> {
                path(9f, 5f, 16f, 12f, 9f, 19f)
            }
            "refresh" -> {
                drawArc(
                    color,
                    35f,
                    290f,
                    false,
                    topLeft = Offset(4 * unit, 4 * unit),
                    size = androidx.compose.ui.geometry.Size(16 * unit, 16 * unit),
                    style = stroke,
                )
                path(16f, 3f, 20f, 7f, 15f, 7f)
            }
            "filter" -> {
                path(3f, 4f, 21f, 4f, 14f, 12f, 14f, 19f, 10f, 21f, 10f, 12f, 3f, 4f)
            }
            "back" -> {
                path(15f, 4f, 7f, 12f, 15f, 20f)
            }
            "rename" -> {
                path(4f, 20f, 5f, 15f, 17f, 3f, 21f, 7f, 9f, 19f, 4f, 20f)
                path(14f, 6f, 18f, 10f)
            }
            "copy" -> {
                path(8f, 7f, 21f, 7f, 21f, 21f, 8f, 21f, 8f, 7f)
                path(16f, 3f, 3f, 3f, 3f, 17f)
            }
            "move" -> {
                path(3f, 7f, 9f, 7f, 11f, 10f, 21f, 10f, 21f, 21f, 3f, 21f, 3f, 7f)
                path(12f, 3f, 20f, 3f, 20f, 7f)
                path(15f, 6f, 20f, 3f)
            }
            "delete" -> {
                path(4f, 6f, 20f, 6f)
                path(8f, 6f, 8f, 3f, 16f, 3f, 16f, 6f)
                path(6f, 6f, 7f, 21f, 17f, 21f, 18f, 6f)
                path(10f, 10f, 10f, 17f)
                path(14f, 10f, 14f, 17f)
            }
            "info" -> {
                circle(12f, 12f, 9f)
                circle(12f, 7f, .5f)
                path(12f, 11f, 12f, 17f)
            }
            "check" -> {
                path(4f, 12f, 10f, 18f, 21f, 6f)
            }
            "home" -> {
                path(3f, 10f, 12f, 3f, 21f, 10f)
                path(5f, 9f, 5f, 21f, 10f, 21f, 10f, 15f, 14f, 15f, 14f, 21f, 19f, 21f, 19f, 9f)
            }
            "transfer" -> {
                path(7f, 3f, 7f, 20f, 3f, 16f)
                path(7f, 20f, 11f, 16f)
                path(17f, 21f, 17f, 4f, 13f, 8f)
                path(17f, 4f, 21f, 8f)
            }
            "settings" -> {
                circle(12f, 12f, 7f)
                circle(12f, 12f, 2.5f)
                for (i in 0..7) {
                    val a = i * Math.PI / 4
                    path(
                        (12 + 8 * kotlin.math.cos(a)).toFloat(),
                        (12 + 8 * kotlin.math.sin(a)).toFloat(),
                        (12 + 10 * kotlin.math.cos(a)).toFloat(),
                        (12 + 10 * kotlin.math.sin(a)).toFloat(),
                    )
                }
            }
            "search" -> {
                circle(10f, 10f, 6.5f)
                path(15f, 15f, 21f, 21f)
            }
            "more" -> {
                listOf(5f, 12f, 19f).forEach {
                    drawCircle(color, 1.5f * unit, Offset(12 * unit, it * unit))
                }
            }
            "folder" -> {
                val p = Path()
                p.moveTo(2 * unit, 6 * unit)
                p.lineTo(9 * unit, 6 * unit)
                p.lineTo(11 * unit, 9 * unit)
                p.lineTo(22 * unit, 9 * unit)
                p.lineTo(21 * unit, 20 * unit)
                p.lineTo(3 * unit, 20 * unit)
                p.close()
                drawPath(p, color)
                path(3f, 7f, 3f, 4f, 9f, 4f, 11f, 7f, 20f, 7f)
            }
            "video" -> {
                path(3f, 4f, 21f, 4f, 21f, 20f, 3f, 20f, 3f, 4f)
                path(10f, 8f, 16f, 12f, 10f, 16f, 10f, 8f)
            }
            "audio" -> {
                path(9f, 17f, 9f, 5f, 20f, 3f, 20f, 15f)
                circle(6f, 18f, 3f)
                circle(17f, 16f, 3f)
            }
            "image" -> {
                path(3f, 3f, 21f, 3f, 21f, 21f, 3f, 21f, 3f, 3f)
                circle(8f, 8f, 2f)
                path(3f, 19f, 9f, 13f, 13f, 17f, 17f, 12f, 21f, 17f)
            }
            "upload",
            "download" -> {
                val down = name == "download"
                path(12f, if (down) 3f else 18f, 12f, if (down) 18f else 3f)
                path(
                    7f,
                    if (down) 13f else 8f,
                    12f,
                    if (down) 18f else 3f,
                    17f,
                    if (down) 13f else 8f,
                )
                path(3f, 18f, 3f, 22f, 21f, 22f, 21f, 18f)
            }
            "sort" -> {
                path(4f, 5f, 20f, 5f)
                path(4f, 12f, 15f, 12f)
                path(4f, 19f, 10f, 19f)
            }
            "empty" -> {
                path(3f, 8f, 21f, 8f, 21f, 21f, 3f, 21f, 3f, 8f)
                path(3f, 8f, 7f, 3f, 17f, 3f, 21f, 8f)
                path(9f, 14f, 15f, 14f)
            }
            else -> {
                path(5f, 2f, 15f, 2f, 20f, 7f, 20f, 22f, 5f, 22f, 5f, 2f)
                path(15f, 2f, 15f, 7f, 20f, 7f)
                path(8f, 12f, 17f, 12f)
                path(8f, 17f, 15f, 17f)
            }
        }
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
    close: () -> Unit,
    official: (String) -> Unit,
) {
    var value by rememberSaveable(initial) { mutableStateOf(initial) }
    var pwd by rememberSaveable(initial) { mutableStateOf("") }
    CloudDialog(
        onDismissRequest = close,
        title = { Text(if (model.is115) "打开 115 分享" else "打开百度网盘分享") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CloudTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("分享链接") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                CloudTextField(
                    value = pwd,
                    onValueChange = { pwd = it.take(4) },
                    label = { Text("提取码（可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    if (model.is115) "使用当前 CK 浏览及转存分享；权限与安全验证由 115 决定。"
                    else "客户端会先尝试官方接口；需要安全验证时可跳转百度官方页面。",
                    fontSize = 12.sp,
                    color = CloudMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank() && !model.busy,
                onClick = {
                    close()
                    model.openShare(value, pwd)
                },
            ) {
                Text("打开并读取")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (!model.is115) official(value)
                    close()
                }
            ) {
                Text(if (model.is115) "取消" else "官方页面")
            }
        },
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
private fun ShareBrowserDialog(model: CloudModel) {
    val share = model.shareListing ?: return
    var destination by
        rememberSaveable(model.app.session.accountId(), share.link.url) {
            mutableStateOf(model.path)
        }
    var chooseDestination by remember { mutableStateOf(false) }
    CloudDialog(
        onDismissRequest = { model.shareListing = null },
        title = { Text("分享资源") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    share.link.url,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = CloudBlue,
                )
                Text(
                    "${share.directory} · ${share.nodes.size} 项",
                    fontSize = 12.sp,
                    color = CloudMuted,
                )
                if (share.directory != (if (model.is115) "0" else "/"))
                    TextButton(
                        onClick = {
                            model.shareDirectory(
                                if (model.is115) "0" else parentPath(share.directory)
                            )
                        }
                    ) {
                        Text("返回上级")
                    }
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(share.nodes, key = { it.remoteId }) { n ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = n.remoteId in model.shareSelected,
                                onCheckedChange = {
                                    model.shareSelected =
                                        if (n.remoteId in model.shareSelected)
                                            model.shareSelected - n.remoteId
                                        else model.shareSelected + n.remoteId
                                },
                            )
                            Text(
                                n.name,
                                Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (n.directory)
                                TextButton(
                                    onClick = {
                                        model.shareDirectory(
                                            if (model.is115) n.remoteId else n.path
                                        )
                                    }
                                ) {
                                    Text("打开")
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
                onClick = { model.saveShare(destination) },
            ) {
                Text("保存已选")
            }
        },
        dismissButton = { TextButton(onClick = { model.shareListing = null }) { Text("关闭") } },
    )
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
            if (model.selected.isNotEmpty())
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { model.selected = emptySet() }) { Text("取消") }
                    Text("已选 ${model.selected.size} 项", Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            model.selected = model.sortedFiles(true).map { it.path }.toSet()
                        }
                    ) {
                        Text("全选")
                    }
                }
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
                                open = {
                                    if (model.selected.isNotEmpty()) model.toggle(n) else open(n)
                                },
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
private fun FileActionsMenu(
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
