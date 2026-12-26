package dev.jianpan

import android.app.Application
import androidx.compose.runtime.*
import coil.ImageLoader
import coil.memory.MemoryCache
import dev.jianpan.core.*
import dev.jianpan.playback.PlaybackService
import dev.jianpan.transfer.QUEUED
import dev.jianpan.transfer.RUNNING
import dev.jianpan.transfer.TransferStore
import dev.jianpan.transfer.TransferWorker
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Headers
import okhttp3.OkHttpClient

class CloudApp : Application() {
    internal val privacyLock by lazy { PrivacyLock(this) }
    lateinit var profiles: AccountProfiles
        private set

    val profile
        get() = profiles.active

    val is115
        get() = profile.provider == CloudProvider.CLOUD115

    private val sessions = mutableMapOf<String, SessionStore>()
    private val connections = java.util.concurrent.ConcurrentHashMap<String, Pair<OkHttpClient, CloudApi>>()
    val mediaAuths = MediaAuthRegistry()
    internal var browsePlaybackQueue: dev.jianpan.playback.BrowsePlaybackQueue? = null
    val playbackHints = PlaybackHints()
    val playbackHistory by lazy { dev.jianpan.playback.PlaybackHistory(this) }
    val loginBackups by lazy { LoginBackupRepository(this) }
    var magnetSearch = MagnetSearchRepository()
        private set
    var resourceSearch = ResourceSearchRepository()
        private set

    lateinit var session: SessionStore
        private set

    lateinit var http: OkHttpClient
        private set

    lateinit var api: CloudApi
        private set

    private val cachePrefs by lazy { getSharedPreferences("settings", 0) }
    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    fun setTheme(mode: ThemeMode) {
        themeMode = mode
        cachePrefs.edit().putString("themeMode", mode.name).apply()
        syncCloudPlatformTheme(mode)
    }

    val magnetMetadata by lazy { MagnetMetadataResolver(File(cacheDir, "magnet-metadata")) }
    val cloudSubmissions by lazy { dev.jianpan.transfer.CloudSubmissionStore(this) }
    val cloudDownloadDefaults by lazy { CloudDownloadDefaults(this) }
    var cacheLimitMb by mutableIntStateOf(256)
        private set

    val cache by lazy { BoundedCache(File(cacheDir, "cloud-cache"), cacheLimitMb * 1024L * 1024) }
    val directoryCache by lazy { DirectoryCache(cache) }
    val searchCache = SearchCache()
    val avatars by lazy { AvatarStore(File(filesDir, "account-avatars")) }
    private var currentImageLoader: ImageLoader? = null
    private var imageHttp: OkHttpClient? = null
    val imageLoader: ImageLoader
        get() {
            if (imageHttp !== http) {
                currentImageLoader?.shutdown()
                currentImageLoader = null
                imageHttp = http
            }
            return currentImageLoader ?: makeImageLoader().also { currentImageLoader = it }
        }

