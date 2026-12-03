package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.ui.FeedResults
import dev.jianpan.ui.mergeShareResults
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class ResourceSearchTest {
    @Test fun mergedResultsKeepBothDrivesAndPreferTheCopyWithAPassword() {
        fun hit(raw: String, source: String = "盘搜") = ResourceHit("同名课程", ShareLink.parse(raw), source)
        val first = hit("https://pan.baidu.com/s/1first")
        val second = hit("https://pan.baidu.com/s/1second")
        val other = hit("https://115cdn.com/s/first")
        val withCode = hit("https://115.com/s/first?password=a123", "二小盘")
        assertEquals(listOf(first, withCode, second), mergeShareResults(listOf(first, second, other, withCode)))
        assertEquals(listOf(other), mergeShareResults(listOf(other)))
        assertTrue(mergeShareResults(emptyList()).isEmpty())
    }

    @Test fun bothDriveFiltersResolveOnlyOfficialSharesWithoutAccountHeaders() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val body = when (url.encodedPath) {
                        "/search" -> """<h1 class="search-title">搜索结果25条</h1><article class="search-item"><a class="search-item-title" href="/doc/${url.queryParameter("type")}">公开课</a><span title="资源密码">a123</span></article>"""
                        "/doc/BDY" -> """<article class="resource-box"><a class="jump-link" href="https://pan.baidu.com/s/1Class"></a><a class="jump-link" href="https://bad.example/?next=https://pan.baidu.com/s/1Fake"></a></article>"""
                        "/doc/115" -> """<article class="resource-box"><a class="jump-link" href="https://115cdn.com/s/class?password=b456"></a></article>"""
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse().setHeader("Set-Cookie", "site=ignored").setBody(body)
                }
            }
            val repo = ResourceSearchRepository(server.url("/"), server.url("/"))
            val baidu = repo.search(ResourceFeed.PAN_BAIDU, "公开 课&", 2)
            assertEquals("https://pan.baidu.com/s/1Class 提取码：a123", baidu.items.single().text)
            assertTrue(baidu.next)
            val other = repo.search(ResourceFeed.PAN_115, "公开 课&", 2)
            assertEquals("https://115.com/s/class 提取码：b456", other.items.single().text)
            repeat(4) {
                val request = server.takeRequest()
                assertNull(request.getHeader("Cookie")); assertNull(request.getHeader("Authorization"))
                if (request.requestUrl!!.encodedPath == "/search") {
                    assertEquals("公开 课&", request.requestUrl!!.queryParameter("q"))
                    assertEquals("2", request.requestUrl!!.queryParameter("page"))
                }
            }
        }
    }

    @Test fun secondSourceKeepsGoodDetailsAndDoesNotFollowOffsiteLinks() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                    "/index.php/vod/search/wd/test.html" -> MockResponse().setBody("""<div class="video-info-header"><h3><a href="/index.php/vod/detail/id/1.html">课程</a></h3></div><div class="video-info-header"><h3><a href="/index.php/vod/detail/id/2.html">读不到</a></h3></div><a href="/index.php/vod/search/page/2/wd/test.html">下一页</a>""")
                    "/index.php/vod/detail/id/1.html" -> MockResponse().setBody("""<div id="download-list"><div class="module-row-one"><a data-clipboard-text="https://anxia.com/s/abc"><h4>课程第2节</h4></a>接收码：a123</div></div>""")
                    else -> MockResponse().setResponseCode(302).setHeader("Location", "https://example.invalid/")
                }
            }
            val page = ResourceSearchRepository(server.url("/"), server.url("/")).search(ResourceFeed.ERXIAOPAN, "test", 1)
            assertEquals("课程第2节", page.items.single().title)
            assertEquals(CloudProvider.CLOUD115, page.items.single().link.provider)
            assertEquals("a123", page.items.single().link.password)
            assertTrue(page.incomplete); assertTrue(page.next)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun feedResultsShowLoadMoreUnlessRetryingTheSameNextPage() {
        assertTrue(FeedResults(page = 1, more = true).showLoadMore)
        assertTrue(FeedResults(page = 1, more = true, error = "部分详情暂未读到", retryPage = 1, partial = true).showLoadMore)
        assertTrue(FeedResults(page = 1, more = true, error = "搜索超时", retryPage = 1).showLoadMore)
        assertFalse(FeedResults(page = 1, more = true, error = "搜索超时", retryPage = 2).showLoadMore)
        assertFalse(FeedResults(page = 1, more = false, error = "部分详情暂未读到", retryPage = 1, partial = true).showLoadMore)
    }
}
