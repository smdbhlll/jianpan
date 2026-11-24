package dev.jianpan.core

import java.io.IOException
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

enum class MagnetSource(val label: String) {
    BTSOW("BTSOW"),
    CILIMAO("磁力猫"),
    NYAA("Nyaa"),
}

data class MagnetResult(
    val title: String,
    val magnet: String,
    val size: String = "",
    val date: String = "",
    val seeders: Int? = null,
    val sizeBytes: Long? = parseMagnetSize(size),
    val dateEpochSeconds: Long? = parseMagnetDate(date),
) {
    val hash
        get() = MagnetLink.hash(magnet)
}

data class MagnetPage(
    val items: List<MagnetResult>,
    val page: Int,
    val hasNext: Boolean,
    val notice: String = "",
)

/** Public search uses its own cookie-free client, independent of all cloud credentials. */
class MagnetSearchRepository(
    endpoints: Map<MagnetSource, List<String>> = DEFAULT_ENDPOINTS,
    transport: OkHttpClient = OkHttpClient(),
) {
    private val origins = endpoints.mapValues { (_, urls) -> urls.map { it.toHttpUrl() } }
    private val allowed =
        origins.values.flatten().map { Triple(it.scheme, it.host, it.port) }.toSet()
    private val http =
        transport
            .newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val r = chain.request()
                if (Triple(r.url.scheme, r.url.host, r.url.port) !in allowed)
                    throw IOException("搜索站点重定向到未知地址")
                chain.proceed(
                    r.newBuilder().removeHeader("Cookie").removeHeader("Authorization").build()
                )
            }
            .build()

    suspend fun search(source: MagnetSource, query: String, page: Int = 1): MagnetPage =
        withContext(Dispatchers.Default) {
            withTimeout(60_000) {
                val term = query.trim()
                require(term.isNotEmpty() && term.length <= 200) { "请输入 1 至 200 字的关键词" }
                require(page in 1..100) { "页码无效" }
                var failure: Exception? = null
                for (base in origins[source].orEmpty()) {
                    try {
                        return@withTimeout when (source) {
                            MagnetSource.BTSOW -> {
                                val arguments =
                                    JSONArray()
                                        .put(JSONObject().put("search", term))
                                        .put(30)
                                        .put(page)
                                val url = base.resolve("/bts/data/api/search")!!
                                val request =
                                    request(url)
                                        .header("Origin", base.toString().trimEnd('/'))
                                        .header(
                                            "Referer",
                                            base
                                                .newBuilder()
                                                .addPathSegment("search")
                                                .addPathSegment(term)
                                                .build()
                                                .toString(),
                                        )
                                        .header("X-Requested-With", "XMLHttpRequest")
                                        .post(
                                            arguments
                                                .toString()
                                                .toRequestBody(
                                                    "application/json; charset=utf-8".toMediaType()
                                                )
                                        )
                                        .build()
                                MagnetParsers.btsow(fetch(request), page)
                            }
                            MagnetSource.NYAA -> {
                                val url =
                                    base
                                        .newBuilder()
                                        .addQueryParameter("f", "0")
                                        .addQueryParameter("c", "0_0")
                                        .addQueryParameter("q", term)
                                        .addQueryParameter("p", "$page")
                                        .build()
                                MagnetParsers.nyaa(
                                    fetch(request(url).build()),
                                    url.toString(),
                                    page,
                                )
                            }
                            MagnetSource.CILIMAO -> {
                                val word =
                                    Base64.getUrlEncoder()
                                        .withoutPadding()
                                        .encodeToString(term.toByteArray())
                                val url =
                                    base
                                        .resolve("/search")!!
                                        .newBuilder()
                                        .addQueryParameter("word", word)
                                        .addQueryParameter("sort", "rele")
                                        .addQueryParameter("p", "$page")
                                        .build()
                                val doc =
                                    MagnetParsers.document(
                                        fetch(request(url).build()),
                                        url.toString(),
                                    )
                                val candidates = MagnetParsers.cilimaoCandidates(doc).take(30)
                                val permits = Semaphore(4)
                                val results = coroutineScope {
                                    candidates
                                        .map { candidate ->
                                            async {
                                                permits.withPermit {
                                                    val magnet =
                                                        detail(
                                                            candidate.url,
                                                            origins[source].orEmpty(),
                                                        )
                                                    magnet?.let {
                                                        MagnetResult(
                                                            candidate.title,
                                                            it,
                                                            candidate.size,
                                                            candidate.date,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        .awaitAll()
                                        .filterNotNull()
                                }
                                if (candidates.isNotEmpty() && results.isEmpty())
                                    throw IOException("结果详情不可用，请切换来源重试")
                                MagnetPage(
                                    results.distinctBy { it.hash },
                                    page,
                                    MagnetParsers.hasNext(doc, page),
                                    if (results.size < candidates.size) "部分结果详情读取失败，可稍后重试" else "",
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = e
                    }
                }
                throw IOException(failure?.message ?: "搜索来源不可用", failure)
            }
        }

    private suspend fun detail(url: String, bases: List<HttpUrl>): String? {
        val original = url.toHttpUrl()
        if (Triple(original.scheme, original.host, original.port) !in allowed) return null
        for (base in bases.sortedBy { if (it.host == original.host) 0 else 1 }) {
            val target =
                base
                    .newBuilder()
                    .encodedPath(original.encodedPath)
                    .encodedQuery(original.encodedQuery)
                    .build()
            try {
                val doc = MagnetParsers.document(fetch(request(target).build()), target.toString())
                val link = doc.selectFirst("a[href^=magnet:]")?.attr("href").orEmpty()
                return MagnetLink.parse(link)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
        return null
    }

    private fun request(url: HttpUrl) =
        Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Mobile Safari/537.36",
            )
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")

    private suspend fun fetch(request: Request) = http.fetchSearchPage(request)

    companion object {
        val DEFAULT_ENDPOINTS =
            mapOf(
                MagnetSource.BTSOW to listOf("https://btsow.live/"),
                MagnetSource.CILIMAO to listOf("https://clm10.xyz/", "https://clm45.com/"),
                MagnetSource.NYAA to listOf("https://nyaa.si/"),
            )
    }
}

internal suspend fun OkHttpClient.fetchSearchPage(request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            val value = response.use { response ->
                                if (!response.isSuccessful)
                                    throw IOException("搜索站点返回 HTTP ${response.code}")
                                val body = response.body ?: throw IOException("搜索站点返回空响应")
                                val cap = 2 * 1024 * 1024L
                                val buffer = Buffer()
                                val source = body.source()
                                while (
                                    buffer.size <= cap &&
                                        source.read(
                                            buffer,
                                            minOf(32 * 1024L, cap + 1 - buffer.size),
                                        ) >= 0
                                ) {
                                    if (Thread.currentThread().isInterrupted)
                                        throw InterruptedException()
                                }
                                if (buffer.size > cap) throw IOException("搜索站点响应过大")
                                String(
                                    buffer.readByteArray(),
                                    body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8,
                                )
                            }
                            if (continuation.isActive) continuation.resume(value)
                        } catch (e: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        }
                    }
                }
            )
        }

internal data class MagnetCandidate(
    val title: String,
    val url: String,
    val size: String,
    val date: String,
)

internal object MagnetParsers {
    fun btsow(raw: String, page: Int): MagnetPage {
        val j =
            try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw IOException("搜索接口返回验证页或无效 JSON")
            }
        if (j.optInt("code") != 200) throw IOException("搜索接口未成功（${j.optInt("code")}）")
        val array = j.optJSONArray("data") ?: throw IOException("搜索接口缺少结果列表")
        val items =
            (0 until array.length())
                .mapNotNull { i ->
                    val row = array.optJSONObject(i) ?: return@mapNotNull null
                    val title = Jsoup.parse(row.optString("name")).text()
                    val hash = row.optString("hash")
                    val magnet = runCatching {
                        MagnetLink.parse("magnet:?xt=urn:btih:$hash")
                    }
                        .getOrNull()
                    if (title.isBlank() || magnet == null) null
                    else
                        MagnetResult(
                            title,
                            magnet,
                            row.optLong("size").takeIf { it > 0 }?.let(::bytes).orEmpty(),
                            row.optLong("lastUpdateTime").takeIf { it > 0 }?.let(::date).orEmpty(),
                            sizeBytes =
                                row.optLong("size", -1).takeIf { it >= 0 && !row.isNull("size") },
                            dateEpochSeconds = row.optLong("lastUpdateTime").takeIf { it > 0 },
                        )
                }
                .distinctBy { it.hash }
                .take(100)
        return MagnetPage(items, page, array.length() >= 30)
    }

    fun nyaa(raw: String, base: String, page: Int): MagnetPage {
        val doc = Jsoup.parse(raw, base)
        val table = doc.selectFirst("table.torrent-list") ?: throw IOException("搜索页结构变化或需要验证")
        val items =
            table
                .select("tbody > tr")
                .mapNotNull { row ->
                    val anchor =
                        row.select("a[href^=/view/]").firstOrNull { !it.hasClass("comments") }
                            ?: return@mapNotNull null
                    val title = anchor.attr("title").ifBlank { anchor.text() }
                    val magnet =
                        runCatching {
                            MagnetLink.parse(
                                row.selectFirst("a[href^=magnet:]")?.attr("href").orEmpty()
                            )
                        }
                            .getOrNull() ?: return@mapNotNull null
                    val cells = row.select("td")
                    if (title.isBlank()) null
                    else
                        MagnetResult(
                            title,
                            magnet,
                            cells.getOrNull(3)?.text().orEmpty(),
                            cells.getOrNull(4)?.text().orEmpty(),
                            cells.getOrNull(5)?.text()?.toIntOrNull(),
                            dateEpochSeconds =
                                cells.getOrNull(4)?.attr("data-timestamp")?.toLongOrNull()
                                    ?: parseMagnetDate(cells.getOrNull(4)?.text().orEmpty()),
                        )
                }
                .distinctBy { it.hash }
                .take(100)
        return MagnetPage(items, page, hasNext(doc, page))
    }

    fun document(raw: String, base: String): Document {
        val encoded = Regex("""window\.atob\("([^"]+)"\)""").find(raw)?.groupValues?.get(1)
        val text =
            if (encoded == null) raw
            else
                try {
                    URLDecoder.decode(
                        String(Base64.getDecoder().decode(encoded)).replace("+", "%2B"),
                        "UTF-8",
                    )
                } catch (_: Exception) {
                    throw IOException("搜索页面编码无效")
                }
        return Jsoup.parse(text, base)
    }

    fun cilimaoCandidates(doc: Document): List<MagnetCandidate> {
        val list = doc.selectFirst("ul#Search_list_wrapper") ?: throw IOException("搜索页结构变化或需要验证")
        return list
            .children()
            .filter { it.tagName() == "li" }
            .mapNotNull { row ->
                val anchor =
                    row.selectFirst("a.SearchListTitle_result_title[href^=/information/]")
                        ?: return@mapNotNull null
                val title = anchor.text()
                if (title.isBlank()) return@mapNotNull null
                val text = row.selectFirst("div.Search_list_info")?.text().orEmpty()
                MagnetCandidate(
                    title,
                    anchor.absUrl("href"),
                    Regex("文件大小[：:]\\s*(.*?)\\s*创建时间").find(text)?.groupValues?.get(1).orEmpty(),
                    Regex("创建时间[：:]\\s*(\\d{4}-\\d{2}-\\d{2})")
                        .find(text)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
                )
            }
    }

    fun hasNext(doc: Document, page: Int) =
        doc.select(".pagination a[href]").any {
            runCatching {
                    it.absUrl("href").toHttpUrl().queryParameter("p")?.toIntOrNull() == page + 1
                }
                .getOrDefault(false)
        }
}
