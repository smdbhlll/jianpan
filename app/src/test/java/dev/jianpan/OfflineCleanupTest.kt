package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.transfer.CloudSubmission
import java.net.URLDecoder
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfflineCleanupTest {
    private val hash = "a".repeat(40)
    private val folder = OwnedCloudFolder("/20", "owned-task")
    private val rules =
        MagnetFileFilter(
            enabled = true,
            exclude = "sample",
            types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
        )

    private inner class Fixture : AutoCloseable {
        val server = MockWebServer()
        val rows = linkedMapOf<String, MutableList<JSONObject>>()
        val deleted = mutableListOf<String>()
        var owned = true
        var ownedName = "owned-task"
        var wrongDirectory = false
        var rejectDelete = false
        var fakeCreatedId = false
        val api: Pan115Api
        val service: OfflineCleanup

        init {
            rows["10"] = mutableListOf(file("60", "10", "旧文件.txt", 123))
            rows["20"] =
                mutableListOf(dir("30", "20", "下载内容"), file("50", "20", "手动放入的文件.txt", 123))
            rows["30"] =
                mutableListOf(
                    file("40", "30", "movie.mp4", 3000),
                    file("41", "30", "sample.txt", 300),
                    dir("31", "30", "字幕"),
                )
            rows["31"] =
                mutableListOf(
                    file("42", "31", "movie.srt", 200),
                    file("43", "31", "cover.jpg", 100),
                )
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.requestUrl!!.encodedPath
                        val body =
                            when (path) {
                                "/files" -> {
                                    val id = request.requestUrl!!.queryParameter("cid")!!
                                    val data =
                                        if (id == "0") {
                                            mutableListOf(dir("10", "0", "旧资料")).also {
                                                if (owned) it.add(dir("20", "0", ownedName))
                                            }
                                        } else
                                            rows[id] ?: return MockResponse().setResponseCode(404)
                                    JSONObject()
                                        .put("state", true)
                                        .put("cid", if (wrongDirectory) "999" else id)
                                        .put("count", data.size)
                                        .put("data", JSONArray(data))
                                }
                                "/files/add" -> {
                                    val form = form(request)
                                    owned = true
                                    ownedName = form.getValue("cname")
                                    rows["20"] = mutableListOf()
                                    JSONObject()
                                        .put("state", true)
                                        .put("cid", if (fakeCreatedId) "10" else "20")
                                }
                                "/rb/delete" -> {
                                    val ids =
                                        form(request).filterKeys { it.startsWith("fid[") }.values
                                    if (!rejectDelete) {
                                        deleted.addAll(ids)
                                        rows.values.forEach { list ->
                                            list.removeAll {
                                                (it.optString("fid").ifBlank {
                                                    it.optString("cid")
                                                }) in ids
                                            }
                                        }
                                    }
                                    JSONObject().put("state", !rejectDelete).put("error", "拒绝删除")
                                }
                                else ->
                                    return MockResponse()
                                        .setResponseCode(500)
                                        .setBody("unexpected: $path")
                            }
                        return MockResponse().setBody(body.toString())
                    }
                }
            server.start()
            val b = server.url("/").toString().trimEnd('/')
            api = Pan115Api(OkHttpClient(), Pan115Api.Endpoints(b, b, b, b, b, b))
            service = OfflineCleanup(api)
        }

        fun complete(fileId: String = "30", directoryId: String = "20") =
            CloudTask115(hash, "任务", 2, 100.0, 3600, fileId, directoryId)

        override fun close() {
            server.shutdown()
        }
    }

    private fun dir(id: String, parent: String, name: String) =
        JSONObject().put("cid", id).put("pid", parent).put("n", name)

    private fun file(id: String, parent: String, name: String, size: Long) =
        JSONObject()
            .put("fid", id)
            .put("cid", parent)
            .put("n", name)
            .put("s", size)
            .put("sha", "SHA$id")

    private fun form(request: RecordedRequest) =
        request.body
            .readUtf8()
            .split('&')
            .filter { it.contains('=') }
            .associate {
                val p = it.split('=', limit = 2)
                URLDecoder.decode(p[0], "UTF-8") to URLDecoder.decode(p[1], "UTF-8")
            }

    @Test
    fun onlyRejectedFilesInsideTheVerifiedTaskResultReachRecycleBin() {
        Fixture().use { f ->
            val plan = f.service.prepare("/", folder, f.complete(), hash, rules)
            assertEquals(2, plan.kept)
            assertEquals(setOf("41", "43"), plan.pending.map { it.remoteId }.toSet())
            f.service.recycle(f.service.remaining("/", folder, plan))
            assertEquals(setOf("41", "43"), f.deleted.toSet())
            assertEquals(listOf("60"), f.rows["10"]!!.map { it.getString("fid") })
            assertTrue(f.rows["20"]!!.any { it.optString("fid") == "50" })
            assertTrue(f.rows["30"]!!.any { it.optString("fid") == "40" })
            assertTrue(f.rows["31"]!!.any { it.optString("fid") == "42" })
        }
    }

    @Test
    fun interruptionRetryUsesSavedIdsAndIgnoresNewFilesAndNewRules() {
        Fixture().use { f ->
            val plan = f.service.prepare("/", folder, f.complete(), hash, rules)
            val persisted = CleanupPlan.from(plan.json())
            f.service.recycle(listOf(persisted.pending.first()))
            f.rows["30"]!!.add(file("70", "30", "new-sample.txt", 1))
            val remaining = f.service.remaining("/", folder, persisted)
            assertEquals(listOf("43"), remaining.map { it.remoteId })
            f.service.recycle(remaining)
            assertEquals(listOf("41", "43"), f.deleted)
            assertTrue(f.rows["30"]!!.any { it.optString("fid") == "70" })
        }
    }

    @Test
    fun renamedFolderWrongParentAndOtherTasksCannotBeAdopted() {
        Fixture().use { f ->
            f.ownedName = "用户已改名"
            assertThrows(IllegalStateException::class.java) {
                f.service.prepare("/", folder, f.complete(), hash, rules)
            }
            f.ownedName = folder.name
            assertThrows(IllegalStateException::class.java) {
                f.service.prepare("/", folder, f.complete(directoryId = "10"), hash, rules)
            }
            assertThrows(CloudFilesPending::class.java) {
                f.service.prepare("/", folder, f.complete(fileId = "60"), hash, rules)
            }
            assertThrows(IllegalArgumentException::class.java) {
                f.service.prepare("/10", folder, f.complete(), hash, rules)
            }
            assertTrue(f.deleted.isEmpty())
        }
    }

    @Test
    fun missingOwnershipOrSizeCannotProduceADeletionPlan() {
        Fixture().use { f ->
            assertThrows(CloudFilesPending::class.java) {
                f.service.prepare("/", folder, f.complete(fileId = ""), hash, rules)
            }
            f.wrongDirectory = true
            assertThrows(java.io.IOException::class.java) {
                f.service.prepare("/", folder, f.complete(), hash, rules)
            }
            f.wrongDirectory = false
            f.rows["30"]!!.first().remove("s")
            assertThrows(java.io.IOException::class.java) {
                f.service.prepare("/", folder, f.complete(), hash, rules)
            }
            assertTrue(f.deleted.isEmpty())
        }
    }

    @Test
    fun changedFilesAndEscapingPlansStopBeforeDelete() {
        Fixture().use { f ->
            val plan = f.service.prepare("/", folder, f.complete(), hash, rules)
            f.rows["30"]!!.first { it.optString("fid") == "41" }.put("s", 999)
            assertThrows(IllegalStateException::class.java) {
                f.service.remaining("/", folder, plan)
            }
            val outside =
                Node(60, "/10/60", "旧文件.txt", false, 123, provider = "115", remoteId = "60")
            assertThrows(IllegalArgumentException::class.java) {
                f.service.remaining("/", folder, plan.copy(pending = listOf(outside)))
            }
            assertTrue(f.deleted.isEmpty())
        }
    }

    @Test
    fun newDirectoryMustBeFreshConfirmedAndEmpty() {
        Fixture().use { f ->
            f.owned = false
            assertEquals(
                OwnedCloudFolder("/20", "new-owned"),
                f.api.createCleanupFolder("/", "new-owned"),
            )
            assertTrue(f.rows["20"]!!.isEmpty())
        }
        Fixture().use { f ->
            f.owned = false
            f.fakeCreatedId = true
            assertThrows(IllegalArgumentException::class.java) {
                f.api.createCleanupFolder("/", "new-owned")
            }
        }
    }

    @Test
    fun serverRejectionDoesNotBecomeCleanupSuccess() {
        Fixture().use { f ->
            val plan = f.service.prepare("/", folder, f.complete(), hash, rules)
            f.rejectDelete = true
            assertThrows(java.io.IOException::class.java) { f.service.recycle(plan.pending) }
            assertEquals(2, f.service.remaining("/", folder, plan).size)
            assertTrue(f.deleted.isEmpty())
        }
    }

    @Test
    fun taskSnapshotAndPlanSurviveRoundTripAndOldSettingsUseTheFastMode() {
        val legacy = MagnetFileFilter.from(JSONObject("""{"enabled":true,"extensions":"mp4"}"""))
        assertFalse(legacy.beforeDownload)
        val task =
            CloudSubmission(
                profile = "p",
                owner = "o",
                magnet = "magnet:?xt=urn:btih:$hash",
                destination = "/",
                label = "l",
                filterSnapshot = rules,
                folder = folder,
                cleanup = "待整理",
                cleanupPlan =
                    CleanupPlan(
                        "/20/30",
                        listOf(
                            Node(
                                0,
                                "/20/30/18446744073709551610",
                                "sample.txt",
                                false,
                                23,
                                provider = "115",
                                remoteId = "18446744073709551610",
                            )
                        ),
                        1,
                        1,
                    ),
            )
        assertEquals(task, CloudSubmission.from(task.json()))
        assertTrue(task.needsCleanup)
        assertFalse(task.copy(filterSnapshot = rules.copy(beforeDownload = true)).needsCleanup)
        assertFalse(task.copy(filterSnapshot = null).needsCleanup)
    }
}
