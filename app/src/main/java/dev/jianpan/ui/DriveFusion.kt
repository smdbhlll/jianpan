package dev.jianpan.ui

import androidx.compose.runtime.*
import coil.ImageLoader
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray

internal val Node.identity get() = "$provider:$remoteId:$path"
internal val Node.savedKey get() = "$provider:$directory:${remoteId.takeUnless { it.isBlank() || it == "0" } ?: path}"
private val Node.recentEligible get() = !directory && (video || audio || image || text)
internal val List<Node>.mixed get() = any { it.provider != first().provider }

internal class DriveFusion(private val app: CloudApp) {
    var mediaOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
    var peer by mutableStateOf<LinkedDrive?>(null)
        private set
    var quota by mutableStateOf<Account?>(null)
        private set
    var loader by mutableStateOf<ImageLoader?>(null)
        private set
    private val settings = app.getSharedPreferences("settings", 0)
    private var fileScope by mutableStateOf(settings.getString("fileDriveSource", null))
    private var searchScope by mutableStateOf(settings.getString("searchDriveSource", null))
    val source get() = CloudProvider.entries.firstOrNull { it.id == fileScope }
    val searchSource get() = CloudProvider.entries.firstOrNull { it.id == (searchScope ?: fileScope) }
    var loading by mutableStateOf(false)
        private set
    var failure by mutableStateOf("")
        private set
    var expired by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
    var recentVersion by mutableIntStateOf(0)
    var favoriteVersion by mutableIntStateOf(0)
        private set
    private var lastRefresh = -1
    private var root by mutableStateOf<List<Node>>(emptyList())
    private var matches by mutableStateOf<List<Node>>(emptyList())
    private var searched by mutableStateOf("")

    fun chooseSource(provider: CloudProvider?, search: Boolean = false) {
        val scope = provider?.id ?: "all"
        if (search) searchScope = scope else fileScope = scope
        settings.edit().putString(if (search) "searchDriveSource" else "fileDriveSource", scope).apply()
    }

    fun attach(drive: LinkedDrive?) {
        peer = drive
        lastRefresh = -1
        root = emptyList()
        matches = emptyList()
        loading = false
        quota = null
        failure = ""
        expired = false
        loader?.shutdown()
        loader = drive?.let {
            ImageLoader.Builder(app).okHttpClient(it.client).diskCache(null).crossfade(Motion.image)
                .components { add(CachedImageFactory(it.client, app.cache, it.profile.provider)) }.build()
        }
    }

    fun drive(provider: String): LinkedDrive {
        val drive = if (app.profile.provider.id == provider) app.linkedDrive(app.profile) else peer
        check(drive != null && drive.profile.provider.id == provider && drive.valid()) { "账号已变化，请刷新后重试" }
        return drive
    }

    fun combined(active: List<Node>, search: Boolean, query: String, path: String): List<Node> {
        if (!search && path != "/") return active
        val filter = if (search) searchSource else source
        val secondary = if (!search) root else if (searched == query) matches else emptyList()
        return when (filter) {
            null -> active + secondary
            app.profile.provider -> active
            else -> secondary
        }
    }

    private fun warn(error: Exception) {
        if (error is CancellationException) throw error
        expired = error is PanException && error.code in setOf(-6, -7, 110, 111)
        failure = if (expired) "登录已失效，点击重新登录" else requestError(error, "加载失败，点击重试")
    }

    suspend fun capacity(drive: LinkedDrive) {
        try {
            val account = cloudIo { drive.api.account() }
            if (peer === drive && drive.valid()) quota = account
        } catch (error: Exception) {
            if (peer === drive) warn(error)
        }
    }

    suspend fun load(drive: LinkedDrive, query: String?) {
        val force = revision != lastRefresh && revision > 0
        lastRefresh = revision
        loading = true
        failure = ""
        expired = false
        try {
            val owner = drive.owner
            if (query == null) {
                val cache = cloudIo { app.directoryCache.read(owner, "/") }
                if (cache != null) root = cache.files
                if (!force && cache?.fresh == true) return
                val preserveCurrent = root.isNotEmpty()
                val epoch = app.cache.generation
                coroutineScope {
                    val updates = Channel<List<Node>>(Channel.CONFLATED)
                    val collector = launch {
                        if (preserveCurrent) return@launch
                        for (batch in updates) if (drive.valid() && batch.size > root.size) root = batch
                    }
                    val result = try {
                        cloudIo {
                            drive.api.listProgressive("/") {
                                if (!preserveCurrent) updates.trySend(it)
                            }
                        }
                    } finally {
                        updates.close()
                    }
                    collector.join()
                    if (drive.valid()) {
                        root = result
                        cloudIo { app.directoryCache.write(owner, "/", result, epoch) }
                    }
                }
            } else {
                val cache = app.searchCache.read(owner, query)
                if (query != searched) matches = emptyList()
                searched = query
                if (cache != null) matches = cache
                if (!force && cache != null) return
                val epoch = app.searchCache.generation
                val results = cloudIo { drive.api.search(query) }
                if (drive.valid()) {
                    matches = results
                    app.searchCache.write(owner, query, results, epoch)
                }
            }
        } catch (error: Exception) {
            if (drive === peer) warn(error)
        } finally {
            if (drive === peer) loading = false
        }
    }

