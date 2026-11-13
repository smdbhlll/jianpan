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
