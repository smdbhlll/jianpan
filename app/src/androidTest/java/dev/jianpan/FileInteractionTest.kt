package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import dev.jianpan.ui.CloudModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileInteractionTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun eventually(label: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < until) {
            var ok = false
            ins.runOnMainSync { ok = condition() }
            if (ok) return
            Thread.sleep(80)
        }
        error(label)
    }

    private fun text(value: String) =
        device.wait(Until.findObject(By.text(value)), 10000) ?: error("未显示 $value")

    private fun desc(value: String) =
        device.wait(Until.findObject(By.desc(value)), 10000) ?: error("未显示 $value")

    private fun shot(name: String) {
        device.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "file-interaction").apply { mkdirs() }
        device.takeScreenshot(File(dir, "$name.png"))
        device.dumpWindowHierarchy(File(dir, "$name.xml"))
    }

    private fun awaitBackground(expected: Int) {
        repeat(60) {
            val bitmap = ins.uiAutomation.takeScreenshot()
            val pixel = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
            bitmap.recycle()
            if (pixel == expected) return
            Thread.sleep(100)
        }
        error("主题背景未完成切换")
    }

    private fun mainActivity(): MainActivity? =
        ActivityLifecycleMonitorRegistry.getInstance()
            .getActivitiesInStage(Stage.RESUMED)
            .filterIsInstance<MainActivity>()
            .firstOrNull()

    private inner class Fixture : AutoCloseable {
        private val previous = app.profile.id
        private val theme = app.themeMode
        private val server = MockWebServer()
        lateinit var profile: AccountProfile
        val accountReads = AtomicInteger()
        val listReads = AtomicInteger()
        val searches = AtomicInteger()
        val avatarReads = AtomicInteger()
        val deletes = AtomicInteger()
        @Volatile var noOpDelete = false
        @Volatile var failLists = false
        @Volatile var deleteResponse: CountDownLatch? = null
        @Volatile var directoryResponse: CountDownLatch? = null
        val items = CopyOnWriteArrayList<Node>()
        val forms = CopyOnWriteArrayList<Set<String>>()
        val media = File(app.cacheDir, "navigation-fixture.mp4")
        val base: String
        private val originalHttp: OkHttpClient

        init {
            Configurator.getInstance().waitForIdleTimeout = 200
            ins.context.assets.open("landscape.mp4").use { input ->
                media.outputStream().use { input.copyTo(it) }
            }
            val cert =
                HeldCertificate.Builder()
                    .commonName("localhost")
                    .addSubjectAlternativeName("localhost")
                    .build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
                false,
            )
            val trust =
                HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
            val client =
                OkHttpClient.Builder()
                    .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                    .build()
            val png =
                ByteArrayOutputStream()
                    .apply {
                        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                            .compress(Bitmap.CompressFormat.PNG, 100, this)
                    }
                    .toByteArray()
            items.add(Node(10, "/10", "视频目录", true, provider = "115", remoteId = "10"))
            items.add(Node(20, "/10/20", "第二层", true, provider = "115", remoteId = "20"))
            items.add(Node(42, "/42", "待删除.txt", false, provider = "115", remoteId = "42"))
            for (n in 1..60) items.add(
                Node(
                    (100 + n).toLong(),
                    "/10/20/${100+n}",
                    "视频%02d.mp4".format(n),
                    false,
                    size = media.length(),
                    provider = "115",
                    remoteId = "${100+n}",
                    pickCode = "p${100+n}",
                )
            )
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val url = request.requestUrl!!
                        return when (url.encodedPath) {
                            "/files",
                            "/files/search" -> {
                                if (failLists) return MockResponse().setResponseCode(503)
                                val searching = url.encodedPath.endsWith("search")
                                if (searching) searches.incrementAndGet()
                                else listReads.incrementAndGet()
                                val cid = url.queryParameter("cid") ?: "0"
                                val offset = url.queryParameter("offset")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                                val limit = url.queryParameter("limit")?.toIntOrNull()?.coerceAtLeast(1) ?: 200
                                val rows = items.filter {
                                    if (searching)
                                        it.name.contains(
                                            url.queryParameter("search_value").orEmpty()
                                        )
                                    else Pan115Api.directoryId(parentPath(it.path)) == cid
                                }
                                val page = rows.drop(offset).take(limit)
                                json(
                                    JSONObject()
                                        .put("state", true)
                                        .put("cid", cid)
                                        .put("count", rows.size)
                                        .put(
                                            "data",
                                            JSONArray(
                                                page.map { n ->
                                                    JSONObject()
                                                        .put(
                                                            if (n.directory) "cid" else "fid",
                                                            n.remoteId,
                                                        )
                                                        .put("n", n.name)
                                                        .put("s", n.size)
                                                        .put("te", n.modified)
                                                        .put("pc", n.pickCode)
                                                        .put(
                                                            "parent_id",
                                                            Pan115Api.directoryId(
                                                                parentPath(n.path)
                                                            ),
                                                        )
                                                }
                                            ),
                                        )
                                )
                            }
                            "/rb/delete" -> {
                                deletes.incrementAndGet()
                                deleteResponse?.await(15, TimeUnit.SECONDS)
                                val form =
                                    ("https://fixture.invalid/?" + request.body.readUtf8())
                                        .toHttpUrl()
                                forms.add(form.queryParameterNames)
                                val ids =
                                    form.queryParameterNames
                                        .filter { it.startsWith("fid[") }
                                        .map { form.queryParameter(it) }
                                        .toSet()
                                if (!noOpDelete) {
                                    val paths = items.filter { it.remoteId in ids }.map { it.path }
                                    items.removeAll { item ->
                                        paths.any {
                                            item.path == it || item.path.startsWith("$it/")
                                        }
                                    }
                                }
                                json(JSONObject().put("state", true))
                            }
                            "/avatar.png" -> {
                                avatarReads.incrementAndGet()
                                MockResponse()
                                    .setHeader("Content-Type", "image/png")
                                    .setBody(Buffer().write(png))
                            }
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
            server.start()
            base = server.url("/").toString().trimEnd('/')
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                app.session.importCookie("UID=123_test; CID=fixture; SEID=fixture")
                app.session.bindAccount("115:123")
                app.setTheme(ThemeMode.LIGHT)
                app.clearCloudCache()
            }
            originalHttp = app.http
            val wire = Pan115Api(client, Pan115Api.Endpoints(base, base, base, base, base, base))
            val api =
                object : CloudApi by wire {
                    override fun listProgressive(path: String, progress: (List<Node>) -> Unit): List<Node> {
                        directoryResponse?.await(15, TimeUnit.SECONDS)
                        return wire.listProgressive(path, progress)
                    }

                    override fun account(): Account {
                        accountReads.incrementAndGet()
                        return Account(
                            "交互验证",
                            "$base/avatar.png?token=${accountReads.get()}",
                            1,
                            10,
                            100,
                            "115:123",
                        )
                    }

                    override fun playbackProgress(file: Node): RemotePlaybackProgress? = null

                    override fun savePlaybackProgress(
                        file: Node,
                        positionSeconds: Long,
                        completed: Boolean,
                    ) = false
                }
            ins.runOnMainSync {
                app.javaClass
                    .getDeclaredField("http")
                    .apply { isAccessible = true }
                    .set(app, client)
                app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, api)
            }
        }

        fun launch() = ActivityScenario.launch(MainActivity::class.java).also { text("视频目录") }

        fun model(scenario: ActivityScenario<MainActivity>): CloudModel {
            lateinit var model: CloudModel
            scenario.onActivity { model = ViewModelProvider(it)[CloudModel::class.java] }
            return model
        }

        override fun close() {
            ins.runOnMainSync {
                PlaybackService.endPlayback(app)
                mainActivity()?.finish()
                app.javaClass
                    .getDeclaredField("http")
                    .apply { isAccessible = true }
                    .set(app, originalHttp)
                app.activateProfile(previous)
                app.setTheme(theme)
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(profile.id)
                app.deleteSharedPreferences(profile.settingsStorage)
            }
            server.shutdown()
            media.delete()
        }

        private fun json(data: JSONObject) =
            MockResponse().setHeader("Content-Type", "application/json").setBody(data.toString())
    }

    @Test
    fun videoRowsShowSavedProgressAndUpdateWithoutRefreshingTheDirectory() {
        Fixture().use { f ->
            val video = f.items.first { it.name == "视频01.mp4" }
            val owner = app.session.accountId()
            val prefs = app.getSharedPreferences("playback_progress", 0)
            val key = playbackProgressKey(owner, video)
            val previous = prefs.getString(key, null)
            fun progressFor(name: String): Float? {
                fun search(node: AccessibilityNodeInfo): Float? {
                    val children = (0 until node.childCount).mapNotNull(node::getChild)
                    if (children.any { it.text?.toString() == name })
                        return children.firstNotNullOfOrNull { it.rangeInfo?.current }
                    return children.firstNotNullOfOrNull(::search)
                }
                ins.uiAutomation.clearCache()
                return ins.uiAutomation.rootInActiveWindow?.let(::search)
            }
            fun awaitProgress(name: String, expected: Float) {
                repeat(70) {
                    val current = progressFor(name)
                    if (current != null && kotlin.math.abs(current - expected) < .01f) return
                    Thread.sleep(100)
                }
                shot("video-progress-failure")
                error("$name 应显示 $expected，实际 ${progressFor(name)}")
            }
            try {
                val history = app.playbackHistory.open(owner, video)!!
                ins.runOnMainSync { history.record(4_000, 10_000, completed = false) }
                f.launch().use {
                    text("待删除.txt")
                    assertNull(progressFor("待删除.txt"))
                    text("视频目录").click()
                    text("第二层").click()
                    text(video.name)
                    awaitProgress(video.name, .4f)
                    awaitProgress("视频02.mp4", 0f)
                    val reads = f.listReads.get()
                    shot("video-progress-light")
                    ins.runOnMainSync { history.record(10_000, 10_000, completed = true) }
                    awaitProgress(video.name, 1f)
                    assertEquals(reads, f.listReads.get())
                    ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
                    awaitProgress(video.name, 1f)
                    shot("video-progress-dark")
                }
            } finally {
                prefs.edit().putString(key, previous).apply()
            }
        }
    }

    @Test
    fun pullRefreshUpdatesFilesIncludingEmptyFoldersAndNamesWrap() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                val model = f.model(scenario)
                eventually("initial load") { !model.listingLoading && !model.busy }
                desc("更多操作").click()
                assertFalse(device.hasObject(By.text("刷新文件")))
                device.pressBack()
                val longName = "这是用于验证两行文件名显示的很长很长的文件名称不会再被第一行直接截断.txt"
                f.items.add(Node(999, "/999", longName, false, provider = "115", remoteId = "999"))
                val previousReads = f.listReads.get()
                fun pull() {
                    device.swipe(
                        device.displayWidth / 2,
                        device.displayHeight / 4,
                        device.displayWidth / 2,
                        device.displayHeight * 3 / 4,
                        50,
                    )
                }
                pull()
                eventually("pull must fetch fresh files") {
                    f.listReads.get() > previousReads && !model.listingLoading
                }
                val longTitle = text(longName)
                assertTrue(
                    "long name should occupy two lines",
                    longTitle.visibleBounds.height() > text("待删除.txt").visibleBounds.height() * 1.5,
                )
                shot("pull-refresh-two-line-name")
                f.failLists = true
                pull()
                eventually("failed refresh should preserve files") {
                    !model.listingLoading && model.error.isNotBlank()
                }
                assertEquals(3, model.files.size)
                text("知道了").click()
                assertTrue(device.wait(Until.gone(By.text("操作提示")), 5000))
                device.waitForIdle()
                f.failLists = false
                f.items.clear()
                pull()
                try {
                    text("文件夹为空")
                } catch (e: Exception) {
                    shot("empty-refresh-failure")
                    error(
                        "Empty refresh: reads=${f.listReads.get()}, loading=${model.listingLoading}, busy=${model.busy}, path=${model.path}, files=${model.files.size}, error=${model.error}; $e"
                    )
                }
                f.items.add(
                    Node(1000, "/1000", "空目录刷新后.txt", false, provider = "115", remoteId = "1000")
                )
                pull()
                text("空目录刷新后.txt")
            }
        }
    }

    @Test
    fun longPressMenuSelectsAndBatchDeleteUsesBottomBarAndActuallyRemovesItems() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                val model = f.model(scenario)
                text("视频目录").longClick()
                text("多选").click()
                text("已选 1 项")
                assertFalse(device.hasObject(By.text("首页")))
                assertFalse(device.hasObject(By.text("设置")))
                assertFalse(device.hasObject(By.desc("文件操作 视频目录")))
                desc("已选文件更多").click()
                text("重命名")
                text("复制")
                device.pressBack()
                text("待删除.txt").click()
                text("已选 2 项")
                shot("selection-light")
                scenario.onActivity { app.setTheme(ThemeMode.DARK) }
                awaitBackground(0xFF101318.toInt())
                shot("selection-dark")
                desc("已选文件删除").click()
                text("删除 2 个项目？")
                text("删除").click()
                eventually("删除后根目录应为空") {
                    !model.busy && model.files.isEmpty() && model.selected.isEmpty()
                }
                assertEquals(1, f.deletes.get())
                assertEquals(setOf("fid[0]", "fid[1]"), f.forms.single())
                assertTrue(f.items.isEmpty())
                text("首页")
                text("文件夹为空")
            }
        }
    }

    @Test
    fun deleteShowsOneLoadingStatusThroughDirectoryRefresh() {
        Fixture().use { fixture ->
            fixture.launch().use { scenario ->
                val model = fixture.model(scenario)
                eventually("目录应先加载完成") { !model.busy && !model.listingLoading }
                val deleteResponse = CountDownLatch(1)
                val directoryResponse = CountDownLatch(1)
                fixture.deleteResponse = deleteResponse
                fixture.directoryResponse = directoryResponse
                val label = By.text("正在删除 1 个项目")
                fun assertSingleStatus() {
                    if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                    val status = device.wait(Until.findObject(label), 5000) ?: error("未显示删除状态")
                    assertEquals(1, device.findObjects(label).size)
                    assertTrue(status.visibleBounds.bottom < device.displayHeight / 2)
                    assertFalse(device.hasObject(By.text("正在读取文件")))
                }
                try {
                    text("待删除.txt").longClick()
                    text("多选").click()
                    desc("已选文件删除").click()
                    text("删除 1 个项目？")
                    device.findObjects(By.text("删除")).minByOrNull { it.visibleBounds.centerY() }!!.click()
                    eventually("删除请求应已发出") { fixture.deletes.get() == 1 && !model.listingLoading }
                    assertSingleStatus()
                    deleteResponse.countDown()
                    eventually("删除后应重新读取目录") { model.listingLoading }
                    assertSingleStatus()
                } finally {
                    deleteResponse.countDown()
                    directoryResponse.countDown()
                }
                eventually("文件应已删除且操作结束") {
                    !model.busy && !model.listingLoading && model.files.none { it.remoteId == "42" }
                }
                assertTrue(device.wait(Until.gone(label), 5000))
                assertTrue(model.error.isBlank())
            }
        }
    }

    @Test
    fun searchSelectionReusesHeaderAndInvertsAllLoadedResults() {
        Fixture().use { fixture ->
            fixture.launch().use { scenario ->
                val model = fixture.model(scenario)
                scenario.onActivity { model.search("视频") }
                eventually("搜索加载") { !model.searchLoading && model.searchResults.size == 61 }
                desc("关闭搜索")
                val originalBounds = text("视频目录").visibleBounds
                text("视频目录").longClick()
                text("多选").click()
                text("已选 1 项")
                assertFalse(device.hasObject(By.desc("关闭搜索")))
                assertEquals(originalBounds, text("视频目录").visibleBounds)

                text("反选").click()
                text("已选 60 项")
                scenario.onActivity {
                    assertEquals(
                        model.searchResults.filterNot { it.directory }.map { it.path }.toSet(),
                        model.selected,
                    )
                }
                device.pressBack()
                desc("关闭搜索")
                scenario.onActivity {
                    assertTrue(model.searching)
                    assertEquals("视频", model.query)
                    assertTrue(model.selected.isEmpty())
                }
            }
        }
    }

    @Test
    fun acknowledgedNoOpDeleteKeepsSelectionAndShowsFailure() {
        Fixture().use { f ->
            f.noOpDelete = true
            f.launch().use { scenario ->
                val model = f.model(scenario)
                text("待删除.txt").longClick()
                text("多选").click()
                desc("已选文件删除").click()
                text("删除").click()
                eventually("未删除不能显示成功") { !model.busy && model.error.contains("仍有 1 个项目") }
                assertEquals(setOf("/42"), model.selected)
                assertTrue(model.files.any { it.remoteId == "42" })
                assertEquals(1, f.deletes.get())
                shot("delete-unconfirmed")
            }
        }
    }

    @Test
    fun cacheSurvivesPageChangesModelRecreationAndSignedAvatarUrls() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                val model = f.model(scenario)
                eventually("账号加载") { !model.busy }
                text("设置").click()
                eventually("头像加载") { f.avatarReads.get() == 1 }
                shot("cached-settings")
                text("首页").click()
                text("设置").click()
                assertEquals(1, f.avatarReads.get())
                val avatarStore = AvatarStore(File(app.filesDir, "account-avatars"))
                try {
                    runBlocking {
                        avatarStore
                            .load(
                                app.session.accountId(),
                                "${f.base}/different/avatar.png?token=new",
                                app.http,
                                app.profile.provider,
                            )
                            ?.join()
                    }
                    assertNotNull(avatarStore.images.value[app.session.accountId()])
                } finally {
                    avatarStore.close()
                }
                assertEquals(1, f.avatarReads.get())
                ins.runOnMainSync { model.search("视频") }
                eventually("搜索加载") { !model.searchLoading && model.searchResults.isNotEmpty() }
                ins.runOnMainSync {
                    model.closeSearch()
                    model.search("视频")
                }
                eventually("重复搜索缓存") { !model.searchLoading && model.searchResults.isNotEmpty() }
                assertEquals(1, f.searches.get())
                text("视频目录").longClick()
                text("多选").click()
                desc("已选文件更多").click()
                text("复制")
                device.pressBack()
                shot("search-selection")
            }
            f.launch().use { scenario ->
                val model = f.model(scenario)
                eventually("缓存恢复") { !model.busy && !model.restoringSession }
                assertEquals(1, f.accountReads.get())
                assertEquals(1, f.listReads.get())
                ins.runOnMainSync { model.verify() }
                eventually("手动刷新账号") { !model.busy && f.accountReads.get() == 2 }
                f.failLists = true
                ins.runOnMainSync { model.refresh() }
                eventually("失败结束且保留缓存") { !model.listingLoading && model.error.isNotBlank() }
                assertEquals(2, model.files.size)
            }
        }
    }

    @Test
    fun playingBackAfterSystemDestroysHomeRestoresFolderAndScroll() {
        Fixture().use { f ->
            var controller: MediaController? = null
            try {
                val activity =
                    ins.startActivitySync(
                        Intent(app, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ) as MainActivity
                text("视频目录").click()
                text("第二层").click()
                text("视频01.mp4")
                lateinit var oldModel: CloudModel
                ins.runOnMainSync {
                    oldModel = ViewModelProvider(activity)[CloudModel::class.java]
                    oldModel.listState().requestScrollToItem(25, 13)
                }
                eventually("滚动位置") { oldModel.listState().firstVisibleItemIndex == 25 }
                var index = 0
                var offset = 0
                ins.runOnMainSync {
                    index = oldModel.listState().firstVisibleItemIndex
                    offset = oldModel.listState().firstVisibleItemScrollOffset
                }
                val node = f.items.first { it.path == "/10/20/125" }
                ins.runOnMainSync {
                    activity.startActivity(
                        Intent(activity, PlayerActivity::class.java)
                            .putExtra("node", node.json().toString())
                            .putExtra("owner", app.session.accountId())
                            .putExtra(
                                "prepared",
                                JSONObject()
                                    .put("url", f.media.toURI().toString())
                                    .put("route", "OPEN115_ORIGINAL")
                                    .put("userAgent", "fixture")
                                    .put("referer", f.base)
                                    .toString(),
                            )
                    )
                }
                lateinit var future:
                    com.google.common.util.concurrent.ListenableFuture<MediaController>
                ins.runOnMainSync {
                    future =
                        MediaController.Builder(
                                app,
                                SessionToken(app, ComponentName(app, PlaybackService::class.java)),
                            )
                            .buildAsync()
                }
                controller = future.get(15, TimeUnit.SECONDS)
                eventually("实际视频解码") {
                    controller!!.isPlaying && controller!!.videoSize.width > 0
                }
                // Fresh devices show a system fullscreen tutorial that consumes the first Back.
                device.wait(Until.findObject(By.res("com.android.systemui:id/ok")), 1500)?.click()
                // A normal configuration recreation retains its ViewModel. Discard that store
                // first so this exercises Android saved-state restoration without that shortcut.
                ins.runOnMainSync {
                    activity.viewModelStore.clear()
                    activity.recreate()
                }
                eventually("后台主页面已销毁") { activity.isDestroyed }
                device.pressBack()
                // Media3 may consume Back to hide its controls before dispatching activity Back.
                if (!device.wait(Until.gone(By.res(app.packageName, "cloud_player")), 1500)) {
                    device.pressBack()
                }
                try {
                    eventually("返回应新建页面并恢复子目录") {
                        val restored =
                            mainActivity()?.let { ViewModelProvider(it)[CloudModel::class.java] }
                        restored != null &&
                            restored !== oldModel &&
                            restored.path == "/10/20" &&
                            !restored.listingLoading &&
                            restored.files.size == 60
                    }
                } catch (e: Exception) {
                    shot("return-after-destroy-failure")
                    var state = ""
                    ins.runOnMainSync {
                        state =
                            mainActivity()?.let {
                                val current = ViewModelProvider(it)[CloudModel::class.java]
                                "path=${current.path}, loading=${current.listingLoading}, files=${current.files.size}, error=${current.error}, isOld=${current === oldModel}"
                            } ?: "No resumed MainActivity"
                    }
                    error("返回应恢复子目录: $state; $e")
                }
                eventually("滚动位置恢复") {
                    val model = ViewModelProvider(mainActivity()!!)[CloudModel::class.java]
                    model.listState().firstVisibleItemIndex == index &&
                        model.listState().firstVisibleItemScrollOffset == offset
                }
                assertEquals(1, f.accountReads.get())
                assertEquals(3, f.listReads.get())
                shot("return-after-destroy")
            } finally {
                ins.runOnMainSync { controller?.release() }
            }
        }
    }

    @Test
    fun deleteInLargePagedDirectoryPreservesScrollWithoutPartialBatchJumps() {
        Fixture().use { f ->
            f.items.add(Node(30, "/30", "大目录", true, provider = "115", remoteId = "30"))
            for (n in 1..450) {
                f.items.add(
                    Node(
                        (1000 + n).toLong(),
                        "/30/${1000 + n}",
                        "文件%03d.txt".format(n),
                        false,
                        size = n.toLong(),
                        modified = 1_700_000_000L + n,
                        provider = "115",
                        remoteId = "${1000 + n}",
                    )
                )
            }
            f.launch().use { scenario ->
                val model = f.model(scenario)
                eventually("initial root load") { !model.busy && !model.listingLoading }
                ins.runOnMainSync {
                    model.browse("/30")
                    model.changeSort(1)
                }
                eventually("all 450 items loaded") {
                    !model.listingLoading && model.files.size == 450
                }
                ins.runOnMainSync {
                    model.listState(false).requestScrollToItem(120, 17)
                }
                eventually("scrolled to target offset") {
                    model.listState(false).firstVisibleItemIndex == 120
                }
                val observedSizes = CopyOnWriteArrayList<Int>()
                lateinit var targetNode: Node
                ins.runOnMainSync {
                    targetNode = model.sortedFiles(false)[122]
                }
                ins.runOnMainSync { model.deleteAcrossDrives(listOf(targetNode)) }
                val deadline = System.currentTimeMillis() + 15_000
                while (System.currentTimeMillis() < deadline) {
                    var done = false
                    ins.runOnMainSync {
                        observedSizes.add(model.files.size)
                        done = !model.busy && !model.listingLoading && model.files.size == 449
                    }
                    if (done) break
                    Thread.sleep(20)
                }
                assertTrue(
                    "Deleting in a multi-page directory must not flash partial batches: $observedSizes",
                    observedSizes.all { it == 450 || it == 449 },
                )
                var finalIndex = -1
                ins.runOnMainSync {
                    finalIndex = model.listState(false).firstVisibleItemIndex
                }
                assertEquals(120, finalIndex)
            }
        }
    }
}