    private fun profileFor(node: Node): AccountProfile? =
        app.profile.takeIf { it.provider.id == node.provider }
            ?: peer?.takeIf { it.profile.provider.id == node.provider && it.valid() }?.profile

    private fun saved(profile: AccountProfile, kind: String): List<Pair<Long, Node>> {
        val session = app.storedSession(profile)
        val owner = session.accountId()
        if (owner.isBlank() || !session.loggedIn()) return emptyList()
        return runCatching {
            val prefs = app.getSharedPreferences(profile.settingsStorage, 0)
            val data = JSONArray(prefs.getString("$kind:$owner", "[]"))
            List(data.length()) {
                val item = data.getJSONObject(it)
                item.optLong("visited") to Node.from(item)
            }.filter { it.second.provider == profile.provider.id && (kind != "recent" || it.second.recentEligible) }
        }.getOrDefault(emptyList())
    }

    private fun update(profile: AccountProfile, kind: String, change: (List<Pair<Long, Node>>) -> List<Pair<Long, Node>>) {
        val session = app.storedSession(profile)
        val owner = session.accountId()
        if (owner.isBlank() || !session.loggedIn()) return
        val previous = saved(profile, kind)
        val items = change(previous)
        if (items == previous) return
        val data = JSONArray(items.map { (time, node) -> node.copy(thumbnail = "").json().put("visited", time) })
        app.getSharedPreferences(profile.settingsStorage, 0).edit().putString("$kind:$owner", data.toString()).apply()
        if (kind == "recent") recentVersion++ else favoriteVersion++
    }

    private fun combinedSaved(kind: String) = (saved(app.profile, kind) + peer?.takeIf { it.valid() }?.let { saved(it.profile, kind) }.orEmpty())
        .sortedByDescending { it.first }.map { it.second }.distinctBy { it.savedKey }

    fun recents() = combinedSaved("recent").take(24)

    fun favorites() = combinedSaved("favorites")

    fun visit(node: Node) {
        if (!node.recentEligible || node.provider != app.profile.provider.id) return
        update(app.profile, "recent") { items ->
            (listOf(System.currentTimeMillis() to node) + items).distinctBy { it.second.savedKey }.take(16)
        }
    }

    fun forgetRecents(keys: Set<String>) {
        val profiles = listOfNotNull(app.profile, peer?.takeIf { it.valid() }?.profile)
        for (profile in profiles) {
            update(profile, "recent") { items -> items.filterNot { it.second.savedKey in keys } }
        }
    }

    fun toggleFavorite(node: Node) {
        update(profileFor(node) ?: return, "favorites") { items ->
            val remaining = items.filterNot { it.second.savedKey == node.savedKey }
            if (remaining.size == items.size) listOf(System.currentTimeMillis() to node) + items else remaining
        }
    }

    fun filesChanged(operation: String, targets: List<Node>, destination: String = "", newName: String = "") {
        if (operation !in setOf("rename", "move", "delete")) return
        val profile = profileFor(targets.firstOrNull() ?: return) ?: return
        for (kind in listOf("recent", "favorites")) update(profile, kind) { items ->
            items.mapNotNull { entry ->
                val (time, node) = entry
                val root = targets.firstOrNull { it.savedKey == node.savedKey || it.directory && node.path.startsWith(it.path + "/") }
                    ?: return@mapNotNull entry
                if (operation == "delete") return@mapNotNull null
                val direct = root.savedKey == node.savedKey
                val parent = if (operation == "move") destination else parentPath(root.path)
                val name = if (operation == "rename") newName else root.name
                val segment = if (profile.provider == CloudProvider.CLOUD115) root.remoteId else name
                val path = parent.trimEnd('/') + "/" + segment + if (direct) "" else node.path.removePrefix(root.path)
                time to node.copy(path = path, name = if (direct) name else node.name)
            }
        }
    }
}

@Composable
internal fun rememberFavorites(model: CloudModel): List<Node> {
    val fusion = model.fusion
    return remember(fusion.favoriteVersion, model.app.profile.id, model.app.session.accountId(), model.hasSession, fusion.peer) {
        fusion.favorites()
    }
}

@Composable
internal fun BindDrives(model: CloudModel) {
    val app = model.app
    val fusion = model.fusion
    val provider = if (model.is115) CloudProvider.BAIDU else CloudProvider.CLOUD115
    val profile = remember(app.profiles.entries, app.profile.id, model.hasSession) { app.preferred(provider) }
    val peer = remember(profile?.id, app.profile.id, profile?.let { app.storedSession(it).accountId() }) {
        profile?.let(app::linkedDrive)
    }
    DisposableEffect(peer) {
        fusion.attach(peer)
        onDispose { fusion.attach(null) }
    }
    LaunchedEffect(peer, fusion.revision) { if (peer != null) fusion.capacity(peer) }
    val query = if (model.searching) model.query else null
    val enabled = if (model.searching) !query.isNullOrBlank() && fusion.searchSource != app.profile.provider
        else model.path == "/" && fusion.source != app.profile.provider && model.page == FILES
    LaunchedEffect(peer, enabled, query, fusion.revision) {
        if (peer != null && enabled) fusion.load(peer, query)
    }
}
