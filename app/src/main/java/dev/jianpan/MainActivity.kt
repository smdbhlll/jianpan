package dev.jianpan

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.util.lerp
import androidx.core.app.ActivityOptionsCompat
import kotlin.math.roundToInt
import dev.jianpan.core.AccountProfile
import dev.jianpan.core.CloudDownloadLink
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import dev.jianpan.core.ShareLink
import dev.jianpan.core.parentPath
import dev.jianpan.core.requestError
import dev.jianpan.transfer.DocumentDownloads
import dev.jianpan.ui.BindDrives
import dev.jianpan.ui.BrowserFilters
import dev.jianpan.ui.CloudDownloadActivity
import dev.jianpan.ui.CloudDownloadDialog
import dev.jianpan.ui.CloudModel
import dev.jianpan.ui.DriveWarnings
import dev.jianpan.ui.FavoritesScreen
import dev.jianpan.ui.FilesScreen
import dev.jianpan.ui.HomeScreen
import dev.jianpan.ui.LoginActivity
import dev.jianpan.ui.MagnetSaveDialog
import dev.jianpan.ui.MagnetSearchScreen
import dev.jianpan.ui.ManagementPage
import dev.jianpan.ui.BatchRenameDialog
import dev.jianpan.ui.OfflineTasksScreen
import dev.jianpan.ui.PictureDialog
import dev.jianpan.ui.PictureGallery
import dev.jianpan.ui.RecycleBinScreen
import dev.jianpan.ui.ResourceAccountDialog
import dev.jianpan.ui.ResourceSearchControls
import dev.jianpan.ui.ResourceSearchScreen
import dev.jianpan.ui.ResourceTab
import dev.jianpan.ui.SearchReveal
import dev.jianpan.ui.SettingsScreen
import dev.jianpan.ui.SpaceAnalysisScreen
import dev.jianpan.ui.TextPreviewDialog
import dev.jianpan.ui.TransferTabs
import dev.jianpan.ui.TransfersScreen
import dev.jianpan.ui.mixed
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : PrivacyActivity() {
    private val model: CloudModel by viewModels()
    private var incoming by mutableStateOf<String?>(null)

    override fun createContent(savedInstanceState: Bundle?) {
        enableCloudEdgeToEdge()
        if (savedInstanceState != null) incoming = savedInstanceState.getString("pendingIncoming")
        else if (acceptIntent(intent)) {
            finish()
            return
        }
        setContent { CloudScreen(model, incoming) { incoming = null } }
    }

    override fun acceptNewIntent(intent: Intent) {
        acceptIntent(intent)
    }

    override fun resumeContent() {
        model.syncSession()
        model.fusion.recentVersion++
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
        }.getOrElse {
            model.error = it.message ?: "分享链接无效"
            return false
        }
        (application as CloudApp).ensureProvider(link.provider)
        model.syncSession()
        incoming = value
        return false
    }

    override fun saveContent(outState: Bundle) {
        model.saveBrowseState()
        outState.putString("pendingIncoming", incoming)
    }

    override fun onStop() {
        if (!(application as CloudApp).privacyLock.locked) model.saveBrowseState()
        super.onStop()
    }
}

private data class Route(
    val profile: String,
    val owner: String,
    val operation: String,
    val nodes: List<Node>,
    val origin: Offset?,
    val mediaFiles: List<Node>?,
)

private data class LoginRequest(val origin: Offset? = null)

@Composable
fun CloudScreen(model: CloudModel, incoming: String?, consume: () -> Unit) {
    CloudTheme {
        var route by remember { mutableStateOf<Route?>(null) }
        var accountLogin by remember { mutableStateOf<LoginRequest?>(null) }
        var resourceProfile by rememberSaveable { mutableStateOf("") }
        var resourceLink by rememberSaveable { mutableStateOf<String?>(null) }
        key(model.app.profile.id) {
            CloudScreenContent(
                model,
                incoming,
                consume,
                accountLogin,
                { accountLogin = it },
                route,
                { route = it },
                resourceLink.takeIf { model.app.profile.id == resourceProfile },
                { resourceLink = null },
            ) { target, link ->
                if (target != model.app.profile.id) model.switchProfile(target)
                resourceProfile = target
                resourceLink = link
            }
        }
        dev.jianpan.playback.SleepExitDialog()
    }
}

