package dev.jianpan

import android.app.Application
import androidx.compose.runtime.*
import coil.ImageLoader
import coil.memory.MemoryCache
import dev.jianpan.core.*
import dev.jianpan.transfer.TransferStore
import dev.jianpan.transfer.TransferWorker
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Headers
import okhttp3.OkHttpClient

class CloudApp : Application() {
    val mediaAuths = MediaAuthRegistry()
    var magnetSearch = MagnetSearchRepository()
        private set

    lateinit var session: SessionStore
        private set

    lateinit var http: OkHttpClient
        private set

    lateinit var api: CloudApi
        private set

    private val cachePrefs by lazy { getSharedPreferences("settings", 0) }
    val cloudDownloadDefaults by lazy { CloudDownloadDefaults(this) }
    var cacheLimitMb by mutableIntStateOf(256)
        private set

    val cache by lazy { BoundedCache(File(cacheDir, "cloud-cache"), cacheLimitMb * 1024L * 1024) }
    val directoryCache by lazy { DirectoryCache(cache) }
    val imageLoader by lazy {
        ImageLoader.Builder(this)
            .okHttpClient(http)
            .diskCache(null)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(.12).build() }
            .components { add(CachedImageFactory(http, cache)) }
            .crossfade(false)
            .build()
    }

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
        if (this::http.isInitialized) imageLoader.memoryCache?.clear()
    }

    fun imageRequest(node: Node, kind: String = "thumbnail") =
        coil.request.ImageRequest.Builder(this)
            .data(CachedImage(node.thumbnail, fileCacheKey(session.accountId(), kind, node)))
            .memoryCacheKey(fileCacheKey(session.accountId(), kind, node))
            .build()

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
            .memoryCacheKey(fileCacheKey(session.accountId(), "original-image", node))
            .build()

    lateinit var transfers: TransferStore
        private set

    override fun onCreate() {
        super.onCreate()
        cacheLimitMb =
            cachePrefs.getInt("cacheLimitMb", 256).takeIf { it in listOf(64, 128, 256, 512, 1024) }
                ?: 256
        session = SessionStore(this)
        http =
            OkHttpClient.Builder()
                .cookieJar(session)
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .apply {
                    if (BuildConfig.CLOUD115)
                        addNetworkInterceptor(
                            Scoped115MediaInterceptor { session.header("proapi.115.com") }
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
        api = if (BuildConfig.CLOUD115) Pan115Api(http) else PanApi(http)
        transfers = TransferStore(this)
        TransferWorker.reconcile(this, transfers)
    }
}
