package dev.jianpan

import dev.jianpan.core.*
import java.net.URLDecoder
import okhttp3.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Share115CompatibilityTest {
    private val link = ShareLink.parse("https://115.com/s/fixture?password=ab12")
    private val file = Node(51, "/51", "共享.txt", false, 3, provider = "115", remoteId = "51")
    private val listing
        get() = ShareListing(link, "fixture", "", listOf(file), "0")

    private class Jar : CookieJar {
        var cookies =
            listOf(
                Cookie.Builder()
                    .name("UID")
                    .value("fixture_A1")
                    .domain("localhost")
                    .path("/")
                    .build()
            )
        var saves = 0

        override fun loadForRequest(url: HttpUrl) = cookies

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            saves++
            this.cookies = cookies.filter { it.expiresAt > System.currentTimeMillis() }
        }
    }

    private fun api(server: MockWebServer, jar: Jar = Jar()): Pan115Api {
        val b = server.url("/").toString().trimEnd('/')
        return Pan115Api(
            OkHttpClient.Builder().cookieJar(jar).build(),
            Pan115Api.Endpoints(b, b, b, b, b, b),
        )
    }

    private fun ok(id: String = "51", count: Int = 1) =
        MockResponse()
            .setBody(
                JSONObject()
                    .put("state", true)
                    .put(
                        "data",
                        JSONObject()
                            .put("count", count)
                            .put(
                                "list",
                                JSONArray()
                                    .put(JSONObject().put("fid", id).put("n", "共享.txt").put("s", 3)),
                            ),
                    )
                    .toString()
            )

    private fun auth() =
        MockResponse()
            .setHeader("Set-Cookie", "UID=deleted; Max-Age=0; Path=/")
            .setBody("""{"state":false,"errno":99,"error":"请重新登录"}""")

    private fun form(r: RecordedRequest) =
        r.body.readUtf8().split('&').associate {
            val p = it.split('=', limit = 2)
            URLDecoder.decode(p[0], "UTF-8") to URLDecoder.decode(p[1], "UTF-8")
        }

    @Test
    fun browserRejectionUsesPublicReadWithoutChangingTheAccountCookie() {
        MockWebServer().use { s ->
            val jar = Jar()
            val api = api(s, jar)
            s.enqueue(auth())
            s.enqueue(ok())
            val result = api.openShare(link)
            assertEquals("PUBLIC_WEB", result.access)
            assertEquals("UID=fixture_A1", s.takeRequest().getHeader("Cookie"))
            assertNull(s.takeRequest().getHeader("Cookie"))
            assertEquals("fixture_A1", jar.cookies.single().value)
            assertEquals(0, jar.saves)
            s.enqueue(MockResponse().setBody("{\"state\":true}"))
            api.saveShare(result, result.nodes, "/90")
            val receive = s.takeRequest()
            assertEquals("/android/2.0/share/receive", receive.requestUrl!!.encodedPath)
            assertEquals("90", form(receive)["cid"])
            assertEquals("UID=fixture_A1", receive.getHeader("Cookie"))
        }
    }

    @Test
    fun appCompatibleReadAndChildBrowsingRememberTheSameProtocol() {
        MockWebServer().use { s ->
            val api = api(s)
            s.enqueue(auth())
            s.enqueue(auth())
            s.enqueue(ok())
            val result = api.openShare(link)
            assertEquals("ANDROID", result.access)
            s.takeRequest()
            s.takeRequest()
            val app = s.takeRequest()
            assertEquals("/android/2.0/share/snap", app.requestUrl!!.encodedPath)
            assertEquals(Pan115Api.CLOUD_UA, app.getHeader("User-Agent"))
            assertEquals("ab12", app.requestUrl!!.queryParameter("receive_code"))
            s.enqueue(ok("52"))
            val child = api.shareList(result, "88")
            val r = s.takeRequest()
            assertEquals("/android/2.0/share/snap", r.requestUrl!!.encodedPath)
            assertEquals("88", r.requestUrl!!.queryParameter("cid"))
            assertEquals("/88/52", child.nodes.single().path)
        }
    }

    @Test
    fun rejectionOfEveryShareProtocolIsNotAGlobalSessionExpiry() {
        MockWebServer().use { s ->
            val jar = Jar()
            val api = api(s, jar)
            repeat(3) { s.enqueue(auth()) }
            val error = assertThrows(ShareAccessException115::class.java) { api.openShare(link) }
            assertEquals(ShareFailure115.AUTH, error.reason)
            assertTrue(error.message!!.contains("分享读取"))
            assertFalse(error.message!!.contains("CK 已失效"))
            assertEquals("fixture_A1", jar.cookies.single().value)
            assertEquals(0, jar.saves)
            repeat(3) { s.takeRequest() }
            s.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"cid":"0","count":1,"data":[{"fid":"9","n":"原文件.mp4","s":100}]}"""
                    )
            )
            assertEquals("原文件.mp4", api.list("/").single().name)
            assertEquals("UID=fixture_A1", s.takeRequest().getHeader("Cookie"))
        }
    }

    @Test
    fun wrongPasswordExpiredShareAndSecurityChallengeDoNotTriggerFallback() {
        for ((code, text, reason) in
            listOf(
                Triple(4100008, "访问码错误", ShareFailure115.API),
                Triple(4100026, "该文件分享链接不存在或已被删除", ShareFailure115.API),
                Triple(911, "需要安全验证", ShareFailure115.VERIFICATION),
            )) {
            MockWebServer().use { s ->
                s.enqueue(
                    MockResponse()
                        .setBody(
                            JSONObject()
                                .put("state", false)
                                .put("errno", code)
                                .put("error", text)
                                .toString()
                        )
                )
                val error =
                    assertThrows(ShareAccessException115::class.java) { api(s).openShare(link) }
                assertEquals(reason, error.reason)
                assertEquals(code, error.code)
                assertTrue(error.message!!.contains(text))
                assertEquals(1, s.requestCount)
            }
        }
    }

    @Test
    fun mentioningLoginInAnUnrelatedErrorDoesNotBecomeCookieExpiry() {
        MockWebServer().use { s ->
            s.enqueue(
                MockResponse().setBody("""{"state":false,"errno":123,"error":"分享免登录设置不允许此操作"}""")
            )
            val e = assertThrows(ShareAccessException115::class.java) { api(s).openShare(link) }
            assertEquals(ShareFailure115.API, e.reason)
            assertTrue(e.message!!.contains("免登录设置"))
            assertEquals(1, s.requestCount)
        }
    }

    @Test
    fun forbiddenAndHtmlCaptchaKeepTheirVerificationMeaning() {
        for (response in
            listOf(
                MockResponse().setResponseCode(403),
                MockResponse().setBody("<html>captcha 验证码</html>"),
            )) {
            MockWebServer().use { s ->
                s.enqueue(response)
                val e = assertThrows(ShareAccessException115::class.java) { api(s).openShare(link) }
                assertEquals(ShareFailure115.VERIFICATION, e.reason)
                assertEquals(1, s.requestCount)
            }
        }
    }

    @Test
    fun explicitWriteAuthenticationRejectionCanSwitchOnceWithTheSameDestination() {
        MockWebServer().use { s ->
            val api = api(s)
            s.enqueue(auth())
            s.enqueue(MockResponse().setBody("{\"state\":true}"))
            api.saveShare(listing, listOf(file), "/90")
            val web = s.takeRequest()
            val app = s.takeRequest()
            assertEquals("/share/receive", web.requestUrl!!.encodedPath)
            assertEquals("/android/2.0/share/receive", app.requestUrl!!.encodedPath)
            assertEquals(form(web), form(app))
            assertEquals(2, s.requestCount)
        }
    }

    @Test
    fun unknownWriteResultsAndLostRepliesNeverCauseAnAutomaticSecondPost() {
        for (response in
            listOf(
                MockResponse().setBody("{}"),
                MockResponse().setResponseCode(503),
                MockResponse().setResponseCode(302).setHeader("Location", "/login"),
                MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
            )) {
            MockWebServer().use { s ->
                s.enqueue(response)
                val e =
                    assertThrows(ShareAccessException115::class.java) {
                        api(s).saveShare(listing, listOf(file), "/90")
                    }
                assertEquals(ShareFailure115.UNKNOWN_RESULT, e.reason)
                assertTrue(e.message!!.contains("核对保存目录"))
                assertEquals(1, s.requestCount)
            }
        }
    }

    @Test
    fun nestedOrPartialFailuresCannotReplayASuccessEnvelope() {
        for (body in
            listOf(
                """{"state":true,"data":{"state":false,"errno":99}}""",
                """{"state":true,"info":[{"errno":99}]}""",
                """{"state":true,"errno":99}""",
            )) {
            MockWebServer().use { s ->
                s.enqueue(MockResponse().setBody(body))
                val e =
                    assertThrows(ShareAccessException115::class.java) {
                        api(s).saveShare(listing, listOf(file), "/90")
                    }
                assertEquals(ShareFailure115.UNKNOWN_RESULT, e.reason)
                assertEquals(1, s.requestCount)
            }
        }
    }

    @Test
    fun declaredCountContinuesAcrossShortPagesAndDetectsMissingIds() {
        MockWebServer().use { s ->
            val api = api(s)
            s.enqueue(ok("51", 2))
            s.enqueue(ok("52", 2))
            assertEquals(listOf("51", "52"), api.openShare(link).nodes.map { it.remoteId })
            assertEquals("0", s.takeRequest().requestUrl!!.queryParameter("offset"))
            assertEquals("1", s.takeRequest().requestUrl!!.queryParameter("offset"))
        }
    }

    @Test
    fun appLimitRestartsOnWebWithoutCombiningIncompatiblePartialPages() {
        MockWebServer().use { s ->
            s.enqueue(ok("51", 1001))
            s.enqueue(ok("52"))
            val result = api(s).shareList(listing.copy(access = "ANDROID"), "0")
            assertEquals(listOf("52"), result.nodes.map { it.remoteId })
            assertEquals("WEB", result.access)
            assertEquals("/android/2.0/share/snap", s.takeRequest().requestUrl!!.encodedPath)
            assertEquals("/share/snap", s.takeRequest().requestUrl!!.encodedPath)
        }
    }
}
