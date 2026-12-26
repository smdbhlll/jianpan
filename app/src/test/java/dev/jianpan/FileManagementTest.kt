package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class FileManagementTest {
    private val video = Node(1, "/录播.MP4", "录播.MP4", false, 4096, md5 = "af".repeat(16))
    private val xml = Node(2, "/录播.xml", "录播.xml", false, 100)
    private val text = Node(3, "/notes.md", "notes.md", false, 512)
    private val files = listOf(video, xml, text)

    @Test fun recordingAndSidecarShareNumberAndKeepExtensions() {
        val rule = RenameRule(RenameMode.NUMBER, first = "回放", start = "7", digits = "2")
        val plan = planRenames(files, rule, mapOf("/" to files))
        assertEquals(listOf("回放07.MP4", "回放07.xml", "回放08.md"), plan.map { it.name })
        assertTrue(plan.all { it.problem.isEmpty() })
        val renamed = video.copy(path = "/回放07.MP4", name = "回放07.MP4")
        assertEquals(listOf(plan.first()), confirmedRenames(plan, listOf(renamed, xml, text)))
    }

    @Test fun occupiedNamesAndReplacedFilesCannotBeSubmitted() {
        val plan = planRenames(files, RenameRule(RenameMode.ADD, "重播"), mapOf("/" to files))
        val occupied = Node(4, "/重播录播.mp4", "重播录播.mp4", false)
        val checked = checkRenameTargets(plan, mapOf("/" to listOf(video, xml.copy(remoteId = "6"), occupied, text)))
        assertEquals(listOf(true, true, false), checked.map { it.problem.isNotBlank() })
        val removed = planRenames(files, RenameRule(RenameMode.REMOVE, "录播"), mapOf("/" to files))
        assertTrue(removed.first().problem.isNotEmpty())
    }

    @Test fun providersSendBothRenameTargetsInOneRequest() {
        MockWebServer().use { server ->
            val url = server.url("/").toString().trimEnd('/')
            val client = OkHttpClient()
            server.enqueue(MockResponse().setBody("""{"errno":0,"result":{"bdstoken":"test"}}"""))
            server.enqueue(MockResponse().setBody("""{"errno":0}"""))
            val names = mapOf(video to "001.MP4", xml to "001.xml")
            PanApi(client, url).renameBatch(names)
            server.takeRequest()
            val baidu = URLDecoder.decode(server.takeRequest().body.readUtf8(), "UTF-8")
            assertTrue(baidu.contains("001.MP4") && baidu.contains("001.xml") && baidu.contains("ondup=fail"))

            server.enqueue(MockResponse().setBody("""{"state":true}"""))
            val api = Pan115Api(client, Pan115Api.Endpoints(web = url))
            api.renameBatch(names.mapKeys { it.key.copy(provider = "115") })
            val form = URLDecoder.decode(server.takeRequest().body.readUtf8(), "UTF-8")
            assertEquals("files_new_name[1]=001.MP4&files_new_name[2]=001.xml", form)
        }
    }

    @Test fun sizeAndDigestMustMatchAndInaccessibleDirectoriesAreNotEmpty() = runBlocking {
        val copy = video.copy(path = "/副本/1.mp4", name = "1.mp4", remoteId = "7", md5 = video.md5.uppercase())
        val folders = listOf("副本", "空", "无权限").mapIndexed { i, name -> Node(10L + i, "/$name", name, true) }
        val report = analyzeSpace("/", {}) { path ->
            when (path) {
                "/" -> files + folders
                "/副本" -> listOf(copy, copy.copy(path = "/副本/2.mp4", size = 42))
                "/空" -> emptyList()
                else -> throw IOException("无法读取")
            }
        }
        assertEquals(1, report.progress.skipped)
        assertEquals(5, report.progress.usage.files)
        assertEquals(3, report.categories.getValue("视频").files)
        assertEquals(2, report.duplicates.single().size)
        assertEquals("/空", report.emptyFolders.single().path)
        assertEquals(42L, report.largest.last().size)
    }
}
