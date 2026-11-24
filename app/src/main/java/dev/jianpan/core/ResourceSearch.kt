package dev.jianpan.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

enum class ResourceFeed(val label: String, val type: String?) {
    PAN_BAIDU("盘搜 · 百度", "BDY"), PAN_115("盘搜 · 115", "115"), ERXIAOPAN("二小盘", null)
}

data class ResourceHit(val title: String, val link: ShareLink, val source: String) {
    val text get() = link.url + if (link.password.isEmpty()) "" else " 提取码：${link.password}"
}

data class ResourcePage(val items: List<ResourceHit>, val next: Boolean, val incomplete: Boolean)

class ResourceSearchRepository(
    private val pan: HttpUrl = "https://www.panso.vip/".toHttpUrl(),
    private val erxiao: HttpUrl = "https://www.2xiaopan.one/".toHttpUrl(),
    transport: OkHttpClient = OkHttpClient(),
) {
    private val http = transport.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).callTimeout(10, TimeUnit.SECONDS).build()
    private val slots = Semaphore(4)
    private val panPath = Regex("/doc/[a-zA-Z0-9_-]+")
    private val erPath = Regex("/index\\.php/vod/detail/id/[0-9]+\\.html")
    private val hosts = setOf("pan.baidu.com", "yun.baidu.com", "115.com", "115cdn.com", "anxia.com", "115share.com")

    private suspend fun read(url: HttpUrl): Document = slots.withPermit {
        val request = Request.Builder().url(url).header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Mobile Safari/537.36").build()
        Jsoup.parse(http.fetchSearchPage(request))
    }

    suspend fun search(feed: ResourceFeed, term: String, page: Int): ResourcePage = withContext(Dispatchers.Default) {
        require(term.isNotBlank() && term.length <= 200 && page in 1..10) { "关键词或页码无效" }
        val listingUrl = if (feed.type != null) pan.newBuilder().addPathSegment("search")
            .addQueryParameter("q", term).addQueryParameter("type", feed.type)
            .addQueryParameter("page", page.toString()).build()
        else erxiao.newBuilder().addPathSegments("index.php/vod/search/").apply {
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("wd").addPathSegment("$term.html")
        }.build()
        val listing = read(listingUrl)
        val isPan = feed.type != null
        val items = listing.select(if (isPan) "article.search-item" else ".video-info-header")
        val heading = listing.selectFirst(if (isPan) "h1.search-title" else ".mac_total")
        if (heading == null && items.isEmpty()) throw IOException("来源页面格式变化或暂不可访问")
        val details = items.mapNotNull { row ->
            val anchor = row.selectFirst(if (isPan) "a.search-item-title[href]" else "h3 a[href]") ?: return@mapNotNull null
            val path = anchor.attr("href")
            if (!(if (isPan) panPath else erPath).matches(path)) return@mapNotNull null
            Triple(path, anchor.text().take(180), row.selectFirst("[title=资源密码]")?.text().orEmpty())
        }.distinctBy { it.first }.take(20)
        if (items.isNotEmpty() && details.isEmpty()) throw IOException("来源结果格式已变化")
        val batches = details.map { (path, title, password) -> async {
            try {
                val doc = read((if (isPan) pan else erxiao).resolve(path)!!)
                if (isPan && doc.selectFirst(".resource-box a.jump-link[href]") == null) throw IOException("缺少分享地址")
                if (!isPan && doc.selectFirst("#download-list, .video-info-header, .video-info") == null) throw IOException("详情页不可读")
                if (isPan) doc.select(".resource-box a.jump-link[href]").mapNotNull {
                    hit(title, it.attr("href"), password, "盘搜")
                } else doc.select("#download-list .module-row-one").mapNotNull { row ->
                    val raw = row.selectFirst("[data-clipboard-text]")?.attr("data-clipboard-text")
                        ?: row.selectFirst("a[href^=http]")?.attr("href") ?: return@mapNotNull null
                    hit(row.selectFirst("h4")?.text()?.ifBlank { title } ?: title, raw, row.text(), "二小盘")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: IOException) { null }
        } }.awaitAll()
        val total = heading?.text()?.let { Regex("搜索结果(\\d+)条").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val more = if (isPan) (total?.let { it > page * 10 } ?: (items.size >= 10))
                   else listing.select("a[href]").any { it.text().trim() == "下一页" && it.attr("href").contains("/page/${page + 1}/") }
        ResourcePage(batches.filterNotNull().flatten().distinctBy { it.link }, page < 10 && more && details.isNotEmpty(), batches.any { it == null })
    }

    private fun hit(title: String, raw: String, hint: String, source: String): ResourceHit? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (url.host.removePrefix("www.") !in hosts || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.port != HttpUrl.defaultPort(url.scheme) || !Regex("/s/[a-zA-Z0-9_-]+").matches(url.encodedPath)) return null
        val link = runCatching { ShareLink.parse(url.toString()) }.getOrNull() ?: return null
        val code = Regex("[a-zA-Z0-9]{4}")
        val password = listOf(link.password, hint.trim(), ShareLink.codeIn(hint)).firstOrNull { code.matches(it) }.orEmpty()
        return ResourceHit(title.take(180).ifBlank { link.url }, link.copy(password = password), source)
    }
}
