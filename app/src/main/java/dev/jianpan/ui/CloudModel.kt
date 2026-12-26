package dev.jianpan.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.CookieManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.jianpan.CloudApp
import dev.jianpan.CloudNotice
import dev.jianpan.DownloadNotice
import dev.jianpan.core.*
import dev.jianpan.playback.HdrMode
import dev.jianpan.playback.MusicActivity
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import dev.jianpan.transfer.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal enum class SearchScope(val key: String, val label: String) {
    ALL("all", "所有网盘"),
    DRIVE("drive", "本网盘"),
    FOLDER("folder", "当前文件夹"),
}

class CloudModel
@JvmOverloads
constructor(
    application: Application,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(application) {
    val app = application as CloudApp
    internal val fusion = DriveFusion(app)
    private val appSettings = app.getSharedPreferences("settings", 0)
    var grid by mutableStateOf(appSettings.getBoolean("gridView", false))
        private set
    var recentGrid by mutableStateOf(appSettings.getBoolean("recentGridView", false))
        private set
    var recentHidden by mutableStateOf(appSettings.getBoolean("recentHidden", false))
        private set

    fun toggleGrid() {
        grid = !grid
        appSettings.edit().putBoolean("gridView", grid).apply()
    }

    fun toggleRecentGrid() {
        recentGrid = !recentGrid
        appSettings.edit().putBoolean("recentGridView", recentGrid).apply()
    }

    fun toggleRecentVisibility() {
        recentHidden = !recentHidden
        appSettings.edit().putBoolean("recentHidden", recentHidden).apply()
    }

    var listingFailure by mutableStateOf("")
        private set
    var searchFailure by mutableStateOf("")
        private set
    var authWarning by mutableStateOf(false)
        private set
    private var boundApi = app.api
    val api
        get() = boundApi

    val is115
        get() = app.is115

    private var verifiedProfile = app.profile.id
    private var accountScope = newAccountScope()

    private fun newAccountScope() =
        CoroutineScope(
            viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job])
        )

    private val prefs
        get() = app.getSharedPreferences(app.profile.settingsStorage, 0)

    private val gate = Mutex()
    private var verifiedOwner = app.session.accountId()
    private val restoredBrowse =
        savedState.get<Bundle>("browse")?.takeIf {
            app.session.loggedIn() &&
                it.getString("profile") == app.profile.id &&
                it.getString("owner") == app.session.accountId()
        }
    val magnetSearch by lazy { MagnetSearchState(app.magnetSearch, viewModelScope) }
    var defaultResourceTab by mutableStateOf(
        ResourceTab.entries.find { it.name == appSettings.getString("defaultResourceTab", null) }
            ?: ResourceTab.SHARES
    )
        private set
    val resourceSearch by lazy { ResourceSearchState(app.resourceSearch, viewModelScope, defaultResourceTab) }

    fun updateDefaultResourceTab(tab: ResourceTab) {
        defaultResourceTab = tab
        appSettings.edit().putString("defaultResourceTab", tab.name).apply()
    }

    internal var pageOrigin: Offset? = null
        private set

    fun openPage(destination: Int, origin: Offset? = null) {
        if (destination == 3 && page != destination) resourceSearch.tab = defaultResourceTab
        if (destination != page) pageOrigin = origin.takeIf { page == dev.jianpan.HOME }
        page = destination
    }
    internal var transferTab by mutableIntStateOf(0)
    var page by mutableIntStateOf(restoredBrowse?.getInt("page")?.coerceIn(0, dev.jianpan.FAVORITES) ?: dev.jianpan.HOME)
    var path by
        mutableStateOf(
            runCatching { cloudPath(restoredBrowse?.getString("path") ?: "/") }.getOrDefault("/")
        )
    var files by mutableStateOf<List<Node>>(emptyList())
    var hasSession by mutableStateOf(app.session.loggedIn())
        private set

    var restoringSession by mutableStateOf(hasSession)
        private set

    var listingLoading by mutableStateOf(false)
        private set

    var account by mutableStateOf<Account?>(restoreAccount())
    var busy by mutableStateOf(false)
    internal var fileOperationLabel by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf("")
    internal var notice by mutableStateOf<CloudNotice?>(null)

    internal fun showMessage(text: String) {
        if (text.isNotBlank()) notice = CloudNotice(text)
    }
    var selected by mutableStateOf<Set<String>>(emptySet())
    internal var batchRenameTargets by mutableStateOf(emptyList<Node>())
    internal var batchRenameResult by mutableStateOf(emptyList<RenameRow>())
        private set
    var history by mutableStateOf(loadHistory())
    var searching by mutableStateOf(restoredBrowse?.getBoolean("searching") ?: false)
    var query by mutableStateOf(restoredBrowse?.getString("query").orEmpty())
    private var searchTarget by mutableStateOf(appSettings.getString("searchDriveSource", null))

    // At the merged root a specific drive can be selected without switching the active account.
    internal val currentDrive: CloudProvider
        get() = if (page == dev.jianpan.FILES && path == "/") fusion.source ?: app.profile.provider
            else app.profile.provider

    internal val searchSource: CloudProvider?
        get() = when (searchTarget) {
            null -> if (path == "/") fusion.source else app.profile.provider
            SearchScope.DRIVE.key, SearchScope.FOLDER.key -> currentDrive
            // A saved provider ID is an explicit choice from the existing drive picker.
            else -> CloudProvider.entries.firstOrNull { it.id == searchTarget }
        }

    internal val searchScope: SearchScope
        get() = when {
            searchTarget == SearchScope.FOLDER.key -> SearchScope.FOLDER
            searchSource != null -> SearchScope.DRIVE
            else -> SearchScope.ALL
        }

    internal val currentFolder get() = if (page == dev.jianpan.FILES) path else "/"
    private val searchDirectory get() = if (searchScope == SearchScope.FOLDER) currentFolder else "/"

    internal fun changeSearchScope(scope: SearchScope, input: String, provider: CloudProvider? = null) {
        val target = provider?.id ?: scope.key
        if (target == searchTarget) return
        searchTarget = target
        appSettings.edit().putString("searchDriveSource", target).apply()
        selected = emptySet()
        searchResults = emptyList()
        if (input.isNotBlank()) search(input)
    }
    private val sortPreferences
        get() = FolderSortPreferences(prefs)

    private var defaultOrder by mutableStateOf(sortPreferences.defaultOrder())
    var foldersFirst by mutableStateOf(sortPreferences.foldersFirst)
        private set

    private var resolvedSort by
        mutableStateOf(sortPreferences.resolve(app.session.accountId(), path))
    private val activeOrder
        get() = if (searching) defaultOrder else resolvedSort.order

    val sort
        get() = activeOrder.mode

    val sortDescending
        get() = activeOrder.descending

    val onlyCurrentFolderSort
        get() = !searching && resolvedSort.source == path

    val sortIncludesChildren
        get() = onlyCurrentFolderSort && resolvedSort.descendants

    val sortSourceDescription
        get() =
            when {
                searching -> "使用账号默认排序"
                onlyCurrentFolderSort ->
                    if (sortIncludesChildren) "独立设置 · 同时应用于所有层级子文件夹" else "独立设置 · 重启后保留"
                resolvedSort.source != null -> "继承自 ${api.displayPath(resolvedSort.source!!)}"
                else -> "使用账号默认排序；开启后可独立设置"
            }

    var searchResults by mutableStateOf<List<Node>>(emptyList())
    var searchLoading by mutableStateOf(false)
    private var searchJob: Job? = null
    private var searchVersion = 0
    var pendingDownloads by mutableStateOf<List<Node>?>(null)
    private var downloadAccounts = emptyMap<String, Pair<String, String>>()
    var downloadTree by mutableStateOf(prefs.getString("downloadTree", "").orEmpty())
        private set

    var downloadFolderName by
        mutableStateOf(prefs.getString("downloadFolderName", "尚未选择目录").orEmpty())
        private set

    private var browsingFilter = restoredBrowse?.getInt("browsingFilter") ?: 0
    var filter by mutableIntStateOf(restoredBrowse?.getInt("filter")?.coerceIn(0, 5) ?: 0)
    var shareListing by mutableStateOf<ShareListing?>(null)
        private set
    var shareFolders by mutableStateOf<List<Node>>(emptyList())
        private set
    data class ShareChoice(val node: Node, val parents: Set<String>)
    var shareSelected by mutableStateOf<Map<String, ShareChoice>>(emptyMap())
        private set
    val shareParentSelected get() = shareFolders.any { it.remoteId in shareSelected }
    var hdrMode by
        mutableStateOf(
            HdrMode.parse(app.getSharedPreferences("settings", 0).getString("hdrMode", null))
        )
        private set

    fun updateHdrMode(value: HdrMode) {
        PlaybackService.endPlayback(app)
        hdrMode = value
        app.getSharedPreferences("settings", 0).edit().putString("hdrMode", value.name).apply()
        showMessage("已设置${value.label}，请重新打开视频")
    }

    var autoBackground by mutableStateOf(prefs.getBoolean("autoBackground", false))
    private var browseJob: Job? = null
    private var browseVersion = 0
    private val listStates = LinkedHashMap<String, LazyListState>(16, .75f, true)
    val listKey
        get() = listKey(searching)

    private fun listKey(searchMode: Boolean): String {
        val source = if (searchMode) "$searchScope:$searchSource" else fusion.source
        return "${app.session.accountId()}:$source:$path:$searchMode:${if (searchMode) query else ""}:$sort:$sortDescending:$filter:$foldersFirst"
    }

    fun listState(searchMode: Boolean = searching): LazyListState =
        listStates
            .getOrPut(listKey(searchMode)) { LazyListState() }
            .also {
                while (listStates.size > 100) listStates.remove(listStates.keys.first())
            }

    var cacheBytes by mutableLongStateOf(0)
        private set

    val transfers
        get() = app.transfers.state

    init {
        account?.let { app.loadAvatar(it.avatar) }
        restoredBrowse?.let {
            listStates[listKey] =
                LazyListState(
                    it.getInt("index").coerceAtLeast(0),
                    it.getInt("offset").coerceAtLeast(0),
                )
        }
        if (app.session.loggedIn()) verify(forceAccount = false)
        if (searching && query.isNotBlank()) search(query)
        viewModelScope.launch {
            app.transfers.confirmedUploads.collect { (owner, node) ->
                if (node.provider == app.profile.provider.id && owner == app.session.accountId() &&
                    parentPath(node.path) == path) {
                    files = files.filterNot { it.path == node.path } + node
                }
            }
        }
    }

    fun saveBrowseState() {
        val list = listState()
        savedState["browse"] =
            Bundle().apply {
                putString("profile", app.profile.id)
                putString("owner", app.session.accountId())
                putString("path", path)
                putInt("page", page)
                putInt("filter", filter)
                putInt("browsingFilter", browsingFilter)
                putBoolean("searching", searching)
                putString("query", query)
                putInt("index", list.firstVisibleItemIndex)
                putInt("offset", list.firstVisibleItemScrollOffset)
            }
    }

    private fun loadHistory(): List<String> = runCatching {
        JSONArray(prefs.getString("history", "[]")).strings()
    }
        .getOrDefault(emptyList())

    fun removeHistory(items: Set<String>) {
        history = history.filterNot { it in items }
        prefs.edit().putString("history", JSONArray(history).toString()).apply()
    }

    private fun remember(word: String) {
        history = (listOf(word) + history.filterNot { it == word }).take(100)
        prefs.edit().putString("history", JSONArray(history).toString()).apply()
    }

    fun runTask(block: suspend () -> Unit) = runTask(null, block)

    private fun runTask(fileLabel: String?, block: suspend () -> Unit) {
        val profileId = app.profile.id
        accountScope.launch {
            gate.withLock {
                if (profileId != app.profile.id) return@withLock
                busy = true
                fileOperationLabel = fileLabel
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (profileId == app.profile.id) error = requestError(e, "操作失败")
                } finally {
                    if (profileId == app.profile.id) {
                        busy = false
                        fileOperationLabel = null
                    }
                }
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = cloudIo { block() }

    private fun restoreAccount(): Account? = runCatching {
        if (!app.session.loggedIn() || app.session.accountId().isBlank()) return@runCatching null
        val j = JSONObject(prefs.getString("accountSnapshot", "")!!)
        if (j.optString("owner") != app.session.accountId()) return@runCatching null
        Account(
            j.getString("name"),
            j.optString("avatar"),
            j.optInt("vip"),
            j.optLong("used"),
            j.optLong("total"),
            j.optString("uk"),
        )
    }
        .getOrNull()

    private fun saveAccount(a: Account, refreshAvatar: Boolean = false) {
        app.profiles.rename(app.profile.id, a.name)
        prefs
            .edit()
            .putString(
                "accountSnapshot",
                JSONObject()
                    .put("owner", app.session.accountId())
                    .put("name", a.name)
                    .put("avatar", a.avatar)
                    .put("vip", a.vip)
                    .put("used", a.used)
                    .put("total", a.total)
                    .put("uk", a.uk)
                    .put("updatedAt", System.currentTimeMillis())
                    .toString(),
            )
            .apply()
        app.loadAvatar(a.avatar, refreshAvatar)
    }

    private fun freshAccount(): Account? = account?.takeIf {
        runCatching {
                val snapshot = JSONObject(prefs.getString("accountSnapshot", "")!!)
                snapshot.optString("owner") == app.session.accountId() &&
                    System.currentTimeMillis() - snapshot.optLong("updatedAt") in
                        0 until 15 * 60_000
            }
            .getOrDefault(false)
    }

    /** A standalone cloud-download window can log in or change accounts while home is stopped. */
    fun syncSession() {
        val profileChanged = verifiedProfile != app.profile.id
        if (!profileChanged && (restoringSession || busy)) return
        val owner = app.session.accountId()
        val loggedIn = app.session.loggedIn()
        if (!profileChanged && verifiedOwner == owner && hasSession == loggedIn) return
        authWarning = false
        listingFailure = ""
        accountScope.cancel()
        accountScope = newAccountScope()
        boundApi = app.api
        batchRenameTargets = emptyList()
        batchRenameResult = emptyList()
        verifiedProfile = app.profile.id
        restoringSession = false
        busy = false
        fileOperationLabel = null
        browseJob?.cancel()
        ++browseVersion
        account = null
        files = emptyList()
        selected = emptySet()
        path = "/"
        closeSearch()
        listStates.clear()
        history = loadHistory()
        restoreSort()
        downloadTree = prefs.getString("downloadTree", "").orEmpty()
        downloadFolderName = prefs.getString("downloadFolderName", "尚未选择目录").orEmpty()
        autoBackground = prefs.getBoolean("autoBackground", false)
        pendingDownloads = null
        closeShare()
        error = ""
        notice = null
        listingLoading = false
        filter = 0
        verifiedOwner = owner
        hasSession = loggedIn
        account = restoreAccount()
        account?.let { app.loadAvatar(it.avatar) }
        if (loggedIn) verify(forceAccount = false)
    }

    fun switchProfile(id: String) {
        app.activateProfile(id)
        syncSession()
    }

    fun removeAccount(id: String) {
        val previous = app.profile.id
        runCatching { app.removeAccount(id) }.onFailure { error = requestError(it, "删除账号失败") }
        if (previous != app.profile.id) syncSession()
    }

    fun addAccount(provider: CloudProvider) {
        switchProfile(app.profiles.add(provider).id)
    }

    fun verify(forceAccount: Boolean = true) {
        val session = app.session
        val api = this.api
        val profileId = app.profile.id
        hasSession = app.session.loggedIn()
        restoringSession = hasSession
        runTask {
            val cachedAccount = if (forceAccount) null else freshAccount()
            if (cachedAccount == null) api.reset()
            try {
                val owner = session.accountId()
                val target = path
                val version = ++browseVersion
                coroutineScope {
                    // Existing sessions can load the directory while quota/account metadata is
                    // fetched.
                    val listing =
                        if (owner.isNotBlank()) async { loadDirectory(target, false, version) }
                        else null
                    val connected =
                        cachedAccount ?: io { api.account().also { session.bindAccount(it.uk) } }
                    if (profileId != app.profile.id) return@coroutineScope
                    // A web login clears the bound account first, so a blank owner also means the
                    // previous account's path and list state must not carry over.
                    if (owner != app.session.accountId()) {
                        listing?.cancelAndJoin()
                        io { app.clearCloudCache() }
                        files = emptyList()
                        listStates.clear()
                        path = "/"
                        restoreSort()
                        closeSearch()
                    }
                    if (!app.session.loggedIn()) return@coroutineScope
                    authWarning = false
                    account = connected
                    verifiedOwner = app.session.accountId()
                    if (cachedAccount == null) saveAccount(connected, refreshAvatar = forceAccount)
                    CloudCleanupWorker.reconcile(app)
                    if (listing != null && owner == app.session.accountId()) listing.await()
                    else loadDirectory(path, false, ++browseVersion)
                }
                selected = emptySet()
            } catch (e: PanException) {
                if (profileId != app.profile.id) throw e
                if (e.code in setOf(-6, -7, 110, 111)) {
                    authWarning = true
                    hasSession = false
                    account = null
                    files = emptyList()
                    io {
                        app.session.clear()
                        app.clearCloudCache()
                    }
                    prefs.edit().remove("accountSnapshot").apply()
                    return@runTask
                }
                throw e
            } finally {
                if (profileId == app.profile.id) restoringSession = false
            }
        }
    }

    fun loginCookie(cookie: String) {
        val session = app.session
        val api = this.api
        val profileId = app.profile.id
        runTask {
            restoringSession = true
            var imported = false
            var authenticated = false
            try {
                browseJob?.cancelAndJoin()
                app.stopAccountWork()
                io { session.importCookie(cookie) }
                imported = true
                io { app.clearCloudCache() }
                account = null
                files = emptyList()
                listStates.clear()
                api.reset()
                val connected = io { api.account().also { session.bindAccount(it.uk) } }
                if (profileId != app.profile.id) return@runTask
                account = connected
                verifiedOwner = app.session.accountId()
                hasSession = true
                authWarning = false
                authenticated = true
                saveAccount(connected)
                CloudCleanupWorker.reconcile(app)
                path = "/"
                restoreSort()
                closeSearch()
                loadDirectory(path, true, ++browseVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (profileId != app.profile.id) throw e
                // A listing failure after authentication must not discard valid credentials.
                if (imported && !authenticated) {
                    session.clear()
                    api.reset()
                    account = null
                    files = emptyList()
                    hasSession = false
                }
                throw e
            } finally {
                if (profileId == app.profile.id) restoringSession = false
            }
        }
    }

    private suspend fun loadDirectory(target: String, force: Boolean, version: Int) {
        val owner = app.session.accountId()
        listingFailure = ""
        val cached = io { if (owner.isBlank()) null else app.directoryCache.read(owner, target) }
        if (version != browseVersion) return
        if (cached != null) files = cached.files
        if (cached != null && cached.fresh && !force) {
            listingLoading = false
            return
        }
        val preserveCurrent = path == target && files.isNotEmpty()
        listingLoading = true
        val epoch = app.cache.generation
        try {
            coroutineScope {
                val updates = Channel<List<Node>>(Channel.CONFLATED)
                val display = launch {
                    if (preserveCurrent) return@launch
                    for (batch in updates) if (
                        version == browseVersion &&
                            path == target &&
                            !searching
                    )
                        files = batch
                }
                try {
                    val loaded = cloudIo {
                        api.listProgressive(target) {
                            if (!preserveCurrent) updates.trySend(it)
                        }
                    }
                    updates.close()
                    display.join()
                    if (version == browseVersion && path == target) files = loaded
                    if (owner.isNotBlank())
                        io { app.directoryCache.write(owner, target, loaded, epoch) }
                } finally {
                    updates.close()
                    display.cancel()
                }
            }
        } catch (error: Exception) {
            if (error !is CancellationException && version == browseVersion) listingFailure = requestError(error, "目录读取失败")
            throw error
        } finally {
            if (version == browseVersion) listingLoading = false
        }
    }

    fun browse(target: String, force: Boolean = false, resetFilter: Boolean = true) {
        val valid = cloudPath(target)
        val version = ++browseVersion
        browseJob?.cancel()
        val previousPath = path
        path = valid
        restoreSort()
        // Keep a populated list visible while refreshing the same directory.
        val memory = app.directoryCache.peek(app.session.accountId(), valid)
        if (memory != null) files = memory.files else if (previousPath != valid) files = emptyList()
        closeSearch()
        selected = emptySet()
        if (resetFilter) filter = 0
        listingLoading = true
        browseJob = accountScope.launch {
            try {
                loadDirectory(valid, force, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (version == browseVersion) error = requestError(e, "无法加载文件")
            } finally {
                if (version == browseVersion) listingLoading = false
            }
        }
    }

    fun refresh() {
        fusion.revision++
        if (account != null || hasSession) {
            if (searching && query.isNotBlank()) search(query, force = true)
            else browse(path, force = true, resetFilter = false)
        }
    }

    fun readCacheUsage() {
        accountScope.launch { cacheBytes = io { app.cache.size() + app.avatars.size() } }
    }

    fun changeCacheLimit(mb: Int) = runTask {
        io { app.setCacheLimit(mb) }
        readCacheUsage()
    }

    fun clearCache() = runTask {
        io { app.clearCloudCache() }
        cacheBytes = 0
    }

    fun beginSearch() {
        closeSearch()
        browsingFilter = filter
        filter = 0
        searching = true
        query = ""
        searchResults = emptyList()
        selected = emptySet()
    }

    fun closeSearch() {
        if (searching) filter = browsingFilter
        ++searchVersion
        searchJob?.cancel()
        searching = false
        query = ""
        searchResults = emptyList()
        selected = emptySet()
        searchLoading = false
        searchFailure = ""
    }

    fun search(word: String, force: Boolean = false) {
        val w = word.trim()
        searchFailure = ""
        if (w.isBlank()) return
        searchJob?.cancel()
        val version = ++searchVersion
        searching = true
        val previousQuery = query
        query = w
        selected = emptySet()
        searchLoading = true
        val owner = app.session.accountId()
        if (searchSource?.let { it != app.profile.provider } == true || !hasSession || owner.isBlank()) {
            searchResults = emptyList()
            searchLoading = false
            if (hasSession && owner.isNotBlank()) remember(w)
            return
        }
        val directory = searchDirectory
        val cached = app.searchCache.read(owner, w, directory)
        if (cached != null) searchResults = cached
        else if (previousQuery != w) searchResults = emptyList()
        remember(w)
        if (cached != null && !force) {
            searchLoading = false
            return
        }
        val epoch = app.searchCache.generation
        searchJob = accountScope.launch {
            try {
                val result = cloudIo { api.search(w, directory) }
                if (version == searchVersion) {
                    searchResults = result
                    app.searchCache.write(owner, w, result, epoch, directory)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (version == searchVersion) searchFailure = requestError(e, "搜索失败")
            } finally {
                if (version == searchVersion) searchLoading = false
            }
        }
    }

    private fun shown(search: Boolean): List<Node> {
        val merged = when {
            search -> fusion.combined(searchResults, searchSource, query)
            path == "/" -> fusion.combined(files, fusion.source, null)
            else -> files
        }
        val all = if (filter == 5) merged.filter { !it.directory && (it.text || it.extension in
            setOf("pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub")) } else merged
        return sortedNodes(all, sort, sortDescending, if (filter == 5) 0 else filter, foldersFirst)
            .distinctBy { it.identity }
    }

    private val displayedFiles by derivedStateOf { shown(false) }
    private val displayedSearch by derivedStateOf { shown(true) }

    fun sortedFiles(searchMode: Boolean = searching) =
        if (searchMode) displayedSearch else displayedFiles

    fun changeSort(value: Int) {
        val order = activeOrder.select(value)
        // Editing an inherited rule creates a local override, never changes the ancestor.
        if (!searching && resolvedSort.source != null) {
            sortPreferences.setFolder(app.session.accountId(), path, order)
        } else {
            sortPreferences.setDefault(order)
        }
        restoreSort()
    }

    private fun restoreSort() {
        foldersFirst = sortPreferences.foldersFirst
        defaultOrder = sortPreferences.defaultOrder()
        resolvedSort = sortPreferences.resolve(app.session.accountId(), path)
    }

    fun updateFoldersFirst(enabled: Boolean) {
        sortPreferences.foldersFirst = enabled
        foldersFirst = enabled
    }

    fun setOnlyCurrentFolderSort(enabled: Boolean) {
        if (searching || enabled == onlyCurrentFolderSort) return
        val owner = app.session.accountId()
        if (enabled) {
            if (owner.isBlank()) {
                error = "请先登录后设置文件夹排序"
                return
            }
            sortPreferences.setFolder(owner, path, activeOrder)
        } else sortPreferences.clearFolder(owner, path)
        restoreSort()
    }

    fun setSortIncludesChildren(enabled: Boolean) {
        if (!onlyCurrentFolderSort) return
        sortPreferences.setChildren(app.session.accountId(), path, enabled)
        restoreSort()
    }

    fun selectionKey(node: Node) = if (node.provider == app.profile.provider.id) node.path else node.identity

    fun toggle(f: Node) {
        val key = selectionKey(f)
        selected = if (key in selected) selected - key else selected + key
    }

    fun selectDisplayedFiles(invert: Boolean = false) {
        selected = sortedFiles().asSequence().map(::selectionKey).filterNot { invert && it in selected }.toSet()
    }

    fun selection() = sortedFiles().filter { selectionKey(it) in selected }

    internal fun closeBatchRename() {
        batchRenameTargets = emptyList()
        batchRenameResult = emptyList()
    }

    internal fun renameBatch(plan: List<RenameRow>) {
        if (busy || plan.any { it.problem.isNotEmpty() } || plan.map { it.node } != batchRenameTargets) return
        val changes = plan.filter { it.changed }
        if (changes.isEmpty()) return
        val drive = app.linkedDrive(app.profile) ?: return
        val groups = changes.groupBy { parentPath(it.node.path) }
        runTask("正在核对原文件") {
            fun checkSession() = check(drive.valid() && app.profile.id == drive.profile.id && drive.api === api) {
                "账号已变化，请重新选择"
            }
            checkSession()
            if (batchRenameResult.isNotEmpty() || batchRenameTargets != plan.map { it.node }) return@runTask
            val fresh = io {
                groups.keys.associateWith { parent ->
                    checkSession()
                    drive.api.list(parent)
                }
            }
            val checked = io { checkRenameTargets(changes, fresh) }
            if (checked.any { it.problem.isNotBlank() }) {
                batchRenameResult = checked.map { if (it.problem.isNotEmpty()) it else it.copy(problem = "未提交") }
                return@runTask
            }
            browseJob?.cancelAndJoin()
            searchJob?.cancelAndJoin()
            ++browseVersion
            ++searchVersion
            searchLoading = false
            val result = mutableListOf<RenameRow>()
            val renamed = linkedMapOf<Node, String>()
            try {
                for ((parent, group) in groups) {
                    for (batch in group.chunked(50)) {
                        checkSession()
                        fileOperationLabel = "正在重命名 ${result.size} / ${changes.size}"
                        val update = batch.associate { it.node to it.name }
                        var failure = ""
                        try {
                            io { drive.api.renameBatch(update) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = requestError(e, "提交失败")
                        }
                        checkSession()
                        val confirmed = try {
                            val listing = io { drive.api.list(parent) }
                            checkSession()
                            if (searching && parent == path) files = listing
                            io { confirmedRenames(batch, listing).toSet() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptySet()
                        }
                        checkSession()
                        for (row in batch) {
                            if (row in confirmed) {
                                renamed[row.node] = row.name
                                result.add(row)
                            } else result.add(row.copy(problem = failure.ifBlank { "未确认，请刷新目录核对" }))
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    app.directoryCache.invalidate(drive.owner, groups.keys + path)
                    app.searchCache.invalidate()
                }
                if (drive.valid() && app.profile.id == drive.profile.id && renamed.isNotEmpty()) {
                    fusion.filesChanged("rename", renamed.keys.toList(), renamed = renamed)
                }
            }
            batchRenameResult = result.sortedBy { it.problem.isEmpty() }
            selected = emptySet()
            reload()
        }
    }

    internal fun deleteAcrossDrives(targets: List<Node>) {
        if (targets.all { it.provider == app.profile.provider.id }) {
            manage("delete", targets)
            return
        }
        val groups = targets.groupBy { it.provider }
        val drives = runCatching { groups.keys.associateWith { fusion.drive(it) } }
            .getOrElse { error = it.message.orEmpty(); return }
        runTask("正在删除 ${targets.size} 个项目") {
            val results = mutableListOf<String>()
            for ((provider, nodes) in groups) {
                val drive = drives.getValue(provider)
                val label = drive.profile.provider.label
                try {
                    io {
                        check(drive.valid()) { "登录状态已变化" }
                        drive.api.manage("delete", nodes)
                    }
                    if (drive.valid()) fusion.filesChanged("delete", nodes)
                    results += "$label 已删除 ${nodes.size} 项"
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    results += "$label：${requestError(failure, "删除未确认，请刷新核对")}"
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) {
                        app.directoryCache.invalidate(drive.owner, nodes.map { parentPath(it.path) } + "/")
                        app.searchCache.invalidate()
                    }
                }
            }
            selected = emptySet()
            showMessage(results.joinToString("；"))
            refresh()
        }
    }

    fun mkdir(name: String, committed: () -> Unit = {}) {
        val parent = path
        runTask {
            io {
                api.mkdir(parent, name)
                app.directoryCache.invalidate(app.session.accountId(), listOf(parent))
                app.searchCache.invalidate()
            }
            committed()
            reload()
        }
    }

    fun manage(op: String, target: List<Node>, destination: String = "", newName: String = "", committed: () -> Unit = {}) =
        runTask(
            when (op) {
                "delete" -> "正在删除 ${target.size} 个项目"
                "move" -> "正在移动文件"
                "copy" -> "正在复制文件"
                "rename" -> "正在重命名"
                else -> "正在处理文件"
            }
        ) {
            val operationApi = api
            val owner = app.session.accountId()
            val sourcePath = path
            browseJob?.cancelAndJoin()
            ++browseVersion
            searchJob?.cancelAndJoin()
            ++searchVersion
            searchLoading = false
            val failure =
                try {
                    io { operationApi.manage(op, target, destination, newName) }
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    e
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) {
                        app.directoryCache.invalidate(
                            owner,
                            target.map { parentPath(it.path) } +
                                listOf(sourcePath) +
                                listOfNotNull(destination.takeIf { it.isNotBlank() }),
                        )
                        app.searchCache.invalidate()
                    }
                }
            if (failure == null) {
                if (operationApi === api && owner == app.session.accountId()) fusion.filesChanged(op, target, destination, newName)
                committed()
            }
            try {
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw failure ?: e
            }
            if (failure != null) {
                selected =
                    selected.intersect(
                        (if (searching) searchResults else files).map { it.path }.toSet()
                    )
                throw failure
            }
            selected = emptySet()
            if (op == "delete" && target.size > 1) showMessage("已删除 ${target.size} 个项目")
        }

    private suspend fun reload() {
        if (searching && query.isNotBlank()) {
            search(query, force = true)
            searchJob?.join()
        }
        else {
            browseJob?.cancelAndJoin()
            loadDirectory(path, true, ++browseVersion)
        }
    }

    fun share(target: List<Node>, password: String, days: Int, done: (String) -> Unit) = runTask {
        val link = io { api.share(target, password, days) }
        done(link)
    }

    suspend fun openShare(text: String, password: String) {
        val link = ShareLink.parse(text)
        val profile = app.profile.id
        val shareApi = api
        require(link.provider == app.profile.provider) { "请打开当前网盘的分享链接" }
        gate.withLock {
            check(profile == app.profile.id && shareApi === api) { "账号已切换，请重新打开分享" }
            val owner = app.session.accountId()
            val code = password.ifBlank { link.password }
            val listing = io { shareApi.openShare(link.copy(password = code), code) }
            currentCoroutineContext().ensureActive()
            check(profile == app.profile.id && shareApi === api && owner == app.session.accountId()) { "账号已切换，请重新打开分享" }
            closeShare()
            shareListing = listing
        }
    }

    fun closeShare() {
        shareListing = null
        shareFolders = emptyList()
        shareSelected = emptyMap()
    }

    fun toggleShareNode(node: Node) {
        if (busy || shareParentSelected) return
        val id = node.remoteId
        shareSelected = if (id in shareSelected) shareSelected - id else
            shareSelected.filterValues { id !in it.parents } +
                (id to ShareChoice(node, shareFolders.map { it.remoteId }.toSet()))
    }

    fun shareDirectory(folder: Node?) {
        val current = shareListing ?: return
        val next = if (folder == null) shareFolders.dropLast(1) else shareFolders + folder
        val directory = if (is115) next.lastOrNull()?.remoteId ?: "0" else next.lastOrNull()?.path ?: "/"
        runTask {
            if (shareListing !== current) return@runTask
            val listing = io { api.shareList(current, directory) }
            if (shareListing === current) {
                shareFolders = next
                shareListing = listing
            }
        }
    }

    fun saveShare(destination: String) = runTask {
        val s = shareListing ?: return@runTask
        require(s.link.provider == app.profile.provider) { "请使用分享所属网盘的账号保存" }
        val files = shareSelected.values.map { it.node }
        require(files.isNotEmpty()) { "请勾选要保存的文件或文件夹" }
        io {
            api.saveShare(s, files, destination)
            app.directoryCache.invalidate(app.session.accountId(), listOf(destination))
            app.searchCache.invalidate()
        }
        closeShare()
        showMessage("分享资源已保存到 $destination")
        if (account != null) reload()
    }

    internal fun mediaFiles() = when {
        searching -> sortedFiles()
        page == dev.jianpan.HOME -> fusion.recents()
        page == dev.jianpan.FAVORITES -> fusion.favorites()
        else -> sortedFiles()
    }

    fun play(node: Node, transcode: Boolean = false, animation: Bundle? = null, visible: List<Node> = sortedFiles()) {
        saveBrowseState()
        val queue = dev.jianpan.playback.BrowsePlaybackQueue.capture(app.session.accountId(), app.profile.id, visible, node)
        app.browsePlaybackQueue = queue
        val activity = if (node.audio && !node.video) MusicActivity::class.java else PlayerActivity::class.java
        app.startActivity(
            Intent(app, activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("node", node.json().toString())
                .putExtra("owner", app.session.accountId())
                .putExtra("title", node.name)
                .putExtra("queueToken", queue.token)
                .putExtra("compatible", transcode)
                .putExtra("background", autoBackground), animation
        )
    }

    fun download(target: List<Node>) {
        downloadAccounts = runCatching {
            target.map { it.provider }.distinct().associateWith { provider ->
                val drive = fusion.drive(provider)
                drive.profile.id to drive.owner
            }
        }.getOrElse { error = it.message.orEmpty(); return }
        pendingDownloads = target
    }

    fun chooseDownloadTree(uri: Uri) = runTask {
        val label = io {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            DocumentDownloads.checkWritable(app, uri)
            DocumentDownloads.label(app, uri)
        }
        downloadTree = uri.toString()
        downloadFolderName = label
        prefs
            .edit()
            .putString("downloadTree", downloadTree)
            .putString("downloadFolderName", label)
            .apply()
    }

    fun confirmDownload() {
        val targets = pendingDownloads ?: return
        val tree = downloadTree
        if (tree.isBlank()) {
            error = "请先选择下载目录"
            return
        }
        val drives = runCatching {
            targets.map { it.provider }.distinct().associateWith { provider ->
                val drive = fusion.drive(provider)
                check(downloadAccounts[provider] == (drive.profile.id to drive.owner)) { "下载账号已变化，请重新选择" }
                drive
            }
        }.getOrElse { pendingDownloads = null; error = it.message.orEmpty(); return }
        pendingDownloads = null
        runTask {
            val context = currentCoroutineContext()
            val entries = io {
                DocumentDownloads.checkWritable(app, Uri.parse(tree))
                val out = linkedMapOf<String, Pair<Node, String>>()
                fun collect(node: Node, relative: String) {
                    context.ensureActive()
                    val drive = drives.getValue(node.provider)
                    check(drive.valid()) { "账号已变化，请重新选择" }
                    if (node.directory) {
                        DocumentDownloads.createDirectory(app, Uri.parse(tree), relative)
                        drive.api.list(node.path).forEach {
                            check(it.provider == node.provider) { "文件来源与目录不一致" }
                            collect(it, "$relative/${validName(it.name)}")
                        }
                    } else out.putIfAbsent(node.identity, node to relative)
                }
                val separate = targets.mixed
                targets.forEach {
                    val folder = if (separate) CloudProvider.from(it.provider).label + "/" else ""
                    collect(it, folder + validName(it.name))
                }
                out.values.toList()
            }
            entries.forEach { (node, relative) ->
                val drive = drives.getValue(node.provider)
                check(drive.valid()) { "账号已变化，请重新选择" }
                val task = Transfer(upload = false, node = node, local = "", treeUri = tree, relativePath = relative,
                    owner = drive.owner, linkedProfile = if (drive.profile.id == app.profile.id) "" else drive.profile.id)
                io {
                    app.transfers.add(task)
                    TransferWorker.enqueue(app, app.transfers, task.id)
                }
            }
            notice = DownloadNotice(entries.size)
            selected = emptySet()
        }
    }

    fun upload(uris: List<Uri>) {
        val destination = path
        runTask {
            require(account != null) { "请先登录网盘账号" }
            val uploadApi = api
            val owner = app.session.accountId()
            val context = currentCoroutineContext()
            io {
                uris.forEach { uri ->
                    context.ensureActive()
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    var name = "上传文件"
                    var size = 0L
                    app.contentResolver
                        .query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                            null,
                            null,
                            null,
                        )
                        ?.use { c ->
                            if (c.moveToFirst()) {
                                name = c.getString(0)
                                size = if (c.isNull(1)) 0 else c.getLong(1)
                            }
                        }
                    validName(name)
                    val id = UUID.randomUUID().toString()
                    val stage = File(app.filesDir, "uploads/$id").apply { parentFile?.mkdirs() }
                    if (size > 0)
                        check(stage.parentFile!!.usableSpace > size + 32L * 1024 * 1024) {
                            "设备存储空间不足，无法准备上传"
                        }
                    try {
                        app.contentResolver.openInputStream(uri)?.use { input ->
                            stage.outputStream().use { output ->
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    context.ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                            }
                        } ?: error("无法读取所选文件")
                        context.ensureActive()
                        val node = uploadApi.uploadNode(destination, name, stage.length())
                        context.ensureActive()
                        app.transfers.add(
                            Transfer(
                                id = id,
                                upload = true,
                                node = node,
                                local = stage.absolutePath,
                                owner = owner,
                            )
                        )
                        TransferWorker.enqueue(app, app.transfers, id)
                    } catch (e: Exception) {
                        stage.delete()
                        throw e
                    }
                }
            }
            showMessage("已加入 ${uris.size} 个上传任务")
        }
    }

    fun transferAction(t: Transfer, action: String) {
        when (action) {
            "pause" -> TransferWorker.pause(app, app.transfers, t.id)
            "resume" -> {
                val current = app.transfers.get(t.id) ?: return
                if (current.status != PAUSED && current.status != ERROR) return
                if (
                    current.owner.isNotBlank() && if (current.linkedProfile.isNotBlank()) {
                        app.profiles.entries.find { it.id == current.linkedProfile && it.provider.id == current.node.provider }
                            ?.let(app::storedSession)?.let { it.loggedIn() && it.accountId() == current.owner } == true
                    } else app.session.loggedIn() && current.owner == app.session.accountId()
                )
                    TransferWorker.enqueue(
                        app,
                        app.transfers,
                        current.id,
                        retry = current.status == ERROR,
                    )
                else {
                    error = "请登录创建此任务的网盘账号后继续"
                }
            }
            "remove" -> runTask { io { TransferWorker.remove(app, app.transfers, t.id) } }
            "open" -> {
                val current = app.transfers.get(t.id) ?: return
                if (current.status != DONE || current.upload) return
                val f = File(current.local)
                if (!current.local.startsWith("content://") && !f.exists()) {
                    error = "本地文件已不存在"
                    return
                }
                val uri =
                    if (current.local.startsWith("content://")) Uri.parse(current.local)
                    else FileProvider.getUriForFile(app, app.packageName + ".files", f)
                runCatching {
                    app.startActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(
                                uri,
                                app.contentResolver.getType(uri)
                                    ?: android.webkit.MimeTypeMap.getSingleton()
                                        .getMimeTypeFromExtension(current.node.extension)
                                    ?: "*/*",
                            )
                            .addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                    )
                }
                    .onFailure { error = "没有可打开此格式的应用，请导出文件" }
            }
        }
    }

    fun export(t: Transfer, uri: Uri) = runTask {
        io {
            app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                val source =
                    if (t.local.startsWith("content://"))
                        app.contentResolver.openInputStream(Uri.parse(t.local))
                    else File(t.local).takeIf { it.exists() }?.inputStream()
                requireNotNull(source) { "本地文件已不存在" }.use { it.copyTo(out) }
            } ?: error("无法写入所选位置")
        }
        showMessage("文件已导出")
    }

    fun logout() {
        prefs.edit().remove("recent:${app.session.accountId()}").apply()
        authWarning = false
        listingFailure = ""
        accountScope.cancel()
        accountScope = newAccountScope()
        busy = false
        fileOperationLabel = null
        PlaybackService.endPlayback(app)
        browseJob?.cancel()
        ++browseVersion
        listingLoading = false
        hasSession = false
        restoringSession = false
        listStates.clear()
        prefs.edit().remove("accountSnapshot").apply()
        accountScope.launch(Dispatchers.IO) { app.clearCloudCache() }
        transfers.value
            .filter { it.status == RUNNING || it.status == QUEUED }
            .forEach { TransferWorker.pause(app, app.transfers, it.id) }
        app.session.clear()
        app.profiles.rename(app.profile.id, "未登录")
        verifiedOwner = ""
        app.mediaAuths.clear()
        api.reset()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        account = null
        files = emptyList()
        selected = emptySet()
        path = "/"
        restoreSort()
        searching = false
        query = ""
        closeShare()
        closeSearch()
        pendingDownloads = null
    }

    fun updateAutoBackground(value: Boolean) {
        autoBackground = value
        prefs.edit().putBoolean("autoBackground", value).apply()
    }
}
