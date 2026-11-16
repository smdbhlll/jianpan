package dev.jianpan

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.ui.CloudDownloadActivity
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecycleShareFlowTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String): UiObject2 {
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            // API 36 may retain stale Compose accessibility nodes after slot updates.
            ins.uiAutomation.clearCache()
            device.findObject(By.text(text))?.let {
                return it
            }
            Thread.sleep(100)
        }
        ins.uiAutomation.clearCache()
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "recycle-failure.xml"))
        device.takeScreenshot(File(app.getExternalFilesDir(null), "recycle-failure.png"))
        error("Missing $text")
    }

    private fun awaitGone(selector: BySelector) {
        val deadline = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < deadline) {
            ins.uiAutomation.clearCache()
            if (!device.hasObject(selector)) return
            Thread.sleep(100)
        }
        error("Still present: $selector")
    }

    private fun assertFullPage() {
        val page = device.wait(Until.findObject(By.desc("独立管理页面")), 5000) ?: error("管理页面未显示")
        assertTrue(page.visibleBounds.width() >= device.displayWidth * .95)
        assertTrue(page.visibleBounds.height() >= device.displayHeight * .85)
        assertFalse(device.hasObject(By.text("首页")))
    }

    private fun returnToSettings() {
        device.wait(Until.findObject(By.desc("返回设置")), 5000)!!.click()
        awaitGone(By.desc("独立管理页面"))
        await("主题模式")
    }

    private fun tabSettings() = device.findObjects(By.text("设置")).last().click()

    private fun screenshot(name: String) {
        ins.uiAutomation.clearCache()
        device.takeScreenshot(File(app.getExternalFilesDir(null), "$name.png"))
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "$name.xml"))
    }

    private inner class Fixture(val provider: CloudProvider) : AutoCloseable {
        val original = app.profile.id
        lateinit var profile: AccountProfile
        val server = MockWebServer()
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        val wire = Cloud115WireFixture()
        val taskPages = CopyOnWriteArrayList<Int>()
        @Volatile var restored = false
        @Volatile var deleted = false
        @Volatile var percent = 25
        @Volatile var taskError = false
        @Volatile var rejectDelete = false
        @Volatile var pagedTasks = false

        init {
            Configurator.getInstance().waitForIdleTimeout = 200
            val host = if (provider == CloudProvider.CLOUD115) "115.com" else "pan.baidu.com"
            val cert =
                HeldCertificate.Builder().commonName(host).addSubjectAlternativeName(host).build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
                false,
            )
            server.dispatcher =
                object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        requests.add(request)
                        println(
                            "Recycle fixture ${provider.id}: ${request.requestUrl!!.encodedPath}, progress=$percent"
                        )
                        val path = request.requestUrl!!.encodedPath
                        val is115 = provider == CloudProvider.CLOUD115
                        val rows = mutableListOf<String>()
                        if (!restored)
                            rows.add(
                                if (is115)
                                    """{"id":"501","file_name":"回收文件甲.txt","type":1,"file_size":1024,"dtime":1700000000,"parent_name":"原目录"}"""
                                else
                                    """{"fs_id":"501","server_filename":"回收文件甲.txt","path":"/原目录/回收文件甲.txt","size":1024,"server_mtime":1700000000}"""
                            )
                        if (!deleted)
                            rows.add(
                                if (is115)
                                    """{"id":"502","file_name":"回收文件乙.txt","type":1,"file_size":2048}"""
                                else
                                    """{"fs_id":"502","server_filename":"回收文件乙.txt","path":"/原目录/回收文件乙.txt","size":2048}"""
                            )
                        val body =
                            when (path) {
                                "/api/gettemplatevariable" ->
                                    """{"errno":0,"result":{"bdstoken":"fixture","username":"回收测试","uk":"123"}}"""
                                "/api/quota" -> """{"errno":0,"used":1024,"total":4096}"""
                                "/api/list" -> """{"errno":0,"list":[]}"""
                                "/files/uploadinfo" -> """{"state":true,"user_id":"123"}"""
                                "/" -> """{"state":true,"data":{"user_name":"回收测试"}}"""
                                "/files" -> """{"state":true,"cid":"0","count":0,"data":[]}"""
                                "/rb",
                                "/api/recycle/list" ->
                                    if (is115)
                                        """{"state":true,"count":${rows.size},"data":[${rows.joinToString()}]}"""
                                    else
                                        """{"errno":0,"has_more":0,"list":[${rows.joinToString()}]}"""
                                "/rb/revert",
                                "/api/recycle/restore" -> {
                                    restored = true
                                    if (is115) """{"state":true}""" else """{"errno":0}"""
                                }
                                "/rb/clean",
                                "/api/recycle/delete",
                                "/api/recycle/clear" -> {
                                    if (rejectDelete)
                                        if (is115) """{"state":false,"errno":100,"error":"密钥错误"}"""
                                        else """{"errno":4}"""
                                    else {
                                        deleted = true
                                        if (is115) """{"state":true}""" else """{"errno":0}"""
                                    }
                                }
                                "/lixianssp/" ->
                                    if (pagedTasks) {
                                        val payload =
                                            wire.decodeRequest(request.body.clone().readUtf8())
                                        assertEquals("task_lists", payload.getString("ac"))
                                        assertEquals("30", payload.getString("page_size"))
                                        val page = payload.getInt("page")
                                        taskPages.add(page)
                                        if (taskError)
                                            """{"state":false,"errno":100,"error":"暂时不可用"}"""
                                        else {
                                            check(page in 1..3) { "Unexpected task page $page" }
                                            val first = (page - 1) * 30 + 1
                                            val count = if (page == 3) 5 else 30
                                            val status =
                                                when (page) {
                                                    1 -> 1
                                                    2 -> -1
                                                    else -> 2
                                                }
                                            wire
                                                .encryptedResponse(
                                                    JSONObject()
                                                        .put("state", true)
                                                        .put("page_count", 3)
                                                        .put(
                                                            "tasks",
                                                            JSONArray(
                                                                (first until first + count).map {
                                                                    JSONObject()
                                                                        .put(
                                                                            "info_hash",
                                                                            "paged-$it",
                                                                        )
                                                                        .put("name", "分页任务 $it")
                                                                        .put("status", status)
                                                                        .put("percentDone", percent)
                                                                        .put("size", 1024)
                                                                }
                                                            ),
                                                        )
                                                )
                                                .toString()
                                        }
                                    } else if (taskError)
                                        """{"state":false,"errno":100,"error":"暂时不可用"}"""
                                    else
                                        """{"state":true,"page_count":1,"tasks":[{"info_hash":"fixture","name":"进度测试任务","status":1,"percentDone":$percent,"size":1024},{"info_hash":"done","name":"已完成离线任务","status":2,"percentDone":100,"size":2048},{"info_hash":"failed","name":"失败离线任务","status":-1,"percentDone":0,"size":4096}]}"""
                                else -> """{"state":true,"data":{}}"""
                            }
                        return MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody(body)
                    }
                }
            server.start()
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.importCookie(
                    if (provider == CloudProvider.CLOUD115) "UID=123_A1; CID=fixture; SEID=fixture"
                    else "BDUSS=fixture"
                )
                app.session.bindAccount(
                    if (provider == CloudProvider.CLOUD115) "115:123" else "123"
                )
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
        }

        override fun close() {
            ins.runOnMainSync {
                app.session.clear()
                app.activateProfile(original)
                app.profiles.remove(profile.id)
            }
            server.shutdown()
        }
    }

    private fun recycleFlow(provider: CloudProvider) {
        Fixture(provider).use { f ->
            ActivityScenario.launch(MainActivity::class.java).use {
                await("我的网盘")
                tabSettings()
                await("回收站管理").click()
                await("回收文件甲.txt")
                assertFullPage()
                screenshot("recycle-list-${provider.id}")
                await("回收文件甲.txt").click()
                await("还原 (1)").click()
                await("还原所选项目？")
                await("取消").click()
                assertFalse(f.restored)
                await("还原 (1)").click()
                await("还原").click()
                awaitGone(By.text("回收文件甲.txt"))
                assertTrue(f.restored)
                await("回收文件乙.txt").click()
                await("彻底删除").click()
                await("彻底删除所选项目？")
                if (provider == CloudProvider.CLOUD115) {
                    val field =
                        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!
                    assertFalse(await("确认删除").parent.isEnabled)
                    field.text = "123456"
                }
                device.wait(Until.findObject(By.text("确认删除").enabled(true)), 5000)!!.click()
                await("回收站为空")
                assertTrue(f.deleted)
                val restore =
                    f.requests.first {
                        it.requestUrl!!.encodedPath in setOf("/rb/revert", "/api/recycle/restore")
                    }
                assertTrue(restore.body.readUtf8().contains("501"))
                screenshot("recycle-${provider.id}")
                returnToSettings()
                if (provider == CloudProvider.BAIDU)
                    assertFalse(device.hasObject(By.text("离线任务列表")))
                await("回收站管理").click()
                await("回收站为空")
                device.pressBack()
                await("主题模式")
            }
        }
    }

    @Test fun baiduRecycleSettingsRestoreAndDelete() = recycleFlow(CloudProvider.BAIDU)

    @Test fun pan115RecycleSettingsRestoreAndDelete() = recycleFlow(CloudProvider.CLOUD115)

    @Test
    fun offlineTaskPagingLoadsThirtyThenOnlyExplicitlyRequestedPages() {
        Fixture(CloudProvider.CLOUD115).use { f ->
            f.pagedTasks = true
            ActivityScenario.launch(MainActivity::class.java).use {
                await("我的网盘")
                tabSettings()
                await("离线任务列表").click()
                await("分页任务 1")
                await("115 网盘 · 已加载 30 个任务")
                assertEquals(listOf(1), f.taskPages.toList())
                f.percent = 50
                await("下载中 · 50% · 1.0 KB")
                assertTrue(f.taskPages.size >= 2)
                assertTrue(f.taskPages.all { page -> page == 1 })
                await("失败").click()
                await("已加载任务中暂无失败任务")
                await("筛选仅针对已加载任务，可继续加载更多")
                screenshot("offline-first-thirty")
                f.taskError = true
                await("加载更多任务").click()
                await("云下载未成功：115：暂时不可用（100）")
                await("115 网盘 · 已加载 30 个任务")
                assertEquals(2, f.taskPages.last())
                f.taskError = false
                await("加载更多任务").click()
                await("115 网盘 · 已加载 60 个任务")
                await("分页任务 31")
                assertEquals(listOf(2, 2), f.taskPages.filter { page -> page == 2 })
                assertFalse(f.taskPages.contains(3))
                await("全部").click()
                await("分页任务 1")
                f.percent = 75
                await("下载中 · 75% · 1.0 KB")
                assertFalse(
                    "Automatic refresh must not fetch unread history",
                    f.taskPages.contains(3),
                )
                await("已完成").click()
                await("已加载任务中暂无已完成任务")
                await("加载更多任务").click()
                await("115 网盘 · 已加载 65 个任务")
                await("分页任务 61")
                assertFalse(device.hasObject(By.text("加载更多任务")))
                screenshot("offline-paging-last")
                await("刷新").click()
                await("115 网盘 · 已加载 30 个任务")
                await("已加载任务中暂无已完成任务")
                assertEquals(1, f.taskPages.last())
                returnToSettings()
            }
        }
    }

    @Test
    fun offlineTaskPageFiltersRefreshRecreationAndReturn() {
        Fixture(CloudProvider.CLOUD115).use { f ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("我的网盘")
                tabSettings()
                await("离线任务列表").click()
                await("进度测试任务")
                await("下载中 · 25% · 1.0 KB")
                assertFullPage()
                await("已完成离线任务")
                await("失败离线任务")
                f.percent = 50
                await("下载中 · 50% · 1.0 KB")
                f.taskError = true
                await("刷新").click()
                await("进度测试任务")
                await("云下载未成功：115：暂时不可用（100）")
                screenshot("offline-error")
                await("下载中 · 50% · 1.0 KB")
                f.taskError = false
                f.percent = 75
                await("刷新").click()
                await("下载中 · 75% · 1.0 KB")
                screenshot("offline-tasks")
                val theme = app.themeMode
                ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
                try {
                    val darkFile = File(app.getExternalFilesDir(null), "offline-tasks-dark.png")
                    val deadline = System.currentTimeMillis() + 5000
                    var dark = false
                    while (!dark && System.currentTimeMillis() < deadline) {
                        Thread.sleep(200)
                        device.takeScreenshot(darkFile)
                        val bitmap = android.graphics.BitmapFactory.decodeFile(darkFile.path)
                        val pixel = bitmap.getPixel(bitmap.width * 4 / 5, bitmap.height / 2)
                        dark = android.graphics.Color.red(pixel) < 100
                        bitmap.recycle()
                    }
                    assertTrue("Offline task page must use the dark theme", dark)
                    screenshot("offline-tasks-dark")
                } finally {
                    ins.runOnMainSync { app.setTheme(theme) }
                }
                await("已完成").click()
                await("已完成离线任务")
                assertFalse(device.hasObject(By.text("进度测试任务")))
                assertFalse(device.hasObject(By.text("失败离线任务")))
                scenario.recreate()
                await("离线任务列表")
                await("已完成离线任务")
                assertFullPage()
                assertFalse(device.hasObject(By.text("进度测试任务")))
                await("失败").click()
                await("失败离线任务")
                assertFalse(device.hasObject(By.text("已完成离线任务")))
                await("进行中").click()
                await("进度测试任务")
                await("全部").click()
                await("已完成离线任务")
                returnToSettings()
                await("离线任务列表").click()
                await("进度测试任务")
                device.pressBack()
                await("主题模式")
            }
        }
    }

    @Test
    fun textContainingMagnetAndShareDoesNotForwardInALoop() {
        val original = app.profile.id
        lateinit var profile: AccountProfile
        ins.runOnMainSync {
            profile = app.profiles.add(CloudProvider.CLOUD115)
            app.activateProfile(profile.id)
            app.session.clear()
        }
        try {
            val magnet = "magnet:?xt=urn:btih:" + "a".repeat(40)
            val intent =
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .setClass(app, CloudDownloadActivity::class.java)
                    .putExtra(Intent.EXTRA_TEXT, "https://115.com/s/abc123\n$magnet")
            ActivityScenario.launch<CloudDownloadActivity>(intent).use {
                await("115 云下载")
                assertEquals(magnet, device.findObject(By.clazz("android.widget.EditText")).text)
                assertFalse(device.hasObject(By.text("打开 115 分享")))
            }
        } finally {
            ins.runOnMainSync {
                app.activateProfile(original)
                app.profiles.remove(profile.id)
            }
        }
    }

    @Test
    fun externalViewTextShareSelectionAndRecreationRouteToCorrectProvider() {
        val original = app.profile.id
        val profiles = mutableListOf<AccountProfile>()
        ins.runOnMainSync {
            for (provider in CloudProvider.entries) {
                val p = app.profiles.add(provider)
                profiles.add(p)
                app.activateProfile(p.id)
                app.session.clear()
            }
        }
        fun view(url: String) =
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .setPackage(app.packageName)
                .addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            val hosts =
                "pan.baidu.com yun.baidu.com 115.com www.115.com 115cdn.com www.115cdn.com 115share.com www.115share.com anxia.com www.anxia.com"
            device.executeShellCommand(
                "pm set-app-links-user-selection --user 0 --package ${app.packageName} true $hosts"
            )
            for (url in
                listOf(
                    "https://pan.baidu.com/s/1cold?pwd=ab12",
                    "https://115cdn.com/s/cold?password=cd34",
                )) {
                val intent = view(url)
                assertEquals(
                    MainActivity::class.java.name,
                    app.packageManager.resolveActivity(intent, 0)?.activityInfo?.name,
                )
                ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                    val provider = ShareLink.parse(url).provider
                    await(if (provider == CloudProvider.CLOUD115) "打开 115 分享" else "打开百度网盘分享")
                    assertEquals(provider, app.profile.provider)
                    scenario.recreate()
                    await(if (provider == CloudProvider.CLOUD115) "打开 115 分享" else "打开百度网盘分享")
                    val other =
                        if (provider == CloudProvider.CLOUD115)
                            "https://yun.baidu.com/s/1warm?pwd=xy12"
                        else "https://www.anxia.com/s/warm?password=xy12"
                    scenario.onActivity {
                        it.startActivity(view(other).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }
                    await(if (provider == CloudProvider.CLOUD115) "打开百度网盘分享" else "打开 115 分享")
                    assertEquals(ShareLink.parse(other).provider, app.profile.provider)
                    scenario.onActivity { it.intent = intent }
                }
            }
            for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)) {
                val value = "复制分享 https://115.com/s/copied?password=ab12"
                val intent =
                    Intent(action)
                        .setType("text/plain")
                        .setClass(app, CloudDownloadActivity::class.java)
                        .putExtra(
                            if (action == Intent.ACTION_SEND) Intent.EXTRA_TEXT
                            else Intent.EXTRA_PROCESS_TEXT,
                            value,
                        )
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ins.targetContext.startActivity(intent)
                await("打开 115 分享")
                assertEquals(CloudProvider.CLOUD115, app.profile.provider)
                assertFalse(device.hasObject(By.text("115 云下载")))
                screenshot("external-share")
                device.pressBack()
            }
        } finally {
            device.pressBack()
            ins.runOnMainSync {
                app.activateProfile(original)
                profiles.forEach { app.profiles.remove(it.id) }
            }
        }
    }
}