    private fun makeImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(http)
            .diskCache(null)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(.12).build() }
            .components { add(CachedImageFactory(http, cache, profile.provider)) }
            .crossfade(Motion.image)
            .build()

    fun setCacheLimit(mb: Int) {
        require(mb in listOf(64, 128, 256, 512, 1024))
        cacheLimitMb = mb
        cachePrefs.edit().putInt("cacheLimitMb", mb).apply()
        cache.resize(mb * 1024L * 1024)
    }

    @Synchronized
    fun clearCloudCache() {
        cache.clear()
        directoryCache.invalidate()
        searchCache.invalidate()
        avatars.clear()
        if (this::http.isInitialized) imageLoader.memoryCache?.clear()
    }

    fun thumbnailRequest(owner: String, node: Node): coil.request.ImageRequest {
        val key = fileCacheKey(owner, "thumbnail", node)
        return coil.request.ImageRequest.Builder(this)
            .data(CachedImage(node.thumbnail, key))
            .memoryCacheKey(key)
            .build()
    }

    fun loadAvatar(url: String, force: Boolean = false) {
        val owner = session.accountId()
        avatars.load(owner, url, http, profile.provider, force) {
            cache.read(avatarCacheKey(owner, url)) ?: cache.read("$owner:avatar:$url")
        }
    }

    fun originalImageRequest(node: Node, source: MediaSource) =
        coil.request.ImageRequest.Builder(this)
            .data(source.url)
            .headers(
                Headers.headersOf(
                    "User-Agent",
                    source.userAgent,
                    "Referer",
                    source.referer,
                )
            )
            .tag(MediaRequestAuth::class.java, source.mediaAuth)
            .memoryCacheKey(fileCacheKey(session.accountId(), "original-image", node))
            .build()

    lateinit var transfers: TransferStore
        private set

    override fun onCreate() {
        super.onCreate()
        cacheLimitMb =
            cachePrefs.getInt("cacheLimitMb", 256).takeIf { it in listOf(64, 128, 256, 512, 1024) }
                ?: 256
        themeMode = ThemeMode.parse(cachePrefs.getString("themeMode", null))
        syncCloudPlatformTheme(themeMode)
        cachePrefs.edit().remove("autoTranscode115").remove("videoDecoderMode115").apply()
        profiles = AccountProfiles(this)
        connectProfile()
        val snapshot =
            getSharedPreferences(profile.settingsStorage, 0).getString("accountSnapshot", null)
        runCatching { org.json.JSONObject(snapshot.orEmpty()) }
            .getOrNull()
            ?.let {
                if (session.loggedIn() && it.optString("owner") == session.accountId())
                    loadAvatar(it.optString("avatar"))
            }
        transfers = TransferStore(this)
        TransferWorker.reconcile(this, transfers)
        dev.jianpan.transfer.CloudSubmissionWorker.reconcile(this)
    }

    /** Calls keep the old cookie jar, and switching cancels its in-flight requests. */
    fun storedSession(profile: AccountProfile): SessionStore =
        synchronized(sessions) {
            sessions.getOrPut(profile.id) {
                SessionStore(this, profile.provider, profile.sessionStorage)
            }
        }

    private fun connectProfile() {
        val selected = profile
        session = storedSession(selected)
        val connection = connections[selected.id] ?: makeConnection(selected)
        http = connection.first
        api = connection.second
    }

    internal fun linkedDrive(selected: AccountProfile): LinkedDrive? {
        val bound = storedSession(selected)
        val owner = bound.accountId()
        if (!bound.loggedIn() || owner.isBlank()) return null
        val (client, adapter) = if (selected.id == profile.id && bound === session) http to api
            else makeConnection(selected, owner)
        return LinkedDrive(selected, owner, bound, client, adapter)
    }

    private fun makeConnection(selected: AccountProfile, linkedOwner: String? = null): Pair<OkHttpClient, CloudApi> {
        val boundSession = storedSession(selected)
        val client =
            OkHttpClient.Builder()
                .cookieJar(boundSession)
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .apply {
                    if (linkedOwner != null) addNetworkInterceptor { chain ->
                        if (!boundSession.loggedIn() || boundSession.accountId() != linkedOwner)
                            throw java.io.IOException("账号已变化，请重新选择")
                        chain.proceed(chain.request())
                    }
                    if (selected.provider == CloudProvider.CLOUD115)
                        addNetworkInterceptor(
                            Scoped115MediaInterceptor {
                                if (linkedOwner != null || profiles.activeId == selected.id)
                                    boundSession.header("proapi.115.com")
                                else ""
                            }
                        )
                    else
                        addNetworkInterceptor { chain ->
                            val request = chain.request()
                            val b = request.newBuilder()
                            if (!request.url.isHttps || !SessionStore.trustedHost(request.url.host))
                                b.removeHeader("Cookie")
                            chain.proceed(b.build())
                        }
                }
                .build()
        val adapter = connections[selected.id]?.second?.withClient(client)
            ?: if (selected.provider == CloudProvider.CLOUD115) Pan115Api(client) else PanApi(client)
        return client to adapter
    }

    fun activateProfile(id: String) {
        if (id == profile.id) return
        require(profiles.entries.any { it.id == id }) { "账号不存在" }
        stopAccountWork()
        searchCache.invalidate()
        http.dispatcher.cancelAll()
        connections[profile.id] = http to api
        currentImageLoader?.shutdown()
        currentImageLoader = null
        profiles.select(id)
        connectProfile()
        dev.jianpan.transfer.CloudCleanupWorker.reconcile(this)
    }

    /** Remove a local identity without deleting remote data or the user's downloaded files. */
    fun removeAccount(id: String) {
        val removed = profiles.entries.firstOrNull { it.id == id } ?: return
        val wasActive = profile.id == id
        val removedSession = storedSession(removed)
        val owner = removedSession.accountId()
        val sameActiveOwner = !wasActive && profile.provider == removed.provider && session.accountId() == owner
        val next = if (wasActive) profiles.entries.firstOrNull { it.id != id && storedSession(it).loggedIn() } else null
        if (owner.isNotBlank()) getSharedPreferences(removed.settingsStorage, 0).edit().remove("recent:$owner").apply()
        removedSession.retire()
        if (wasActive) {
            browsePlaybackQueue = null
            PlaybackService.endPlayback(this)
            mediaAuths.clear()
            http.dispatcher.cancelAll()
            currentImageLoader?.shutdown()
            currentImageLoader = null
            searchCache.invalidate()
        }
        if (owner.isNotBlank() && !sameActiveOwner)
            transfers.state.value.filter { it.owner == owner && it.node.provider == removed.provider.id &&
                it.status in setOf(QUEUED, RUNNING) }.forEach { TransferWorker.pause(this, transfers, it.id) }
        val manager = androidx.work.WorkManager.getInstance(this)
        cloudSubmissions.forgetProfile(id).forEach { task ->
            listOf("cloud-submit:", "cloud-cleanup:", "cloud-cleanup-check:").forEach { prefix ->
                manager.cancelUniqueWork(prefix + task)
            }
        }
        connections.remove(id)?.first?.dispatcher?.cancelAll()
        val settings = getSharedPreferences(removed.settingsStorage, MODE_PRIVATE)
        if (removed.settingsStorage == "settings") {
            // The original Baidu slot also holds app-wide theme, player and search preferences.
            val edit = settings.edit()
            val keys = setOf("accountSnapshot", "history", "downloadTree", "downloadFolderName",
                "sort", "sortDescending", "foldersFirst", "autoBackground")
            settings.all.keys.filter { it in keys || it.startsWith("folderSort:") || it.startsWith("folderSortChildren:") ||
                it.startsWith("favorites:") || it.startsWith("recent:") }
                .forEach { edit.remove(it) }
            edit.apply()
        } else deleteSharedPreferences(removed.settingsStorage)
        val web = getSharedPreferences("web_login_profile", MODE_PRIVATE)
        if (web.getString("profile", null) == id) {
            web.edit().remove("profile").apply()
            android.webkit.CookieManager.getInstance().removeAllCookies { android.webkit.CookieManager.getInstance().flush() }
        }
        profiles.remove(id, next?.id)
        synchronized(sessions) { sessions.remove(id) }
        if (wasActive) {
            connectProfile()
            dev.jianpan.transfer.CloudCleanupWorker.reconcile(this)
        }
    }

    fun stopAccountWork() {
        browsePlaybackQueue = null
        PlaybackService.endPlayback(this)
        transfers.state.value
            .filter { it.status in setOf(RUNNING, QUEUED) }
            .forEach {
                TransferWorker.pause(this, transfers, it.id)
            }
        mediaAuths.clear()
    }

    fun ensureProvider(provider: CloudProvider) {
        if (profile.provider == provider) return
        val matching = profiles.entries.filter { it.provider == provider }
        val selected =
            profiles.lastFor(provider)
                ?: matching.firstOrNull {
                    storedSession(it).loggedIn()
                }
                ?: matching.firstOrNull()
                ?: profiles.add(provider)
        activateProfile(selected.id)
    }
}
