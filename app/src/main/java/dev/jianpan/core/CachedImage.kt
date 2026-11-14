package dev.jianpan.core

import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer

/** Stable identity excludes expiring thumbnail URL signatures and includes the account. */
data class CachedImage(val url: String, val key: String, val maxAgeMillis: Long? = null)

fun avatarCacheKey(owner: String, url: String): String {
    val parsed = url.toHttpUrlOrNull()
    val stable =
        parsed
            ?.newBuilder()
            ?.apply {
                parsed.queryParameterNames
                    .filter {
                        it.lowercase() in
                            setOf(
                                "t",
                                "_",
                                "timestamp",
                                "token",
                                "sign",
                                "signature",
                                "expires",
                                "auth_key",
                            )
                    }
                    .forEach { removeAllQueryParameters(it) }
            }
            ?.build()
            ?.toString() ?: url
    return "$owner:avatar:$stable"
}

class CachedImageFactory(
    private val http: OkHttpClient,
    private val cache: BoundedCache,
    private val provider: CloudProvider = CloudProvider.BAIDU,
) : Fetcher.Factory<CachedImage> {
    override fun create(data: CachedImage, options: Options, imageLoader: ImageLoader): Fetcher =
        object : Fetcher {
            override suspend fun fetch() =
                runInterruptible(Dispatchers.IO) {
                    val epoch = cache.generation
                    val saved = cache.read(data.key)
                    val savedAt =
                        cache.read(data.key + ":savedAt")?.toString(Charsets.UTF_8)?.toLongOrNull()
                            ?: 0
                    val fresh =
                        data.maxAgeMillis == null ||
                            System.currentTimeMillis() - savedAt in 0 until data.maxAgeMillis
                    var fromCache = saved != null && fresh
                    val bytes =
                        if (fromCache) saved!!
                        else
                            try {
                                http
                                    .newCall(
                                        Request.Builder()
                                            .url(data.url)
                                            .header(
                                                "Referer",
                                                if (provider == CloudProvider.CLOUD115)
                                                    Pan115Api.REFERER
                                                else PanApi.MEDIA_REFERER,
                                            )
                                            .header(
                                                "User-Agent",
                                                if (provider == CloudProvider.CLOUD115) Pan115Api.UA
                                                else PanApi.DESKTOP_UA,
                                            )
                                            .build()
                                    )
                                    .execute()
                                    .use { r ->
                                        if (!r.isSuccessful) throw IOException("缩略图 HTTP ${r.code}")
                                        val body = r.body ?: throw IOException("缩略图为空")
                                        val type = body.contentType()?.toString().orEmpty()
                                        if (
                                            type.contains("html", true) ||
                                                type.contains("json", true)
                                        )
                                            throw IOException("缩略图接口未返回图片")
                                        val cap = 8 * 1024 * 1024L
                                        if (body.contentLength() > cap) throw IOException("缩略图过大")
                                        val buffer = Buffer()
                                        body.source().use { input ->
                                            while (buffer.size <= cap) {
                                                if (
                                                    input.read(
                                                        buffer,
                                                        minOf(32 * 1024L, cap + 1 - buffer.size),
                                                    ) < 0
                                                )
                                                    break
                                            }
                                        }
                                        if (buffer.size > cap) throw IOException("缩略图过大")
                                        buffer.readByteArray().also {
                                            cache.write(data.key, it, epoch)
                                            if (data.maxAgeMillis != null)
                                                cache.write(
                                                    data.key + ":savedAt",
                                                    System.currentTimeMillis()
                                                        .toString()
                                                        .toByteArray(),
                                                    epoch,
                                                )
                                        }
                                    }
                            } catch (e: IOException) {
                                if (saved == null || e is InterruptedIOException) throw e
                                fromCache = true
                                saved
                            }
                    SourceResult(
                        ImageSource(Buffer().write(bytes), options.context),
                        null,
                        if (fromCache) DataSource.DISK else DataSource.NETWORK,
                    )
                }
        }
}
