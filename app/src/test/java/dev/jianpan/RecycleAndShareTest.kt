package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import java.net.URLDecoder
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class RecycleAndShareTest {
    private val entry = RecycleEntry("18446744073709551610", "deleted.txt", false, 20, 0, "/old")

    private fun pan115(server: MockWebServer): Pan115Api {
        val b = server.url("/").toString().trimEnd('/')
        return Pan115Api(OkHttpClient(), Pan115Api.Endpoints(b, b, b, b, b, b))
    }

    private fun token(server: MockWebServer) {
        server.enqueue(MockResponse().setBody("""{"errno":0,"result":{"bdstoken":"fixture"}}"""))
    }

    @Test
    fun aliasesFragmentsAndCopiedTextChooseCorrectProvider() {
        for (host in
            listOf(
                "115.com",
                "www.115.com",
                "115cdn.com",
                "115share.com",
                "anxia.com",
                "www.anxia.com",
            )) {
            val link = ShareLink.parse("分享：https://$host/s/abc123?password=xY12# 提取码：xY12")
            assertEquals(CloudProvider.CLOUD115, link.provider)
            assertEquals("https://115.com/s/abc123", link.url)
            assertEquals("xY12", link.password)
        }
        assertEquals("ab12", ShareLink.parse("https://115cdn.com/s/abc123#password=ab12").password)
        assertEquals("Ab12", ShareLink.parse("https://115.com/s/abc123?password=\n接收码：Ab12").password)
        val mobile = ShareLink.parse("https://pan.baidu.com/wap/init?surl=1Abc&pwd=De34")
        assertEquals("https://pan.baidu.com/s/11Abc", mobile.url)
        assertEquals("De34", mobile.password)
        val baidu = ShareLink.parse("HTTPS://PAN.BAIDU.COM/s/1Ab_C-d?pwd=a1b2")
        assertEquals(CloudProvider.BAIDU, baidu.provider)
        assertEquals("a1b2", baidu.password)
        assertEquals(
            "https://pan.baidu.com/s/1abc",
            ShareLink.parse("https://yun.baidu.com/share/init?surl=abc&pwd=ab12").url,
        )
        listOf(
                "https://evil.org/115.com/s/abc",
                "https://115.com.evil.org/s/abc",
                "https://pan.baidu.com.evil.org/s/1abc",
            )
            .forEach {
                assertThrows(IllegalArgumentException::class.java) { ShareLink.parse(it) }
            }
        assertThrows(IllegalArgumentException::class.java) {
            ShareLink.parse("https://115.com/s/abc https://pan.baidu.com/s/1abc")
        }
    }

    @Test
    fun baiduRecycleUsesOpaqueIdsChecksAsyncAndItemFailures() {
        MockWebServer().use { s ->
            token(s)
            val api = PanApi(OkHttpClient(), s.url("/").toString().trimEnd('/'))
            s.enqueue(
                MockResponse()
                    .setBody(
                        """{"errno":0,"list":[{"fs_id":"18446744073709551610","server_filename":"deleted.txt","path":"/old/deleted.txt","size":20}],"has_more":1}"""
                    )
            )
            val page = api.recycleList()
            assertEquals(entry.id, page.entries.single().id)
            assertEquals(100, page.nextOffset)
            s.takeRequest()
            assertEquals("1", s.takeRequest().requestUrl!!.queryParameter("page"))
            s.enqueue(MockResponse().setBody("""{"errno":0,"taskid":"task"}"""))
            s.enqueue(MockResponse().setBody("""{"errno":0,"status":"success"}"""))
            api.recycleRestore(page.entries)
            val r = s.takeRequest()
            assertEquals("/api/recycle/restore", r.requestUrl!!.encodedPath)
            assertTrue(
                URLDecoder.decode(r.body.readUtf8(), "UTF-8")
                    .contains("fidlist=[\"18446744073709551610\"]")
            )
            assertEquals("/api/taskquery", s.takeRequest().requestUrl!!.encodedPath)
            s.enqueue(MockResponse().setBody("""{"errno":0,"info":[{"errno":4}]}"""))
            assertThrows(PanException::class.java) { api.recycleDelete(page.entries) }
            s.takeRequest()
            s.enqueue(MockResponse().setBody("""{"errno":0}"""))
            api.recycleClear()
            val clear = s.takeRequest()
            assertEquals("/api/recycle/clear", clear.requestUrl!!.encodedPath)
            assertFalse(clear.body.readUtf8().contains("fidlist"))
        }
    }

    @Test
    fun pan115UsesRecycleIdAndSecurityKeyAndNeverClearsFromEmptySelection() {
        MockWebServer().use { s ->
            val api = pan115(s)
            s.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"count":2,"data":[{"id":"18446744073709551610","file_name":"folder","type":"2","dtime":"123","parent_name":"old"}]}"""
                    )
            )
            val page = api.recycleList()
            assertEquals(1, page.nextOffset)
            assertTrue(page.entries.single().directory)
            assertEquals("7", s.takeRequest().requestUrl!!.queryParameter("aid"))
            s.enqueue(MockResponse().setBody("""{"state":true}"""))
            api.recycleRestore(page.entries)
            val r = s.takeRequest()
            assertEquals("/rb/revert", r.requestUrl!!.encodedPath)
            assertEquals(
                "rid[0]=18446744073709551610",
                URLDecoder.decode(r.body.readUtf8(), "UTF-8"),
            )
            assertThrows(IllegalArgumentException::class.java) {
                api.recycleDelete(emptyList(), "123456")
            }
            assertThrows(IllegalArgumentException::class.java) {
                api.recycleDelete(page.entries, "")
            }
            s.enqueue(MockResponse().setBody("""{"state":true}"""))
            api.recycleDelete(page.entries, "123456")
            assertTrue(
                URLDecoder.decode(s.takeRequest().body.readUtf8(), "UTF-8")
                    .contains("password=123456")
            )
            s.enqueue(MockResponse().setBody("""{"state":true}"""))
            api.recycleClear("123456")
            assertEquals(
                "password=123456",
                URLDecoder.decode(s.takeRequest().body.readUtf8(), "UTF-8"),
            )
            assertEquals(4, s.requestCount)
        }
    }

    @Test
    fun malformedOrRejectedResponsesCannotBecomeEmptyOrSuccessfulRecycleBin() {
        MockWebServer().use { s ->
            val api = pan115(s)
            for (body in
                listOf("<html>login</html>", "{}", """{"state":true,"count":5,"data":[]}""")) {
                s.enqueue(MockResponse().setBody(body))
                assertThrows(IOException::class.java) { api.recycleList() }
            }
            for (body in listOf("{}", """{"state":false,"errno":100,"error":"密钥错误"}""")) {
                s.enqueue(MockResponse().setBody(body))
                assertThrows(IOException::class.java) { api.recycleDelete(listOf(entry), "123456") }
            }
        }
    }

    @Test
    fun progressClampsInvalidValuesAndUsesCompletedStatus() {
        assertEquals(100.0, CloudTask115("h", "n", 2, 0.0, 1).progressPercent, 0.0)
        assertEquals(0.0, CloudTask115("h", "n", 1, Double.NaN, 1).progressPercent, 0.0)
        assertEquals(100.0, CloudTask115("h", "n", 1, 110.0, 1).progressPercent, 0.0)
        assertEquals("失败", CloudTask115("h", "n", -1, 1.0, 1).statusLabel)
    }
}