@Composable
private fun CloudScreenContent(
    model: CloudModel,
    incoming: String?,
    consume: () -> Unit,
    accountLogin: LoginRequest?,
    requestAccountLogin: (LoginRequest?) -> Unit,
    route: Route?,
    setRoute: (Route?) -> Unit,
    resourceLink: String?,
    consumeResource: () -> Unit,
    routeResource: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val managementOwner = model.app.session.accountId()
    var managementPage by rememberSaveable(model.app.profile.id, managementOwner) {
        mutableStateOf<ManagementPage?>(null)
    }
    val settingsList = rememberLazyListState()
    val homeList = rememberLazyListState()

    val snackbar = remember { SnackbarHostState() }
    var cookieDialog by remember { mutableStateOf<LoginRequest?>(null) }
    var cloudDownload by rememberSaveable { mutableStateOf<String?>(null) }
    var searchSave by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudRequestVersion by rememberSaveable { mutableIntStateOf(0) }
    fun openCloudDownload(link: String) {
        cloudRequestVersion++
        cloudDownload = link
    }
    val peer = model.fusion.peer
    var newFolder by remember(managementOwner) { mutableStateOf(false) }
    var rename by remember(managementOwner) { mutableStateOf<Node?>(null) }
    var deletion by remember(managementOwner, peer?.profile?.id, peer?.owner) { mutableStateOf<List<Node>?>(null) }
    var destination by remember(managementOwner) { mutableStateOf<Pair<String, List<Node>>?>(null) }
    var sharing by remember(managementOwner) { mutableStateOf<List<Node>?>(null) }
    var openLink by rememberSaveable { mutableStateOf<String?>(null) }
    var previewOrigin by remember { mutableStateOf<Offset?>(null) }
    var switchResource by rememberSaveable { mutableStateOf<String?>(null) }
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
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
        }.onFailure {
            model.error = if (it is android.content.ActivityNotFoundException) "没有可用的浏览器，请复制链接在官方端查看"
            else requestError(it, "无法打开官方分享页")
        }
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
    var details by remember(managementOwner, peer?.profile?.id, peer?.owner) { mutableStateOf<Node?>(null) }
    var textPreview by remember { mutableStateOf<Node?>(null) }
    var picture by remember(managementOwner) { mutableStateOf<PictureGallery?>(null) }
    var exportTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val downloadFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) model.chooseDownloadTree(uri)
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) model.upload(list)
    }
    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val task = exportTaskId?.let(model.app.transfers::get)
        if (uri != null && task != null) model.export(task, uri)
        exportTaskId = null
    }
    val host = LocalView.current
    val reduced = LocalReduceMotion.current
    fun doLogin(origin: Offset? = null) {
        if (model.is115) cookieDialog = LoginRequest(origin)
        else {
            val options = if (origin == null || reduced) null else {
                val location = IntArray(2)
                host.getLocationOnScreen(location)
                ActivityOptionsCompat.makeScaleUpAnimation(host, origin.x.toInt() - location[0], origin.y.toInt() - location[1], 1, 1)
            }
            login.launch(Intent(context, LoginActivity::class.java), options)
        }
    }
    LaunchedEffect(accountLogin) {
        if (accountLogin != null) {
            doLogin(accountLogin.origin)
            requestAccountLogin(null)
        }
    }
    fun bind(provider: CloudProvider, origin: Offset? = null) {
        val target = model.app.profile.takeIf { it.provider == provider } ?: model.app.preferred(provider)
        if (target == null) model.addAccount(provider)
        else if (target.id != model.app.profile.id) model.switchProfile(target.id)
        requestAccountLogin(LoginRequest(origin))
    }
    fun activate(target: AccountProfile, operation: String, nodes: List<Node> = emptyList(), origin: Offset? = null) {
        val owner = model.app.storedSession(target).accountId()
        val mediaFiles = nodes.singleOrNull()?.takeIf {
            !it.directory && !it.video && (it.audio || it.image) && operation in setOf("open", "play")
        }?.let { model.mediaFiles() }
        if (target.id != model.app.profile.id) model.switchProfile(target.id)
        setRoute(Route(target.id, owner, operation, nodes, origin, mediaFiles))
    }
    fun create(operation: String, provider: CloudProvider, origin: Offset? = null) {
        if (operation == "share") { openLink = ""; return }
        val target = model.app.preferred(provider)
        if (target == null || !model.app.storedSession(target).loggedIn()) bind(provider, origin)
        else activate(target, operation, origin = origin)
    }
    fun play(node: Node, compatible: Boolean = false) {
        val files = if (node.audio && !node.video) route?.mediaFiles ?: model.mediaFiles() else model.sortedFiles()
        model.fusion.visit(node)
        val origin = model.fusion.mediaOrigin
        val animation = if (reduced) null else android.app.ActivityOptions.makeScaleUpAnimation(
            host,
            (host.width * origin.pivotFractionX).toInt(),
            (host.height * origin.pivotFractionY).toInt(),
            1,
            1,
        ).toBundle()
        model.play(node, compatible, animation, files)
    }
    fun action(name: String, nodes: List<Node>, origin: Offset? = null) {
        if (nodes.isEmpty()) return
        if (nodes.mixed && name !in setOf("download", "delete")) {
            model.showMessage("暂不支持跨网盘同时执行此操作")
            return
        }
        if (nodes.first().provider != model.app.profile.provider.id && name !in setOf("download", "delete", "info")) {
            val drive = model.fusion.peer
            if (drive == null || !drive.valid() || drive.profile.provider.id != nodes.first().provider) {
                model.error = "账号已变化，请重新选择"
                return
            }
            activate(drive.profile, name, nodes, origin)
            return
        }
        if (name == "open" || name == "info" || name == "preview") previewOrigin = origin
        when (name) {
            "open" -> nodes.singleOrNull()?.let { node ->
                when {
                    node.directory -> { model.openPage(FILES, origin); model.browse(node.path) }
                    node.video || node.audio -> play(node)
                    node.image -> picture = PictureGallery(node, route?.mediaFiles ?: model.mediaFiles())
                    node.text -> { model.fusion.visit(node); textPreview = node }
                    else -> details = node
                }
            }
            "rename" -> if (nodes.size == 1) rename = nodes.single() else model.batchRenameTargets = nodes
            "delete" -> deletion = nodes
            "copy", "move" -> destination = name to nodes
            "share" -> sharing = nodes
            "download" -> model.download(nodes)
            "preview" -> textPreview = nodes.singleOrNull()?.also(model.fusion::visit)
            "info" -> details = nodes.singleOrNull()
            "compatible" -> nodes.singleOrNull()?.let { play(it, true) }
            "play" -> nodes.singleOrNull()?.let { play(it) }
        }
    }
    LaunchedEffect(route) {
        if (route != null) {
            setRoute(null)
            if (route.profile != model.app.profile.id || route.owner != model.app.session.accountId()) {
                model.error = "账号已变化，请重新选择"
            } else when (route.operation) {
                "mkdir" -> newFolder = true
                "upload" -> upload.launch(arrayOf("*/*"))
                "offline" -> openCloudDownload("")
                "tasks" -> { model.transferTab = 2; model.openPage(TRANSFER, route.origin) }
                else -> action(route.operation, route.nodes, route.origin)
            }
        }
    }
    val open: (Node) -> Unit = { action("open", listOf(it)) }
    LaunchedEffect(incoming) {
        if (incoming != null) {
            managementPage = null
            if (model.is115 && CloudDownloadLink.looksLikeLink(incoming)) {
                runCatching { CloudDownloadLink.fromText(incoming) }
                    .onSuccess { openCloudDownload(it.url) }
                    .onFailure { model.error = it.message ?: "下载链接无效" }
            } else {
                consumeResource()
                model.closeShare()
                openLink = incoming
            }
            consume()
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { model.notice }.collect { notice ->
            if (notice != null) {
                model.notice = null
                snackbar.showSnackbar(notice.message)
            }
        }
    }
    BackHandler(
        enabled =
            model.selected.isNotEmpty() ||
                model.searching ||
                model.path != "/" && model.page == FILES ||
                model.page == RESOURCES || model.page == FAVORITES,
    ) {
        when {
            model.selected.isNotEmpty() -> model.selected = emptySet()
            model.searching -> model.closeSearch()
            model.page == RESOURCES || model.page == FAVORITES -> model.openPage(HOME)
            else -> model.browse(parentPath(model.path))
        }
    }
    BindDrives(model)
    Box(Modifier.fillMaxSize().background(CloudBg)) {
        CloudShell(
            model = model,
            snackbar = snackbar,
            management = managementPage != null,
            action = ::action,
            dialogs = {
                if (model.pendingDownloads != null) {
                    DownloadDestinationSheet(
                        model,
                        choose = {
                            downloadFolderPicker.launch(DocumentDownloads.initialLocation(model.downloadTree))
                        },
                        start = {
                            if (Build.VERSION.SDK_INT >= 33) {
                                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            model.confirmDownload()
                        },
                    )
                }
                switchResource?.let { value ->
                    val target = if (value.startsWith("magnet:")) CloudProvider.CLOUD115 else ShareLink.parse(value).provider
                    ResourceAccountDialog(
                        model,
                        target,
                        if (value.startsWith("magnet:")) null else ({ officialShare(value) }),
                        { switchResource = null },
                    ) { profile ->
                        switchResource = null
                        routeResource(profile, value)
                    }
                }
                if (resourceLink != null && !model.hasSession && cookieDialog == null) {
                    CloudDialog(
                        onDismissRequest = consumeResource,
                        title = { Text("登录${model.app.profile.provider.label}", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                                Text("请先登录目标网盘，再打开或保存这条资源。", style = CloudType.bodyMedium, color = CloudMuted)
                                if (!resourceLink.startsWith("magnet:")) {
                                    CloudTextButton(onClick = { officialShare(resourceLink) }) {
                                        Text("先在官方分享页查看", style = CloudType.labelMedium)
                                    }
                                }
                            }
                        },
                        confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = { doLogin() }) { Text("登录") } },
                        dismissButton = { ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = consumeResource) { Text("取消") } },
                    )
                }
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
                cookieDialog?.let { request ->
                    CompositionLocalProvider(LocalRevealOrigin provides request.origin) {
                        CookieDialog({ cookieDialog = null }, busy = model.busy) { ck -> model.loginCookie(ck) }
                    }
                }
                if (newFolder) {
                    InputDialog("新建文件夹", "名称", "", { newFolder = false }, busy = model.busy) { name ->
                        model.mkdir(name) { newFolder = false }
                    }
                }
                if (model.batchRenameTargets.isNotEmpty()) BatchRenameDialog(model)
                rename?.let { node ->
                    InputDialog("重命名", "名称", node.name, { rename = null }, node.directory, model.busy) { name ->
                        model.manage("rename", listOf(node), newName = name) { rename = null }
                    }
                }
                deletion?.let { list ->
                    CloudDialog(
                        onDismissRequest = { deletion = null },
                        title = { Text("删除 ${list.size} 个项目？", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = {
                            Text(
                                if (list.mixed) "将同时删除百度网盘 ${list.count { it.provider == "baidu" }} 项与 115 网盘 ${list.count { it.provider == "115" }} 项。"
                                else "所选文件和文件夹将从${CloudProvider.from(list.first().provider).label}删除。请确认选择内容。",
                                style = CloudType.bodyMedium,
                                color = CloudMuted,
                            )
                        },
                        confirmButton = {
                            ActionButton(
                                modifier = Modifier.fillMaxWidth(),
                                danger = true,
                                onClick = {
                                    deletion = null
                                    model.deleteAcrossDrives(list)
                                },
                            ) {
                                Text("删除", color = CloudRed)
                            }
                        },
                        dismissButton = {
                            ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { deletion = null }) { Text("取消") }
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
                        OpenShareDialog(
                            model,
                            initial,
                            searchedShare != null,
                            { if (searchedShare != null) consumeResource() else openLink = null },
                            { link ->
                                val target = model.app.preferred(link.provider) ?: model.app.profiles.add(link.provider)
                                routeResource(target.id, link.url + if (link.password.isBlank()) "" else " 提取码：${link.password}")
                            },
                            { url, code -> officialShare(url, code, verifyBaidu = !model.is115) },
                        )
                    }
                }
                model.shareListing?.let { listing ->
                    ShareBrowserDialog(model) { officialShare(listing.link.url, listing.link.password) }
                }
                CompositionLocalProvider(LocalRevealOrigin provides previewOrigin) {
                    details?.let { node ->
                        FileInfoDialog(node, { details = null }) {
                            details = null
                            model.download(listOf(node))
                        }
                    }
                    textPreview?.let { node -> TextPreviewDialog(model, node) { textPreview = null } }
                }
                picture?.let { gallery ->
                    PictureDialog(model, gallery, close = { picture = null }) { name, node ->
                        picture = null
                        action(name, listOf(node))
                    }
                }
                if (model.error.isNotBlank()) {
                    CloudDialog(
                        onDismissRequest = { model.error = "" },
                        title = { Text("操作提示", style = CloudType.titleLarge, color = CloudColors.primary) },
                        text = { Text(model.error, style = CloudType.bodyMedium, color = CloudMuted) },
                        confirmButton = {
                            ActionButton(modifier = Modifier.fillMaxWidth(), onClick = { model.error = "" }) { Text("知道了") }
                        },
                    )
                }
            },
        ) { page ->
            when (managementPage) {
                ManagementPage.SPACE -> SpaceAnalysisScreen(model) { managementPage = null }
                ManagementPage.RECYCLE -> RecycleBinScreen(model) { managementPage = null }
                ManagementPage.OFFLINE -> OfflineTasksScreen(model) { managementPage = null }
                null -> SearchReveal(model, ::bind, open, ::action) { onIconPosition ->
                    val hasSearch = page == HOME || page == FILES
                    val pageTitle = when (page) {
                        HOME -> "首页"
                        FILES -> "文件"
                        TRANSFER -> "传输"
                        RESOURCES -> "资源搜索"
                        FAVORITES -> "收藏"
                        else -> "设置"
                    }
                    val expandableTitle = !LocalWide.current && page == SETTINGS
                    val scrollBehavior = key(page, model.path, model.fusion.source, model.grid) {
                        MiuixScrollBehavior(
                            rememberTopAppBarState(
                                initialHeightOffsetLimit = if (expandableTitle) -Float.MAX_VALUE else 0f,
                            ),
                        )
                    }
                    if (hasSearch) {
                        SideEffect {
                            scrollBehavior.state.heightOffsetLimit = 0f
                            scrollBehavior.state.heightOffset = 0f
                        }
                    }
                    LaunchedEffect(page, model.transferTab) {
                        if (page == TRANSFER) {
                            scrollBehavior.state.heightOffset = 0f
                            scrollBehavior.state.contentOffset = 0f
                        }
                    }
                    val filesListState = model.listState(false)
                    val density = LocalDensity.current
                    val collapsePx = remember(density) { with(density) { 36.dp.toPx() } }
                    val expandPx = remember(density) { with(density) { 8.dp.toPx() } }
                    val blurStartPx = remember(density) { with(density) { 2.dp.toPx() } }
                    var searchCollapsed by remember(page, model.path, model.fusion.source, model.grid) {
                        mutableStateOf(
                            when (page) {
                                FILES -> !model.grid && (
                                    filesListState.firstVisibleItemIndex > 0 ||
                                        filesListState.firstVisibleItemScrollOffset > collapsePx
                                    )
                                HOME -> homeList.firstVisibleItemIndex > 0 ||
                                    homeList.firstVisibleItemScrollOffset > collapsePx
                                else -> false
                            },
                        )
                    }
                    var headerScrolled by remember(page, model.path, model.fusion.source, model.grid) {
                        mutableStateOf(searchCollapsed)
                    }
                    LaunchedEffect(page, model.grid, filesListState, homeList, scrollBehavior) {
                        if (!hasSearch) {
                            searchCollapsed = false
                            headerScrolled = false
                            return@LaunchedEffect
                        }
                        snapshotFlow {
                            val scrolled = when (page) {
                                FILES -> if (!model.grid) {
                                    if (filesListState.firstVisibleItemIndex > 0) Float.MAX_VALUE
                                    else filesListState.firstVisibleItemScrollOffset.toFloat()
                                } else {
                                    (-scrollBehavior.state.contentOffset).coerceAtLeast(0f)
                                }
                                HOME -> if (homeList.firstVisibleItemIndex > 0) Float.MAX_VALUE
                                else homeList.firstVisibleItemScrollOffset.toFloat()
                                else -> 0f
                            }
                            scrolled to (scrollBehavior.state.overscrollOffset < -1f)
                        }.collect { (scrolled, overscrolling) ->
                            headerScrolled = scrolled > blurStartPx || overscrolling
                            if (!searchCollapsed && scrolled > collapsePx) {
                                searchCollapsed = true
                            } else if (searchCollapsed && scrolled < expandPx) {
                                searchCollapsed = false
                            }
                        }
                    }
                    val searchCollapseProgress by animateFloatAsState(
                        targetValue = if (searchCollapsed) 1f else 0f,
                        animationSpec = if (LocalReduceMotion.current) snap()
                        else spring(dampingRatio = 0.90f, stiffness = 320f),
                        label = "search-bar-morph",
                    )
                    val topBarBackdrop = rememberMiuixBackdrop()
                    val surfaceColor = CloudBg
                    val bandBrush = remember(surfaceColor) { GlassTopAppBarDefaults.bandBrush(surfaceColor) }
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = CloudBg,
                        contentWindowInsets = WindowInsets(0),
                        topBar = {
                            if (model.selected.isNotEmpty()) {
                                FileSelectionTopBar(model, defaultWindowInsetsPadding = false)
                            } else if (hasSearch) {
                                CloudSearchGlassTopBar(
                                    title = pageTitle,
                                    collapseProgress = searchCollapseProgress,
                                    isScrolled = headerScrolled,
                                    backdrop = topBarBackdrop,
                                    bandBrush = bandBrush,
                                    onIconPosition = onIconPosition,
                                    onSearch = model::beginSearch,
                                    trailingAction = {
                                        AccountSettingsButton(model) {
                                            settingsList.requestScrollToItem(0)
                                            model.openPage(SETTINGS)
                                        }
                                    },
                                    bottomContent = {
                                        DriveWarnings(model, ::bind)
                                        if (page == FILES) {
                                            Box(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg)) {
                                                BrowserFilters(model)
                                            }
                                            HorizontalDivider(
                                                thickness = CloudSpacing.hairline,
                                                color = CloudColors.divider,
                                            )
                                        }
                                    },
                                )
                            } else {
                                GlassTopAppBar(
                                    title = pageTitle,
                                    largeTitle = pageTitle,
                                    expandable = expandableTitle,
                                    progressiveBlur = topBarBackdrop != null,
                                    backdrop = topBarBackdrop,
                                    scrollBehavior = scrollBehavior,
                                    bandBrush = bandBrush,
                                    defaultWindowInsetsPadding = false,
                                    navigationIcon = {
                                        if (page == RESOURCES || page == FAVORITES) {
                                            GlassIconButton(onClick = { model.openPage(HOME) }) {
                                                CloudIcon("back", CloudColors.primary, CloudSpacing.icon)
                                            }
                                        }
                                    },
                                    actions = {
                                        if (page == SETTINGS) {
                                            AccountSwitcher(model)
                                        }
                                    },
                                    bottomContent = {
                                        if (page == TRANSFER) {
                                            TransferTabs(model) { create("tasks", CloudProvider.CLOUD115) }
                                        }
                                        if (page == RESOURCES) {
                                            ResourceSearchControls(model.resourceSearch, model.magnetSearch)
                                        }
                                    },
                                )
                            }
                        },
                    ) { innerPadding ->
                        CompositionLocalProvider(
                            LocalPageScrollBehavior provides scrollBehavior,
                            LocalTopBarPadding provides innerPadding.calculateTopPadding(),
                        ) {
                            Box(
                                Modifier.fillMaxSize()
                                    .then(if (topBarBackdrop != null) Modifier.layerBackdrop(topBarBackdrop) else Modifier)
                                    .background(CloudBg),
                            ) {
                                when (page) {
                                    HOME -> HomeScreen(
                                        model,
                                        homeList,
                                        ::bind,
                                        { openLink = "" },
                                        { origin -> create("offline", CloudProvider.CLOUD115, origin) },
                                        { node, origin -> action("open", listOf(node), origin) },
                                    )
                                    FAVORITES -> FavoritesScreen(model) { node, origin -> action("open", listOf(node), origin) }
                                    FILES -> FilesScreen(model, ::bind, open, ::action, ::create)
                                    TRANSFER -> TransfersScreen(model, { create("tasks", CloudProvider.CLOUD115) }) { task ->
                                        exportTaskId = task.id
                                        export.launch(task.node.name)
                                    }
                                    SETTINGS -> SettingsScreen(
                                        model,
                                        ::doLogin,
                                        { cookieDialog = LoginRequest() },
                                        { downloadFolderPicker.launch(DocumentDownloads.initialLocation(model.downloadTree)) },
                                        { provider -> model.addAccount(provider); requestAccountLogin(LoginRequest()) },
                                        settingsList,
                                        { managementPage = it },
                                    )
                                    RESOURCES -> if (model.resourceSearch.tab == ResourceTab.MAGNET) {
                                        MagnetSearchScreen(model.magnetSearch) { requestResource(it, CloudProvider.CLOUD115) }
                                    } else {
                                        ResourceSearchScreen(model.resourceSearch) { requestResource(it.text, it.link.provider) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudSearchGlassTopBar(
    title: String,
    collapseProgress: Float,
    isScrolled: Boolean,
    backdrop: LayerBackdrop?,
    bandBrush: Brush,
    onIconPosition: (Offset) -> Unit,
    onSearch: () -> Unit,
    trailingAction: @Composable () -> Unit,
    bottomContent: @Composable () -> Unit,
) {
    val t = collapseProgress.coerceIn(0f, 1f)
    val bandAlpha by animateFloatAsState(
        targetValue = if (isScrolled || t > 0.01f) 1f else 0f,
        animationSpec = if (LocalReduceMotion.current) snap() else tween(durationMillis = Motion.search),
        label = "search-header-band",
    )
    val surfaceColor = CloudBg
    val scrimBrush = remember(surfaceColor) {
        Brush.verticalGradient(
            0f to surfaceColor.copy(alpha = 0.72f),
            0.35f to surfaceColor.copy(alpha = 0.58f),
            0.70f to surfaceColor.copy(alpha = 0.36f),
            0.92f to surfaceColor.copy(alpha = 0.14f),
            1f to Color.Transparent,
        )
    }
    val progressiveGradient = remember { ProgressiveBlur.Top.copy(startFraction = 0.2f, curve = 0.65f) }
    val capsuleColor = if (CloudColors.isDark) MiuixTheme.colorScheme.surfaceContainerHigh else CloudColors.cardSurface
    val collapsedSize = CloudSpacing.avatarSmall
    val iconTint = lerpColor(CloudMuted, CloudColors.primary, t)
    val textAlpha = (1f - t * 2.1f).coerceIn(0f, 1f)
    val iconStartPadding = lerpDp(CloudSpacing.control, (collapsedSize - CloudSpacing.inset) / 2, t)

    Box(
        Modifier.fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        if (backdrop != null) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = bandAlpha }
                    .progressiveTextureBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        gradient = progressiveGradient,
                        blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
                        enabled = bandAlpha > 0.001f,
                    )
                    .drawWithContent {
                        drawContent()
                        if (bandAlpha > 0.001f) drawRect(brush = scrimBrush)
                    },
            )
        } else {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = bandAlpha }
                    .background(bandBrush),
            )
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Layout(
                modifier = Modifier.fillMaxWidth(),
                content = {
                    Text(
                        text = title,
                        style = CloudType.headlineMedium,
                        color = CloudColors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            val scale = lerp(1f, 0.84f, t)
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                    )
                    Box(
                        Modifier.graphicsLayer {
                            val scale = lerp(1f, 0.90f, t)
                            scaleX = scale
                            scaleY = scale
                        },
                    ) {
                        trailingAction()
                    }
                    Box(
                        Modifier.semantics { contentDescription = "搜索文件" }
                            .clip(CloudShape.pill)
                            .cloudSquircle(
                                color = capsuleColor,
                                cornerRadius = CloudRadius.pill,
                                borderColor = CloudColors.cardBorder,
                            )
                            .pressable(click = onSearch),
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(start = iconStartPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.onGloballyPositioned { coordinates ->
                                    onIconPosition(
                                        coordinates.positionOnScreen() +
                                            Offset(
                                                coordinates.size.width / 2f,
                                                coordinates.size.height / 2f,
                                            ),
                                    )
                                },
                            ) {
                                CloudIcon("search", iconTint, CloudSpacing.inset)
                            }
                            if (textAlpha > 0.01f) {
                                Text(
                                    "搜索网盘文件",
                                    color = CloudMuted,
                                    style = CloudType.bodyMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier
                                        .padding(start = CloudSpacing.sm, end = CloudSpacing.md)
                                        .graphicsLayer { alpha = textAlpha },
                                )
                            }
                        }
                    }
                },
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val horizontalPad = CloudSpacing.lg.roundToPx()
                val trailingGap = CloudSpacing.compact.roundToPx()
                val row1Height = lerp(CloudSpacing.touch.toPx(), CloudSpacing.tileIcon.toPx(), t)
                val expandedSearchHeight = CloudSpacing.preview.toPx()
                val expandedSearchGap = CloudSpacing.sm.toPx()
                val collapsedSearchPx = collapsedSize.toPx()
                val searchSlotHeight = lerp(expandedSearchHeight + expandedSearchGap, 0f, t)
                val totalHeight = (row1Height + searchSlotHeight).roundToInt()

                val trailingPlaceable = measurables[1].measure(
                    constraints.copy(minWidth = 0, minHeight = 0),
                )
                val titleMaxWidth = (
                    width - horizontalPad * 2 - trailingPlaceable.width - collapsedSearchPx.roundToInt() - trailingGap * 2
                    ).coerceAtLeast(0)
                val titlePlaceable = measurables[0].measure(
                    constraints.copy(minWidth = 0, maxWidth = titleMaxWidth, minHeight = 0),
                )

                val expandedW = (width - horizontalPad * 2).toFloat().coerceAtLeast(collapsedSearchPx)
                val currentW = lerp(expandedW, collapsedSearchPx, t).roundToInt().coerceAtLeast(1)
                val currentH = lerp(expandedSearchHeight, collapsedSearchPx, t).roundToInt().coerceAtLeast(1)
                val searchPlaceable = measurables[2].measure(Constraints.fixed(currentW, currentH))

                val expandedX = horizontalPad.toFloat()
                val collapsedX = (
                    width - horizontalPad - trailingPlaceable.width - trailingGap - collapsedSearchPx
                    ).coerceAtLeast(expandedX)
                val currentX = lerp(expandedX, collapsedX, t).roundToInt()
                val expandedY = row1Height + CloudSpacing.stroke.toPx()
                val collapsedY = (row1Height - collapsedSearchPx) / 2f
                val currentY = lerp(expandedY, collapsedY, t).roundToInt()

                layout(width, totalHeight) {
                    titlePlaceable.placeRelative(
                        x = horizontalPad,
                        y = ((row1Height - titlePlaceable.height) / 2f).roundToInt(),
                    )
                    trailingPlaceable.placeRelative(
                        x = width - horizontalPad - trailingPlaceable.width,
                        y = ((row1Height - trailingPlaceable.height) / 2f).roundToInt(),
                    )
                    searchPlaceable.placeRelative(
                        x = currentX,
                        y = currentY,
                    )
                }
            }
            bottomContent()
        }
    }
}

@Composable
internal fun SortSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        Text(label, Modifier.weight(1f), style = CloudType.bodyLarge, color = CloudColors.primary)
        CloudSwitch(checked)
    }
}
