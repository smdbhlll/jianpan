package dev.jianpan

import dev.jianpan.core.*
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CloudDownload115Test {
    private val magnet = "magnet:?xt=urn:btih:" + "a".repeat(40)

    private fun api(server: MockWebServer, wire: Cloud115WireFixture): Pan115Api {
        val base = server.url("/").toString().trimEnd('/')
        return Pan115Api(
            OkHttpClient(),
            Pan115Api.Endpoints(base, base, base, base, base, base),
            cloudCipher = wire::clientCipher,
        )
    }

    @Test
    fun ed2kUsesUrlTaskWithFullLinkAndChosenDirectory() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val api = api(server, wire)
            val ed2k = "ed2k://|file|Ubuntu+Linux%20镜像.iso|5368709120|${"a".repeat(32)}|/"
            server.enqueue(
                MockResponse()
                    .setBody(wire.encryptedResponse(JSONObject().put("state", true)).toString())
            )
            api.addCloudDownload(ed2k, "/77")
            val payload = wire.decodeRequest(server.takeRequest().body.readUtf8())
            assertEquals("add_task_url", payload.getString("ac"))
            assertEquals(ed2k, payload.getString("url"))
            assertEquals("77", payload.getString("wp_path_id"))
            assertFalse(payload.has("info_hash"))
            assertFalse(payload.has("wanted"))
            assertThrows(IllegalArgumentException::class.java) {
                api.addCloudDownload(ed2k.dropLast(2), "/77")
            }
            assertThrows(IllegalArgumentException::class.java) {
                api.addSelectedMagnet(ed2k, "/77", listOf(0))
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun ed2kServerRejectionIsReportedWithoutAutomaticResubmission() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody("""{"state":false,"errno":100,"error":"不支持此下载链接"}""")
            )
            val error =
                assertThrows(CloudDownloadException::class.java) {
                    api(server, Cloud115WireFixture())
                        .addCloudDownload(
                            "ed2k://|file|fixture.iso|1|${"b".repeat(32)}|/",
                            "/",
                        )
                }
            assertTrue(error.message.orEmpty().contains("不支持此下载链接"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun selectedSubmissionUsesOriginalIndicesAndNeverFallsBackToWholeMagnet() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val api = api(server, wire)
            server.enqueue(
                MockResponse()
                    .setBody(wire.encryptedResponse(JSONObject().put("state", true)).toString())
            )
            api.addSelectedMagnet(TorrentFixture.magnet, "/77", listOf(3, 0))
            val payload = wire.decodeRequest(server.takeRequest().body.readUtf8())
            assertEquals("add_task_bt", payload.getString("ac"))
            assertEquals(TorrentFixture.hash, payload.getString("info_hash"))
            assertEquals("0,3", payload.getString("wanted"))
            assertEquals("77", payload.getString("wp_path_id"))
            assertFalse(payload.has("url"))
            assertThrows(IllegalArgumentException::class.java) {
                api.addSelectedMagnet(magnet, "/", emptyList())
            }
            server.enqueue(MockResponse().setBody("{\"state\":false,\"errno\":911}"))
            assertThrows(CloudDownloadException::class.java) {
                api.addSelectedMagnet(magnet, "/", listOf(0))
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun taskPageReadsOnlyTheRequestedThirtyItemsWithoutFetchingHistory() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val api = api(server, wire)
            fun page(first: Int, count: Int, pageCount: Int) =
                MockResponse()
                    .setBody(
                        wire
                            .encryptedResponse(
                                JSONObject()
                                    .put("state", true)
                                    .put("page_count", pageCount)
                                    .put(
                                        "tasks",
                                        JSONArray(
                                            (first until first + count).map {
                                                JSONObject()
                                                    .put("info_hash", "task-$it")
                                                    .put("name", "任务 $it")
                                                    .put("status", 1)
                                                    .put("percentDone", 25)
                                                    .put("file_id", "$it")
                                                    .put("wp_path_id", "77")
                                            }
                                        ),
                                    )
                            )
                            .toString()
                    )
            server.enqueue(page(1, 30, 1000))
            val first = api.cloudTasksPage()
            assertEquals(30, first.tasks.size)
            assertEquals("task-1", first.tasks.first().hash)
            assertEquals("task-30", first.tasks.last().hash)
            assertEquals(2, first.nextPage)
            assertEquals(1, server.requestCount)
            val request = wire.decodeRequest(server.takeRequest().body.readUtf8())
            assertEquals("1", request.getString("page"))
            assertEquals("30", request.getString("page_size"))
            server.enqueue(page(31, 5, 2))
            val last = api.cloudTasksPage(2)
            assertEquals(5, last.tasks.size)
            assertEquals("31", last.tasks.first().fileId)
            assertEquals("77", last.tasks.first().directoryId)
            assertNull(last.nextPage)
            assertEquals(2, server.requestCount)
            assertEquals(
                "2",
                wire.decodeRequest(server.takeRequest().body.readUtf8()).getString("page"),
            )
        }
    }

    @Test
    fun taskPageFailureCanRetryTheSamePageWithoutReadingOthers() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val api = api(server, wire)
            assertThrows(IllegalArgumentException::class.java) { api.cloudTasksPage(0) }
            assertEquals(0, server.requestCount)
            server.enqueue(
                MockResponse().setBody("""{"state":false,"errno":100,"error":"暂时不可用"}""")
            )
            assertThrows(CloudDownloadException::class.java) { api.cloudTasksPage(2) }
            server.enqueue(MockResponse().setBody("""{"state":true,"page_count":2,"tasks":[]}"""))
            assertNull(api.cloudTasksPage(2).nextPage)
            assertEquals(2, server.requestCount)
            repeat(2) {
                assertEquals(
                    "2",
                    wire.decodeRequest(server.takeRequest().body.readUtf8()).getString("page"),
                )
            }
        }
    }

    @Test
    fun emptyIntermediateTaskPageCannotClaimHistoryIsComplete() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"state":true,"page_count":3,"tasks":[]}"""))
            val failure =
                assertThrows(java.io.IOException::class.java) {
                    api(server, Cloud115WireFixture()).cloudTasksPage(2)
                }
            assertTrue(failure.message!!.contains("分页数据不完整"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun encryptedTaskResponsesAndPaginationAreActuallyDecoded() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val first =
                JSONObject()
                    .put("state", true)
                    .put("page_count", 2)
                    .put(
                        "tasks",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("info_hash", "first")
                                    .put("name", "已接收任务")
                                    .put("status", 1)
                                    .put("percentDone", 30)
                            ),
                    )
            server.enqueue(MockResponse().setBody(wire.encryptedResponse(first).toString()))
            server.enqueue(
                MockResponse()
                    .setBody(
                        wire
                            .encryptedResponse(
                                JSONObject().put("page_count", 2).put("tasks", JSONArray())
                            )
                            .toString()
                    )
            )
            val tasks = api(server, wire).cloudTasks()
            assertEquals("已接收任务", tasks.single().name)
            assertEquals(30.0, tasks.single().percent, 0.0)
            for (page in 1..2) {
                val r = server.takeRequest()
                assertEquals("POST", r.method)
                val payload = wire.decodeRequest(r.body.readUtf8())
                assertEquals("task_lists", payload.getString("ac"))
                assertEquals("$page", payload.getString("page"))
                assertEquals("30", payload.getString("page_size"))
            }
        }
    }

    @Test
    fun encryptedTaskAcceptanceAndInnerRejectionAreBothChecked() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            val api = api(server, wire)
            server.enqueue(
                MockResponse()
                    .setBody(
                        wire
                            .encryptedResponse(
                                JSONObject().put("state", true).put("info_hash", "accepted")
                            )
                            .toString()
                    )
            )
            api.addMagnet(magnet, "/90")
            server.enqueue(
                MockResponse()
                    .setBody(
                        wire
                            .encryptedResponse(
                                JSONObject()
                                    .put("state", false)
                                    .put("errcode", 10008)
                                    .put("error_msg", "任务已存在")
                            )
                            .toString()
                    )
            )
            val failure =
                assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/90") }
            assertTrue(failure.message.orEmpty().contains("任务已存在"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun htmlFailureDoesNotBecomeGlobalCookieExpiryAndIsNeverRetried() {
        MockWebServer().use { server ->
            val wire = Cloud115WireFixture()
            server.enqueue(
                MockResponse().setHeader("Content-Type", "text/html").setBody("<html>login</html>")
            )
            val failure =
                assertThrows(CloudDownloadException::class.java) {
                    api(server, wire).addMagnet(magnet, "/")
                }
            assertTrue(failure.message.orEmpty().contains("播放会话可能仍有效"))
            assertTrue(failure.message.orEmpty().contains("结果未确认"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun loginAndVerificationRejectionsKeepUsefulSpecificMessages() {
        MockWebServer().use { server ->
            val api = api(server, Cloud115WireFixture())
            server.enqueue(MockResponse().setBody("""{"state":false,"errno":99,"error":"登录失效"}"""))
            val login =
                assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/") }
            assertTrue(login.message.orEmpty().contains("云下载会话"))
            assertFalse(login.message.orEmpty().contains("避免重复提交"))
            server.enqueue(MockResponse().setBody("""{"state":false,"errno":911,"error":"安全验证"}"""))
            val challenge =
                assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/") }
            assertTrue(challenge.message.orEmpty().contains("安全验证"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun taskPostIsNotReplayedToRedirectTargetOrAfterDisconnect() {
        MockWebServer().use { server ->
            val api = api(server, Cloud115WireFixture())
            server.enqueue(
                MockResponse().setResponseCode(307).setHeader("Location", server.url("/unexpected"))
            )
            assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/") }
            assertEquals(1, server.requestCount)
            server.takeRequest()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            val lost =
                assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/") }
            assertTrue(lost.message.orEmpty().contains("结果未确认"))
            assertEquals(2, server.requestCount)
            assertNull(
                server.takeRequest(200, TimeUnit.MILLISECONDS)?.takeIf { it.path == "/unexpected" }
            )
        }
    }

    @Test
    fun serviceRetryAfterHeaderCannotReplayTaskPost() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setBody("""{"state":true}"""))
            val error =
                assertThrows(CloudDownloadException::class.java) {
                    api(server, Cloud115WireFixture()).addMagnet(magnet, "/")
                }
            assertTrue(error.message.orEmpty().contains("HTTP 503"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun unacknowledgedOrMalformedResponsesCannotClaimTaskAccepted() {
        MockWebServer().use { server ->
            val api = api(server, Cloud115WireFixture())
            for (response in
                listOf("{}", "{broken", "{\"state\":true,\"data\":\"not-encrypted-data\"}")) {
                server.enqueue(MockResponse().setBody(response))
                assertThrows(CloudDownloadException::class.java) { api.addMagnet(magnet, "/") }
            }
            assertEquals(3, server.requestCount)
        }
    }
}
