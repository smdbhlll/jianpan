package dev.jianpan

import dev.jianpan.core.*
import java.net.URLDecoder
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PanApiContractTest {
    @Test
    fun folderSearchSendsTheSelectedDirectoryAndIncludesDescendants() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"errno":0,"list":[]}"""))
            val api = PanApi(OkHttpClient(), server.url("/").toString())
            api.search("春日", "/视频/录播 1")
            val url = server.takeRequest().requestUrl!!
            assertEquals("/api/search", url.encodedPath)
            assertEquals("/视频/录播 1", url.queryParameter("dir"))
            assertEquals("1", url.queryParameter("recursion"))
            assertEquals("春日", url.queryParameter("key"))
        }
    }

    @Test
    fun listFetchesAllPagesAndKeepsThumbnails() {
        val server = MockWebServer()
        val first = JSONArray()
        for (i in 1..1000) first.put(
            JSONObject()
                .put("fs_id", i)
                .put("path", "/$i")
                .put("server_filename", "$i")
                .put("isdir", 0)
        )
        server.enqueue(
            MockResponse().setBody(JSONObject().put("errno", 0).put("list", first).toString())
        )
        server.enqueue(
            MockResponse()
                .setBody(
                    """{"errno":0,"list":[{"fs_id":1001,"path":"/last.png","server_filename":"last.png","isdir":0,"thumbs":{"url3":"https://pan.baidu.com/thumbnail"}}]}"""
                )
        )
        server.start()
        val list = PanApi(OkHttpClient(), server.url("/").toString()).list("/")
        assertEquals(1001, list.size)
        assertEquals("https://pan.baidu.com/thumbnail", list.last().thumbnail)
        assertEquals("1", server.takeRequest().requestUrl!!.queryParameter("page"))
        assertEquals("2", server.takeRequest().requestUrl!!.queryParameter("page"))
        server.shutdown()
    }

    @Test
    fun renameUsesOriginalPathAndChecksNestedFailure() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"errno":0,"result":{"bdstoken":"test"}}"""))
        server.enqueue(MockResponse().setBody("""{"errno":0,"info":[{"errno":-30}]}"""))
        server.start()
        val api = PanApi(OkHttpClient(), server.url("/").toString())
        val e =
            assertThrows(PanException::class.java) {
                api.manage("rename", listOf(Node(1, "/a.mp4", "a.mp4", false)), newName = "b.mp4")
            }
        assertEquals(-30, e.code)
        server.takeRequest()
        val request = server.takeRequest()
        assertEquals("rename", request.requestUrl!!.queryParameter("opera"))
        val body = URLDecoder.decode(request.body.readUtf8(), "UTF-8")
        assertTrue(body.contains("\"path\":\"/a.mp4\""))
        assertTrue(body.contains("\"newname\":\"b.mp4\""))
        server.shutdown()
    }

    @Test
    fun rejectsHtmlInsteadOfCallingItSuccess() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("<html>sign in</html>"))
        server.start()
        assertThrows(java.io.IOException::class.java) {
            PanApi(OkHttpClient(), server.url("/").toString()).list("/")
        }
        server.shutdown()
    }

    @Test
    fun asynchronousMoveWaitsForServerSuccess() {
        val server = MockWebServer()
        listOf(
                """{"errno":0,"result":{"bdstoken":"test"}}""",
                """{"errno":0,"taskid":"42"}""",
                """{"errno":0,"status":"success","info":[{"errno":0}]}""",
            )
            .forEach { server.enqueue(MockResponse().setBody(it)) }
        server.start()
        PanApi(OkHttpClient(), server.url("/").toString())
            .manage("move", listOf(Node(1, "/a.mp4", "a.mp4", false)), "/Videos")
        server.takeRequest()
        server.takeRequest()
        assertEquals("42", server.takeRequest().requestUrl!!.queryParameter("taskid"))
        server.shutdown()
    }

    @Test
    fun shareParserHandlesNestedObjectAndQuotedBrace() {
        val obj =
            PanApi.extractShareData(
                "<script>try { locals.mset({\"loginstate\":1,\"shareid\":99,\"share_uk\":88,\"file_list\":{\"name\":\"a}b\"}}); }</script>"
            )
        assertEquals("99", obj!!.optString("shareid"))
        assertEquals("88", obj.optString("share_uk"))
    }

    @Test
    fun shareVerificationUsesPageContextAndDoesNotEncodeTheIssuedCookieAgain() {
        for (hasHeader in listOf(true, false)) MockWebServer().use { server ->
            val jar = object : CookieJar {
                val saved = mutableMapOf<String, Cookie>()
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { cookies.forEach { saved[it.name] = it } }
                override fun loadForRequest(url: HttpUrl) = saved.values.toList()
            }
            val base = server.url("/").toString().trimEnd('/')
            val link = ShareLink("$base/s/11Demo", "11Demo", "aB12")
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wap/init?surl=1Demo"))
            server.enqueue(MockResponse().setBody("""<script>window.locals={"shareid":77,"share_uk":88,"bdstoken":"","loginstate":0};</script>"""))
            server.enqueue(MockResponse().apply {
                if (hasHeader) addHeader("Set-Cookie", "BDCLND=server%2B%2F%3D; Path=/; HttpOnly")
                setBody("""{"errno":0,"randsk":"body%2B%2F%3D"}""")
            })
            server.enqueue(MockResponse().setBody("""{"errno":0,"list":[{"fs_id":1,"server_filename":"课程","path":"/课程","isdir":1}]}"""))
            val result = PanApi(OkHttpClient.Builder().cookieJar(jar).build(), base).openShare(link, link.password)
            assertEquals("课程", result.nodes.single().name)
            assertEquals("/s/11Demo", server.takeRequest().path)
            assertEquals("/wap/init?surl=1Demo", server.takeRequest().path)
            val verify = server.takeRequest()
            assertEquals("$base/wap/init?surl=1Demo", verify.getHeader("Referer"))
            assertEquals("77", verify.requestUrl!!.queryParameter("shareid"))
            assertEquals("88", verify.requestUrl!!.queryParameter("uk"))
            assertEquals("1Demo", verify.requestUrl!!.queryParameter("surl"))
            assertTrue(verify.body.readUtf8().contains("pwd=aB12"))
            val list = server.takeRequest()
            assertEquals("/share/list", list.requestUrl!!.encodedPath)
            assertEquals("BDCLND=${if (hasHeader) "server" else "body"}%2B%2F%3D", list.getHeader("Cookie"))
            assertEquals(4, server.requestCount)
        }
    }
}
