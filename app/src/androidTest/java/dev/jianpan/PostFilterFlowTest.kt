package dev.jianpan

import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.inspector.WindowInspector
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import androidx.work.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudDownloadActivity
import java.io.File
import java.net.InetAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PostFilterFlowTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private val hash = "b".repeat(40)
    private val magnet = "magnet:?xt=urn:btih:$hash"

    private fun eventually(label: String, block: () -> Boolean) {
        val end = System.currentTimeMillis() + 25000
        while (System.currentTimeMillis() < end) {
            ins.uiAutomation.clearCache()
            if (block()) return
            Thread.sleep(100)
        }
        device.takeScreenshot(File(app.getExternalFilesDir(null), "post-filter-failure.png"))
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "post-filter-failure.xml"))
        error(label)
    }

    private fun await(text: String): UiObject2 {
        eventually("Missing $text") { device.hasObject(By.text(text)) }
        return device.findObject(By.text(text))!!
    }

    private fun shot(name: String) {
        ins.uiAutomation.clearCache()
        device.takeScreenshot(File(app.getExternalFilesDir(null), "$name.png"))
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "$name.xml"))
    }

    private fun tapWithoutWaitingForIdle(bounds: Rect) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event =
                MotionEvent.obtain(
                    down,
                    SystemClock.uptimeMillis(),
                    action,
                    bounds.exactCenterX(),
                    bounds.exactCenterY(),
                    0,
                )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue(ins.uiAutomation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
    }

    @Test
    fun externalSubmissionKeepsDialogBoundsWhileQueueStorageIsBusy() {
        Fixture().use { f ->
            f.external().use { scenario ->
                await("确认下载")
                eventually("Confirmation must be enabled") {
                    device.findObject(By.text("确认下载"))?.parent?.isEnabled == true
                }
                val button = await("确认下载").visibleBounds
                val before = Rect()
                lateinit var dialog: android.view.View
                ins.runOnMainSync {
                    dialog = WindowInspector.getGlobalWindowViews().last()
                    dialog.getGlobalVisibleRect(before)
                }
                val locked = CountDownLatch(1)
                val release = CountDownLatch(1)
                val holder =
                    thread(name = "slow-cloud-queue") {
                        synchronized(app.cloudSubmissions) {
                            locked.countDown()
                            check(release.await(20, TimeUnit.SECONDS))
                        }
                    }
                try {
                    assertTrue(locked.await(3, TimeUnit.SECONDS))
                    tapWithoutWaitingForIdle(button)
                    Thread.sleep(250)
                    val during = Rect()
                    ins.runOnMainSync { dialog.getGlobalVisibleRect(during) }
                    shot("external-submitting-stable")
                    File(app.getExternalFilesDir(null), "external-submission-bounds.json")
                        .writeText(
                            JSONObject()
                                .put("before", before.toShortString())
                                .put("during", during.toShortString())
                                .toString()
                        )
                    assertEquals("Queuing must not change the dialog window bounds", before, during)
                    assertTrue(
                        "Queuing must keep the form open until the task is saved",
                        dialog.isAttachedToWindow,
                    )
                } finally {
                    release.countDown()
                    holder.join(3000)
                }
                eventually("External form must close after the queued task is saved") {
                    scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                }
            }
            eventually("Saved task must reach 115 exactly once") {
                f.sends.size == 1 && f.task().status == CLOUD_ACCEPTED
            }
        }
    }

    private fun form(text: String) =
        text
            .split('&')
            .filter { it.contains('=') }
            .associate {
                val p = it.split('=', limit = 2)
                URLDecoder.decode(p[0], "UTF-8") to URLDecoder.decode(p[1], "UTF-8")
            }

    private fun directory(id: String, parent: String, name: String) =
        JSONObject().put("cid", id).put("pid", parent).put("n", name)

    private fun file(id: String, parent: String, name: String, size: Long) =
        JSONObject()
            .put("fid", id)
            .put("cid", parent)
            .put("n", name)
            .put("s", size)
            .put("sha", "SHA$id")

    private inner class Fixture(val provider: CloudProvider = CloudProvider.CLOUD115) :
        AutoCloseable {
        val original = app.profile.id
        lateinit var profile: AccountProfile
        lateinit var owner: String
        val server = MockWebServer()
        val wire = Cloud115WireFixture()
        val sends = CopyOnWriteArrayList<JSONObject>()
        val deleted = CopyOnWriteArrayList<String>()
        val transfers = CopyOnWriteArrayList<Map<String, String>>()
        val rows = linkedMapOf<String, MutableList<JSONObject>>()
        @Volatile var complete = false
        @Volatile var rejectDelete = false
        @Volatile var preexisting = false
        @Volatile var createdId = ""
        @Volatile var createdName = ""
        @Volatile var webShareRejected = false
        @Volatile var appShareAllowed = true
        val shareReads = CopyOnWriteArrayList<Pair<String, String?>>()
        val authenticatedFileReads = CopyOnWriteArrayList<String>()

        init {
            Configurator.getInstance().waitForIdleTimeout = 200
            rows["0"] = mutableListOf(directory("77", "0", "磁力下载"), directory("90", "0", "分享保存"))
            rows["77"] = mutableListOf(file("771", "77", "旧文件.txt", 123))
            rows["90"] = mutableListOf()
            val host = if (provider == CloudProvider.CLOUD115) "115.com" else "pan.baidu.com"
            val cert =
                HeldCertificate.Builder().commonName(host).addSubjectAlternativeName(host).build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
                false,
            )
            server.dispatcher =
                object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(r: RecordedRequest): MockResponse =
                        synchronized(rows) {
                            val u = r.requestUrl!!
                            val path = u.encodedPath
                            if (path == "/share/snap" || path == "/android/2.0/share/snap") {
                                shareReads.add(path to r.getHeader("Cookie"))
                                if (
                                    webShareRejected && (path == "/share/snap" || !appShareAllowed)
                                ) {
                                    return@synchronized MockResponse()
                                        .setHeader(
                                            "Set-Cookie",
                                            "UID=deleted; Domain=115.com; Path=/; Max-Age=0",
                                        )
                                        .setBody(
                                            "{\"state\":false,\"errno\":99,\"error\":\"请重新登录\"}"
                                        )
                                }
                            }
                            if (
                                provider == CloudProvider.CLOUD115 &&
                                    path in setOf("/files", "/video.bin")
                            ) {
                                if (r.getHeader("Cookie")?.contains("UID=991_A1") != true)
                                    return@synchronized MockResponse().setResponseCode(401)
                                authenticatedFileReads.add(path)
                                if (path == "/video.bin")
                                    return@synchronized MockResponse()
                                        .setHeader("Content-Type", "video/mp4")
                                        .setBody(
                                            okio
                                                .Buffer()
                                                .write(
                                                    ins.context.assets.open("landscape.mp4").use {
                                                        it.readBytes()
                                                    }
                                                )
                                        )
                            }
                            val data =
                                when (path) {
                                    "/files/uploadinfo" ->
                                        JSONObject().put("state", true).put("user_id", "991")
                                    "/" ->
                                        JSONObject()
                                            .put("state", true)
                                            .put("data", JSONObject().put("user_name", "整理测试"))
                                    "/files" -> {
                                        val id = u.queryParameter("cid") ?: "0"
                                        val entries =
                                            rows[id]
                                                ?: return@synchronized MockResponse()
                                                    .setResponseCode(404)
                                        JSONObject()
                                            .put("state", true)
                                            .put("cid", id)
                                            .put("count", entries.size)
                                            .put("data", JSONArray(entries))
                                    }
                                    "/files/add" -> {
                                        val p = form(r.body.readUtf8())
                                        assertEquals("77", p["pid"])
                                        createdId = "300"
                                        createdName = p.getValue("cname")
                                        rows["77"]!!.add(directory(createdId, "77", createdName))
                                        rows[createdId] = mutableListOf()
                                        JSONObject().put("state", true).put("cid", createdId)
                                    }
                                    "/lixianssp/" -> {
                                        val p = wire.decodeRequest(r.body.readUtf8())
                                        when (p.getString("ac")) {
                                            "add_task_url" -> {
                                                sends.add(p)
                                                if (
                                                    CloudDownloadLink.parse(p.getString("url"))
                                                        .isEd2k
                                                ) {
                                                    assertEquals("77", p.getString("wp_path_id"))
                                                    return@synchronized MockResponse()
                                                        .setBody(
                                                            wire
                                                                .encryptedResponse(
                                                                    JSONObject().put("state", true)
                                                                )
                                                                .toString()
                                                        )
                                                }
                                                assertEquals(createdId, p.getString("wp_path_id"))
                                                rows[createdId] =
                                                    mutableListOf(
                                                        directory("400", createdId, "下载内容"),
                                                        file("900", createdId, "手动文件.txt", 100),
                                                    )
                                                rows["400"] =
                                                    mutableListOf(
                                                        file("401", "400", "movie.mp4", 2048),
                                                        file("402", "400", "sample.txt", 10),
                                                        directory("410", "400", "字幕"),
                                                    )
                                                rows["410"] =
                                                    mutableListOf(
                                                        file("413", "410", "movie.srt", 500),
                                                        file("414", "410", "cover.jpg", 100),
                                                    )
                                                wire.encryptedResponse(
                                                    JSONObject()
                                                        .put("state", true)
                                                        .put("info_hash", hash)
                                                )
                                            }
                                            "task_lists" -> {
                                                val tasks = JSONArray()
                                                if (preexisting || sends.isNotEmpty())
                                                    tasks.put(
                                                        JSONObject()
                                                            .put("info_hash", hash)
                                                            .put("name", "测试离线任务")
                                                            .put("status", if (complete) 2 else 1)
                                                            .put(
                                                                "percentDone",
                                                                if (complete) 100 else 15,
                                                            )
                                                            .put("size", 2658)
                                                            .put("file_id", "400")
                                                            .put(
                                                                "wp_path_id",
                                                                if (preexisting) "90"
                                                                else createdId,
                                                            )
                                                    )
                                                wire.encryptedResponse(
                                                    JSONObject()
                                                        .put("state", true)
                                                        .put("page_count", 1)
                                                        .put("tasks", tasks)
                                                )
                                            }
                                            else ->
                                                return@synchronized MockResponse()
                                                    .setResponseCode(500)
                                        }
                                    }
                                    "/rb/delete" -> {
                                        val p = form(r.body.readUtf8())
                                        if (rejectDelete)
                                            JSONObject()
                                                .put("state", false)
                                                .put("errno", 100)
                                                .put("error", "暂不允许删除")
                                        else {
                                            val ids = p.values.toList()
                                            deleted.addAll(ids)
                                            rows.values.forEach { list ->
                                                list.removeAll { it.optString("fid") in ids }
                                            }
                                            JSONObject().put("state", true)
                                        }
                                    }
                                    "/share/snap",
                                    "/android/2.0/share/snap" ->
                                        JSONObject()
                                            .put("state", true)
                                            .put(
                                                "data",
                                                JSONObject()
                                                    .put("count", 1)
                                                    .put(
                                                        "list",
                                                        JSONArray()
                                                            .put(file("801", "0", "共享文件.txt", 12)),
                                                    ),
                                            )
                                    "/share/receive",
                                    "/android/2.0/share/receive" -> {
                                        transfers.add(form(r.body.readUtf8()))
                                        JSONObject().put("state", true)
                                    }
                                    "/api/gettemplatevariable" ->
                                        JSONObject()
                                            .put("errno", 0)
                                            .put(
                                                "result",
                                                JSONObject()
                                                    .put("bdstoken", "fixture")
                                                    .put("username", "分享测试")
                                                    .put("uk", "991"),
                                            )
                                    "/api/quota" ->
                                        JSONObject()
                                            .put("errno", 0)
                                            .put("used", 1)
                                            .put("total", 1024)
                                    "/api/list" ->
                                        JSONObject()
                                            .put("errno", 0)
                                            .put(
                                                "list",
                                                if (u.queryParameter("dir") == "/")
                                                    JSONArray()
                                                        .put(
                                                            JSONObject()
                                                                .put("fs_id", 90)
                                                                .put("path", "/分享保存")
                                                                .put("server_filename", "分享保存")
                                                                .put("isdir", 1)
                                                        )
                                                else JSONArray(),
                                            )
                                    "/s/1test" ->
                                        return@synchronized MockResponse()
                                            .setBody(
                                                "<script>window.yunData={\"loginstate\":1,\"shareid\":\"777\",\"share_uk\":\"999\"};</script>"
                                            )
                                    "/share/list" ->
                                        JSONObject()
                                            .put("errno", 0)
                                            .put(
                                                "list",
                                                JSONArray()
                                                    .put(
                                                        JSONObject()
                                                            .put("fs_id", 801)
                                                            .put("path", "/共享文件.txt")
                                                            .put("server_filename", "共享文件.txt")
                                                            .put("isdir", 0)
                                                            .put("size", 12)
                                                    ),
                                            )
                                    "/share/transfer" -> {
                                        transfers.add(form(r.body.readUtf8()))
                                        JSONObject().put("errno", 0)
                                    }
                                    else ->
                                        JSONObject().put("state", true).put("data", JSONObject())
                                }
                            MockResponse()
                                .setHeader("Content-Type", "application/json")
                                .setBody(data.toString())
                        }
                }
            server.start()
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.importCookie(
                    if (provider == CloudProvider.CLOUD115) "UID=991_A1; CID=fixture; SEID=fixture"
                    else "BDUSS=fixture"
                )
                app.session.bindAccount(
                    if (provider == CloudProvider.CLOUD115) "115:991" else "991"
                )
                owner = app.session.accountId()
                // Each fixture installs a new adapter and server for the same synthetic account.
                // Do not reuse directory metadata from a previous fixture's connection.
                app.directoryCache.invalidate(owner, listOf("/", "/77", "/90", "/分享保存"))
                val tls =
                    HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
                val http =
                    OkHttpClient.Builder()
                        .sslSocketFactory(tls.sslSocketFactory(), tls.trustManager)
                        .dns(
                            object : Dns {
                                override fun lookup(hostname: String) =
                                    listOf(InetAddress.getByName("127.0.0.1"))
                            }
                        )
                        .addInterceptor { chain ->
                            val req = chain.request()
                            chain.proceed(
                                if (req.url.host == host && req.url.port == 443)
                                    req.newBuilder()
                                        .url(req.url.newBuilder().port(server.port).build())
                                        .build()
                                else req
                            )
                        }
                        .cookieJar(app.session)
                        .build()
                val base = "https://$host:${server.port}"
                app.javaClass.getDeclaredField("http").apply { isAccessible = true }.set(app, http)
                app.javaClass
                    .getDeclaredField("api")
                    .apply { isAccessible = true }
                    .set(
                        app,
                        if (provider == CloudProvider.CLOUD115)
                            Pan115Api(
                                http,
                                Pan115Api.Endpoints(base, base, base, base, base, base),
                                cloudCipher = wire::clientCipher,
                            )
                        else PanApi(http, base),
                    )
            }
            app.cloudDownloadDefaults.set(owner, "/77", "/磁力下载")
            app.cloudDownloadDefaults.setFilter(
                owner,
                MagnetFileFilter(
                    enabled = true,
                    exclude = "sample",
                    types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
                ),
            )
            File(app.cacheDir, "magnet-metadata/$hash.torrent").delete()
        }

        fun external(link: String = magnet) =
            ActivityScenario.launch<CloudDownloadActivity>(
                Intent(Intent.ACTION_VIEW, Uri.parse(link))
                    .setPackage(app.packageName)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
            )

        fun task() = app.cloudSubmissions.state.value.last { it.profile == profile.id }

        fun requestCleanup() = CloudCleanupWorker.schedule(app, task().id, immediate = true)

        override fun close() {
            app.cloudSubmissions.state.value
                .filter { it.profile == profile.id }
                .forEach { t ->
                    listOf(
                            "cloud-submit:${t.id}",
                            "cloud-cleanup:${t.id}",
                            "cloud-cleanup-check:${t.id}",
                        )
                        .forEach {
                            WorkManager.getInstance(app).cancelUniqueWork(it).result.get()
                        }
                    app.cloudSubmissions.change(t.id) {
                        it.copy(status = CLOUD_REVIEW, cleanup = CLEANUP_FAILED)
                    }
                    app.cloudSubmissions.remove(t.id)
                }
            ins.runOnMainSync {
                app.activateProfile(original)
                app.profiles.remove(profile.id)
            }
            SessionStore(app, provider, profile.sessionStorage).clear()
            server.shutdown()
        }
    }

    private fun submitFast(f: Fixture) {
        val started = System.currentTimeMillis()
        f.external().use { scenario ->
            await("确认下载")
            eventually("Fast mode must enable confirmation") {
                device.findObject(By.text("确认下载"))?.parent?.isEnabled == true
            }
            val elapsed = System.currentTimeMillis() - started
            assertTrue("Confirmation took $elapsed ms", elapsed < 7000)
            assertFalse(device.hasObject(By.text("正在解析文件清单…")))
            shot("post-filter-confirm")
            await("确认下载").click()
            eventually("External window must close after queuing") {
                scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
            }
        }
        eventually("Task must reach 115") { f.sends.size == 1 && f.task().status == CLOUD_ACCEPTED }
        assertFalse(File(app.cacheDir, "magnet-metadata/$hash.torrent").exists())
        assertEquals("add_task_url", f.sends.single().getString("ac"))
        assertNull(f.sends.single().opt("wanted"))
    }

    @Test
    fun manuallyPastedEd2kUsesSameQueueAndDirectoryAsExternalLinks() {
        Fixture().use { f ->
            val ed2k = "ed2k://|file|Debian.iso|4096|${"c".repeat(32)}|/"
            ActivityScenario.launch(MainActivity::class.java).use {
                await("我的网盘")
                device.wait(Until.findObject(By.desc("更多操作")), 5000)!!.click()
                await("115 云下载").click()
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text =
                    ed2k
                await("ed2k 为单文件任务，按完整文件下载，不应用磁力文件过滤。")
                eventually("Manual ed2k confirmation must be enabled") {
                    device.findObject(By.text("确认下载"))?.parent?.isEnabled == true
                }
                shot("ed2k-manual")
                await("确认下载").click()
                eventually("Manual ed2k form must close after queuing") {
                    !device.hasObject(By.text("115 云下载"))
                }
                eventually("Manual ed2k must reach 115") {
                    f.sends.size == 1 && f.task().status == CLOUD_ACCEPTED
                }
                assertEquals(ed2k, f.sends.single().getString("url"))
                assertEquals("77", f.sends.single().getString("wp_path_id"))
                assertFalse(f.task().needsCleanup)
            }
        }
    }

    @Test
    fun ed2kSubmitsWholeFileToChosenDirectoryWithEitherMagnetFilterMode() {
        val ed2k = "ed2k://|file|Ubuntu%20Linux+镜像.iso|5368709120|${"a".repeat(32)}|/"
        for (before in listOf(false, true)) Fixture().use { f ->
            val filter =
                MagnetFileFilter(enabled = true, beforeDownload = before, include = "never-match")
            app.cloudDownloadDefaults.setFilter(f.owner, filter)
            f.external(ed2k).use { scenario ->
                await("115 云下载")
                await("ed2k 为单文件任务，按完整文件下载，不应用磁力文件过滤。")
                eventually("ed2k confirmation must not wait for BT metadata") {
                    device.findObject(By.text("确认下载"))?.parent?.isEnabled == true
                }
                assertFalse(device.hasObject(By.text("正在解析文件清单…")))
                shot("ed2k-confirm-${if (before) "before" else "after"}")
                await("确认下载").click()
                eventually("External window must close") {
                    scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                }
            }
            eventually("ed2k must reach URL task API") {
                f.sends.size == 1 && f.task().status == CLOUD_ACCEPTED
            }
            val task = f.task()
            assertEquals(ed2k, f.sends.single().getString("url"))
            assertEquals("77", f.sends.single().getString("wp_path_id"))
            assertEquals("Ubuntu Linux+镜像.iso", task.label)
            assertNull(task.indices)
            assertNull(task.filterSnapshot)
            assertNull(task.folder)
            assertFalse(task.needsCleanup)
            assertTrue(task.cleanup.isBlank())
            assertTrue(f.deleted.isEmpty())
            assertTrue(f.createdId.isBlank())
            assertEquals(filter, app.cloudDownloadDefaults.filter(f.owner))
            assertEquals(ed2k, CloudSubmissionStore(app).get(task.id)!!.magnet)
            val duplicate =
                app.cloudSubmissions.add(
                    task.copy(id = "duplicate-ed2k", magnet = ed2k.replace("Ubuntu", "Debian"))
                )
            assertEquals(task.id, duplicate.id)
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { CloudSubmissionWorker.enqueue(app, task.copy(indices = listOf(0))) }
            }
            assertEquals(1, f.sends.size)
        }
    }

    @Test
    fun fastSubmitThenCleanupUsesOriginalRulesAndNeverTouchesExistingFiles() {
        Fixture().use { f ->
            submitFast(f)
            assertNotNull(f.task().folder)
            assertFalse(f.task().filterSnapshot!!.beforeDownload)
            app.cloudDownloadDefaults.setFilter(f.owner, MagnetFileFilter(enabled = true))
            assertTrue(f.deleted.isEmpty())
            f.complete = true
            f.requestCleanup()
            eventually("Cleanup must finish") { f.task().cleanup == CLEANUP_DONE }
            assertEquals(setOf("402", "414"), f.deleted.toSet())
            assertEquals(1, f.sends.size)
            synchronized(f.rows) {
                assertTrue(f.rows["77"]!!.any { it.optString("fid") == "771" })
                assertTrue(f.rows[f.createdId]!!.any { it.optString("fid") == "900" })
                assertTrue(f.rows["400"]!!.any { it.optString("fid") == "401" })
                assertTrue(f.rows["410"]!!.any { it.optString("fid") == "413" })
            }
            assertEquals(CLEANUP_DONE, CloudSubmissionStore(app).get(f.task().id)!!.cleanup)
        }
    }

    @Test
    fun failedCleanupCanRetryFromOfflinePageWithoutResubmittingOrReevaluatingNewFiles() {
        Fixture().use { f ->
            f.rejectDelete = true
            submitFast(f)
            f.complete = true
            f.requestCleanup()
            eventually("Rejected cleanup must remain retryable") {
                f.task().cleanup == CLEANUP_FAILED
            }
            assertNotNull(f.task().cleanupPlan)
            synchronized(f.rows) { f.rows["400"]!!.add(file("415", "400", "new-sample.txt", 10)) }
            app.cloudDownloadDefaults.setFilter(f.owner, MagnetFileFilter(enabled = true))
            f.rejectDelete = false
            ActivityScenario.launch(MainActivity::class.java).use {
                await("我的网盘")
                device.findObjects(By.text("设置")).last().click()
                await("离线任务列表").click()
                await("整理失败")
                shot("cleanup-failed")
                await("重试整理").click()
                eventually("Retry must finish only the original cleanup") {
                    f.task().cleanup == CLEANUP_DONE
                }
                await("已整理")
                shot("cleanup-done")
            }
            assertEquals(1, f.sends.size)
            assertEquals(setOf("402", "414"), f.deleted.toSet())
            synchronized(f.rows) {
                assertTrue(f.rows["400"]!!.any { it.optString("fid") == "415" })
            }
        }
    }

    @Test
    fun cleanupPausesOnAccountChangeAndResumesOnlyWithOriginalAccount() {
        Fixture().use { f ->
            submitFast(f)
            ins.runOnMainSync { app.activateProfile(f.original) }
            val work =
                OneTimeWorkRequestBuilder<CloudCleanupWorker>()
                    .setInputData(workDataOf("id" to f.task().id))
                    .build()
            WorkManager.getInstance(app).enqueue(work).result.get()
            eventually("Wrong account must block cleanup") { f.task().cleanup == CLEANUP_BLOCKED }
            assertTrue(f.deleted.isEmpty())
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { CloudCleanupWorker.retry(app, f.task()) }
            }
            f.complete = true
            ins.runOnMainSync { app.activateProfile(f.profile.id) }
            f.requestCleanup()
            eventually("Original account must resume cleanup") { f.task().cleanup == CLEANUP_DONE }
            assertEquals(1, f.sends.size)
        }
    }

    @Test
    fun existingOfflineTaskIsNotAdoptedOrResubmitted() {
        Fixture().use { f ->
            f.preexisting = true
            f.external().use { scenario ->
                await("确认下载")
                eventually("Confirmation must be enabled") {
                    device.findObject(By.text("确认下载"))?.parent?.isEnabled == true
                }
                await("确认下载").click()
                eventually("External window must close") {
                    scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                }
            }
            eventually("Existing task must require review") {
                app.cloudSubmissions.state.value.any {
                    it.profile == f.profile.id && it.status == CLOUD_REVIEW
                }
            }
            assertTrue(f.createdId.isBlank())
            assertTrue(f.sends.isEmpty())
            assertTrue(f.deleted.isEmpty())
        }
    }

    private fun enter115Share() {
        device.wait(Until.findObject(By.desc("更多操作")), 5000)!!.click()
        await("打开分享链接").click()
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text =
            "https://115.com/s/test?password=ab12"
        await("打开并读取").click()
    }

    @Test
    fun appShareFallbackKeepsCookieAndSavesThroughCompatibleEndpoint() {
        Fixture().use { f ->
            f.webShareRejected = true
            val before = app.session.header("115.com")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("我的网盘")
                enter115Share()
                await("分享内容")
                await("共享文件.txt")
                assertEquals(
                    listOf("/share/snap", "/share/snap", "/android/2.0/share/snap"),
                    f.shareReads.map { it.first },
                )
                assertTrue(f.shareReads.first().second!!.contains("UID=991_A1"))
                assertNull(f.shareReads[1].second)
                assertTrue(f.shareReads.last().second!!.contains("UID=991_A1"))
                assertEquals(before, app.session.header("115.com"))
                assertTrue(app.session.loggedIn())
                shot("share-app-fallback")
                device.findObject(By.desc("勾选 共享文件.txt")).click()
                await("保存到 115").click()
                eventually("Compatible share save must reach server") { f.transfers.size == 1 }
                assertEquals("0", f.transfers.single()["cid"])
                scenario.onActivity {
                    androidx.lifecycle
                        .ViewModelProvider(it)[dev.jianpan.ui.CloudModel::class.java]
                        .browse("/77", true)
                }
                await("旧文件.txt")
                assertEquals(before, app.session.header("115.com"))
            }
            app.http
                .newCall(
                    Request.Builder().url("https://115.com:${f.server.port}/video.bin").build()
                )
                .execute()
                .use {
                    assertEquals(200, it.code)
                    assertTrue(it.body!!.bytes().size > 1000)
                }
        }
    }

    @Test
    fun shareRejectionCannotEraseLoginOrPreventDirectoryAndMediaRequests() {
        Fixture().use { f ->
            f.webShareRejected = true
            f.appShareAllowed = false
            val before = app.session.header("115.com")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("我的网盘")
                enter115Share()
                assertTrue(device.wait(Until.hasObject(By.textContains("分享读取 未通过登录校验")), 12000))
                ins.uiAutomation.clearCache()
                assertTrue(device.hasObject(By.textContains("分享读取 未通过登录校验")))
                assertFalse(device.hasObject(By.textContains("CK 已失效")))
                assertTrue(app.session.loggedIn())
                assertEquals(before, app.session.header("115.com"))
                scenario.onActivity {
                    val model =
                        androidx.lifecycle
                            .ViewModelProvider(it)[dev.jianpan.ui.CloudModel::class.java]
                    assertTrue(model.hasSession)
                    assertNotNull(model.account)
                }
                shot("share-denied-session-kept")
                await("取消").click()
                scenario.onActivity {
                    androidx.lifecycle
                        .ViewModelProvider(it)[dev.jianpan.ui.CloudModel::class.java]
                        .browse("/77", true)
                }
                await("旧文件.txt")
                assertTrue(f.authenticatedFileReads.contains("/files"))
            }
            app.http
                .newCall(
                    Request.Builder().url("https://115.com:${f.server.port}/video.bin").build()
                )
                .execute()
                .use {
                    assertEquals(200, it.code)
                    assertTrue(it.body!!.bytes().size > 1000)
                }
            assertEquals(before, app.session.header("115.com"))
        }
    }

    private fun sharePicker(provider: CloudProvider) {
        Fixture(provider).use { f ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("我的网盘")
                device.wait(Until.findObject(By.desc("更多操作")), 5000)!!.click()
                await("打开分享链接").click()
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text =
                    if (provider == CloudProvider.CLOUD115) "https://115.com/s/test"
                    else "https://pan.baidu.com/s/1test"
                await("打开并读取").click()
                await("分享内容")
                await("共享文件.txt")
                assertFalse(device.hasObject(By.clazz("android.widget.EditText")))
                fun pick(cancel: Boolean) {
                    device.wait(Until.findObject(By.descStartsWith("保存目录：")), 5000)!!.click()
                    await("选择分享保存目录")
                    await("分享保存").click()
                    eventually("Folder picker must load selected directory") {
                        device.findObject(By.desc("确认选择目录"))?.isEnabled == true
                    }
                    if (cancel) await("取消").click()
                    else device.findObject(By.desc("确认选择目录"))!!.click()
                    await("分享内容")
                }
                pick(true)
                assertTrue(device.hasObject(By.desc("保存目录：/")))
                pick(false)
                eventually("Chosen folder must be displayed") {
                    device.hasObject(By.desc("保存目录：/分享保存"))
                }
                scenario.recreate()
                await("分享内容")
                assertTrue(device.hasObject(By.desc("保存目录：/分享保存")))
                shot("share-picker-${provider.id}")
                device.findObject(By.desc("勾选 共享文件.txt")).click()
                await(if (provider == CloudProvider.CLOUD115) "保存到 115" else "保存到百度").click()
                eventually("Share must save to chosen folder") { f.transfers.isNotEmpty() }
                assertEquals(
                    if (provider == CloudProvider.CLOUD115) "90" else "/分享保存",
                    f.transfers.single()[if (provider == CloudProvider.CLOUD115) "cid" else "path"],
                )
                assertEquals("/77", app.cloudDownloadDefaults.get(f.owner)!!.path)
            }
        }
    }

    @Test
    fun baiduShareUsesFolderPickerAndKeepsChoiceAcrossRecreation() =
        sharePicker(CloudProvider.BAIDU)

    @Test
    fun pan115ShareUsesFolderPickerAndCancelDoesNotChangeDestination() =
        sharePicker(CloudProvider.CLOUD115)
}
