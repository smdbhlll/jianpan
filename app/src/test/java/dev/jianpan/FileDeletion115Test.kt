package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class FileDeletion115Test {
    private val file = Node(0, "/10/21", "video.mp4", false, provider = "115", remoteId = "21")
    private val folder = Node(0, "/10/22", "资料", true, provider = "115", remoteId = "22")

    private fun api(server: MockWebServer): Pan115Api {
        val base = server.url("/").toString().trimEnd('/')
        return Pan115Api(OkHttpClient(), Pan115Api.Endpoints(base, base, base, base, base, base))
    }

    @Test
    fun indexedBatchIsPostedOnceAndSourceDirectoryIsChecked() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"state":true}"""))
            server.enqueue(
                MockResponse().setBody("""{"state":true,"cid":"10","count":0,"data":[]}""")
            )
            api(server).manage("delete", listOf(file, folder), "", "")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/rb/delete", request.path)
            val form = ("https://test.invalid/?" + request.body.readUtf8()).toHttpUrl()
            assertEquals(setOf("fid[0]", "fid[1]"), form.queryParameterNames)
            assertEquals("21", form.queryParameter("fid[0]"))
            assertEquals("22", form.queryParameter("fid[1]"))
            val check = server.takeRequest()
            assertEquals("GET", check.method)
            assertEquals("10", check.requestUrl!!.queryParameter("cid"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun acknowledgementWithRemainingFilesIsNotSuccessOrAutomaticallyResubmitted() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"state":true}"""))
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"state":true,"cid":"10","count":1,"data":[{"fid":"21","n":"video.mp4"}]}"""
                    )
            )
            val error =
                assertThrows(IOException::class.java) {
                    api(server).manage("delete", listOf(file, folder), "", "")
                }
            assertTrue(error.message!!.contains("仍有 1 个项目"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun missingOrNegativeAcknowledgementCannotBecomeSuccess() {
        for (response in listOf("{}", """{"state":false,"error":"拒绝删除"}""")) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody(response))
                assertThrows(IOException::class.java) {
                    api(server).manage("delete", listOf(file), "", "")
                }
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun nestedSelectedItemsAreVerifiedAtSurvivingParent() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"state":true}"""))
            server.enqueue(
                MockResponse().setBody("""{"state":true,"cid":"10","count":0,"data":[]}""")
            )
            api(server).manage("delete", listOf(folder, file.copy(path = "/10/22/21")), "", "")
            server.takeRequest()
            assertEquals("10", server.takeRequest().requestUrl!!.queryParameter("cid"))
            assertEquals(2, server.requestCount)
        }
    }
}
