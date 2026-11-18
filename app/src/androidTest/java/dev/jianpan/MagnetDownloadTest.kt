package dev.jianpan

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudDownloadActivity
import java.io.*
import java.net.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MagnetDownloadTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String) =
        device.wait(Until.findObject(By.text(text)), 10000) ?: error("Missing $text")

    private fun confirmEnabled() = device.findObject(By.text("确认下载"))?.parent?.isEnabled == true

    private fun folder(label: String) =
        device.wait(Until.findObject(By.desc("保存目录：$label")), 10000)
            ?: error("Missing destination $label")

    private fun chooseDirectory(path: String) {
        device.wait(Until.findObject(By.descStartsWith("保存目录：")), 10000)!!.click()
        await("选择云下载目录")
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text = path
        await("前往").click()
        device.wait(Until.findObject(By.desc("确认选择目录").enabled(true)), 10000)!!.click()
        device.wait(Until.gone(By.text("选择云下载目录")), 5000)
    }

    private fun eventually(label: String, test: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            if (test()) return
            Thread.sleep(60)
        }
        error(label)
    }

    private inner class Fixture : AutoCloseable {
        val original = app.profile.id
        val userId = (System.nanoTime() and Long.MAX_VALUE).toString()
        lateinit var profile: AccountProfile
        val server = MockWebServer()
        val wire = Cloud115WireFixture()
        val sends = CopyOnWriteArrayList<JSONObject>()
        @Volatile var gate: CountDownLatch? = null
        @Volatile var reject = false
        lateinit var owner: String

        init {
            Configurator.getInstance().waitForIdleTimeout = 200
            val cert =
                HeldCertificate.Builder()
                    .commonName("fixture")
                    .addSubjectAlternativeName("115.com")
                    .build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
                false,
            )
            server.dispatcher =
                object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(r: RecordedRequest): MockResponse {
                        val path = r.requestUrl!!.encodedPath
                        val response =
                            when (path) {
                                "/lixianssp/" -> {
                                    val p = wire.decodeRequest(r.body.readUtf8())
                                    if (p.getString("ac").startsWith("add_task")) {
                                        sends.add(p)
                                        gate?.await(20, TimeUnit.SECONDS)
                                        if (reject)
                                            JSONObject().put("state", false).put("errno", 911)
                                        else wire.encryptedResponse(JSONObject().put("state", true))
                                    } else
                                        JSONObject()
                                            .put("state", true)
                                            .put("tasks", org.json.JSONArray())
                                            .put("page_count", 1)
                                }
                                "/files/uploadinfo" ->
                                    JSONObject().put("state", true).put("user_id", userId)
                                "/" ->
                                    JSONObject()
                                        .put("state", true)
                                        .put("data", JSONObject().put("user_name", "过滤验证"))
                                "/files" ->
                                    JSONObject()
                                        .put("state", true)
                                        .put("cid", r.requestUrl!!.queryParameter("cid") ?: "0")
                                        .put("count", 0)
                                        .put("data", org.json.JSONArray())
                                else -> JSONObject().put("state", true).put("data", JSONObject())
                            }
                        return MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody(response.toString())
                    }
                }
            server.start()
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                app.session.importCookie("UID=fixture; CID=fixture; SEID=fixture")
                app.session.bindAccount("115:$userId")
                owner = app.session.accountId()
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
                val base = "https://115.com:${server.port}"
                app.javaClass.getDeclaredField("http").apply { isAccessible = true }.set(app, http)
                app.javaClass
                    .getDeclaredField("api")
                    .apply { isAccessible = true }
                    .set(
                        app,
                        Pan115Api(
                            http,
                            Pan115Api.Endpoints(base, base, base, base, base, base),
                            cloudCipher = wire::clientCipher,
                        ),
                    )
            }
        }

        fun launch() =
            ActivityScenario.launch<CloudDownloadActivity>(
                Intent(Intent.ACTION_VIEW, Uri.parse(TorrentFixture.magnet))
                    .setClass(app, CloudDownloadActivity::class.java)
            )

        override fun close() {
            gate?.countDown()
            Thread.sleep(250)
            app.cloudSubmissions.state.value
                .filter { it.profile == profile.id }
                .forEach { task ->
                    androidx.work.WorkManager.getInstance(app)
                        .cancelUniqueWork("cloud-submit:${task.id}")
                        .result
                        .get()
                    app.cloudSubmissions.update(task.id, CLOUD_REVIEW)
                    app.cloudSubmissions.remove(task.id)
                }
            ins.runOnMainSync {
                app.activateProfile(original)
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(profile.id)
            }
            app.getSharedPreferences("cloudDownloadDefaults", 0)
                .edit()
                .remove(owner)
                .remove("filter:$owner")
                .commit()
            File(app.cacheDir, "magnet-metadata/${TorrentFixture.hash}.torrent").delete()
            server.shutdown()
        }
    }

    @Test
    fun manualAndExternalDestinationsSyncWhileOpenAndAfterRecreation() {
        Fixture().use { f ->
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                await("我的网盘")
                device.wait(Until.findObject(By.desc("更多操作")), 10000)!!.click()
                await("115 云下载").click()
                folder("/")

                // Browsing a folder and cancelling the picker must keep the current default.
                folder("/").click()
                await("选择云下载目录")
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text =
                    "/66"
                await("前往").click()
                device.wait(Until.findObject(By.desc("确认选择目录").enabled(true)), 10000)!!
                await("取消").click()
                folder("/")
                assertNull(app.cloudDownloadDefaults.get(f.owner))

                chooseDirectory("/77")
                folder("/77")
                assertEquals("/77", CloudDownloadDefaults(app).get(f.owner)?.path)

                f.launch().use { external ->
                    folder("/77")
                    chooseDirectory("/88")
                    folder("/88")
                    external.recreate()
                    folder("/88")
                    device.executeShellCommand("screencap -p /data/local/tmp/v0712-external.png")
                    await("取消").click()
                    eventually("External window must close") {
                        external.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                    }
                }
                // The manual form was already open when the other task changed the default.
                folder("/88")
                main.recreate()
                folder("/88")
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text =
                    TorrentFixture.magnet
                eventually("Manual confirmation must become available after editing") {
                    confirmEnabled()
                }
                await("确认下载").click()
                assertTrue(device.wait(Until.gone(By.text("115 云下载")), 5000))
                eventually("Manual submission must use the synchronized directory") {
                    f.sends.size == 1
                }
                assertEquals("88", f.sends.single().getString("wp_path_id"))
                eventually("Manual submission must finish") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_ACCEPTED
                    }
                }
                device.findObjects(By.text("设置")).maxBy { it.visibleBounds.centerY() }.click()
                scrollTo("默认云下载目录")
                await("/88")
                device.executeShellCommand("screencap -p /data/local/tmp/v0712-settings.png")
                assertEquals(1, f.sends.size)
                assertNull(app.cloudDownloadDefaults.get("another-account"))
            }
        }
    }

    @Test
    fun searchSaveAndExternalDestinationsSyncIncludingRootDirectory() {
        Fixture().use { f ->
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                val closed = java.util.concurrent.atomic.AtomicBoolean(false)
                main.onActivity { activity ->
                    val model =
                        androidx.lifecycle
                            .ViewModelProvider(activity)[dev.jianpan.ui.CloudModel::class.java]
                    activity.setContent {
                        CloudTheme {
                            dev.jianpan.ui.MagnetSaveDialog(model, TorrentFixture.magnet) {
                                closed.set(true)
                            }
                        }
                    }
                }
                folder("/")
                chooseDirectory("/99")
                folder("/99")
                f.launch().use { external ->
                    folder("/99")
                    chooseDirectory("/")
                    folder("/")
                    await("取消").click()
                    eventually("External window must close") {
                        external.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                    }
                }
                folder("/")
                assertEquals("/", CloudDownloadDefaults(app).get(f.owner)?.path)
                device.executeShellCommand("screencap -p /data/local/tmp/v0712-search-save.png")
                await("确认").click()
                eventually("Search save must close") { closed.get() }
                eventually("Search save must submit") { f.sends.size == 1 }
                assertEquals("0", f.sends.single().getString("wp_path_id"))
                eventually("Search submission must finish") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_ACCEPTED
                    }
                }
            }
        }
    }

    @Test
    fun compactSearchSaveAppliesDefaultDestinationAndExactFileFilter() {
        Fixture().use { f ->
            File(app.cacheDir, "magnet-metadata").mkdirs()
            File(app.cacheDir, "magnet-metadata/${TorrentFixture.hash}.torrent")
                .writeBytes(TorrentFixture.torrent)
            app.cloudDownloadDefaults.set(f.owner, "/77", "/磁力下载")
            app.cloudDownloadDefaults.setFilter(
                f.owner,
                MagnetFileFilter(
                    enabled = true,
                    beforeDownload = true,
                    exclude = "sample",
                    types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
                ),
            )
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val closed = java.util.concurrent.atomic.AtomicBoolean(false)
                scenario.onActivity { activity ->
                    val model =
                        androidx.lifecycle
                            .ViewModelProvider(activity)[dev.jianpan.ui.CloudModel::class.java]
                    activity.setContent {
                        CloudTheme {
                            dev.jianpan.ui.MagnetSaveDialog(model, TorrentFixture.magnet) {
                                closed.set(true)
                            }
                        }
                    }
                }
                await("确认")
                assertTrue(device.hasObject(By.desc("保存目录：/磁力下载")))
                assertFalse(device.hasObject(By.clazz("android.widget.EditText")))
                assertFalse(device.hasObject(By.text("文件过滤：已应用设置中的规则")))
                await("确认").click()
                eventually("Compact save must close after queuing") { closed.get() }
                eventually("Filtered save must reach backend") { f.sends.size == 1 }
                assertEquals("add_task_bt", f.sends.single().getString("ac"))
                assertEquals("0,3", f.sends.single().getString("wanted"))
                assertEquals("77", f.sends.single().getString("wp_path_id"))
                eventually("Submission must be accepted") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_ACCEPTED
                    }
                }
            }
        }
    }

    @Test
    fun manualConfirmClosesDialogBeforeServerResponseAndKeepsMainActivityOpen() {
        Fixture().use { f ->
            app.cloudDownloadDefaults.setFilter(f.owner, MagnetFileFilter(enabled = false))
            val gate = CountDownLatch(1)
            f.gate = gate
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("我的网盘")
                device.wait(Until.findObject(By.desc("更多操作")), 10000)!!.click()
                await("115 云下载").click()
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text =
                    TorrentFixture.magnet
                eventually("Manual confirmation must become available") { confirmEnabled() }
                try {
                    await("确认下载").click()
                    assertTrue(device.wait(Until.gone(By.text("115 云下载")), 5000))
                    await("我的网盘")
                    assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, scenario.state)
                    eventually("Manual task must reach 115") { f.sends.size == 1 }
                    assertEquals("add_task_url", f.sends.single().getString("ac"))
                    assertTrue(
                        app.cloudSubmissions.state.value.any {
                            it.owner == f.owner && it.status == CLOUD_SENDING
                        }
                    )
                } finally {
                    gate.countDown()
                }
                eventually("Manual task acceptance must remain in the submission history") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_ACCEPTED
                    }
                }
            }
        }
    }

    @Test
    fun externalConfirmClosesBeforeServerResponseAndBackgroundSelectionIsExact() {
        Fixture().use { f ->
            File(app.cacheDir, "magnet-metadata").mkdirs()
            File(app.cacheDir, "magnet-metadata/${TorrentFixture.hash}.torrent")
                .writeBytes(TorrentFixture.torrent)
            app.cloudDownloadDefaults.setFilter(
                f.owner,
                MagnetFileFilter(
                    enabled = true,
                    beforeDownload = true,
                    exclude = "sample",
                    types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
                ),
            )
            f.gate = CountDownLatch(1)
            f.launch().use { scenario ->
                await("确认下载")
                eventually("Filtered confirmation must become available") {
                    confirmEnabled()
                }
                device.executeShellCommand("screencap -p /data/local/tmp/v076-cloud-filter.png")
                await("确认下载").click()
                eventually("External task must finish while network remains blocked") {
                    scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                }
                eventually("Worker must submit after window closes") { f.sends.size == 1 }
                assertEquals("add_task_bt", f.sends.single().getString("ac"))
                assertEquals("0,3", f.sends.single().getString("wanted"))
                assertEquals(TorrentFixture.hash, f.sends.single().getString("info_hash"))
                assertTrue(
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_SENDING
                    }
                )
                f.gate!!.countDown()
                eventually("Acceptance must remain visible in persistent task history") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == f.owner && it.status == CLOUD_ACCEPTED
                    }
                }
                assertEquals(
                    CLOUD_ACCEPTED,
                    CloudSubmissionStore(app).state.value.last { it.owner == f.owner }.status,
                )
            }
        }
    }

    @Test
    fun externalCancelSubmitsNothingAndFailedTaskCanBeExplicitlyRetried() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                await("取消").click()
                eventually("Cancel must finish") {
                    scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                }
            }
            assertTrue(f.sends.isEmpty())
            f.reject = true
            val task = runBlocking {
                CloudSubmissionWorker.enqueue(
                    app,
                    CloudSubmission(
                        profile = f.profile.id,
                        owner = f.owner,
                        magnet = TorrentFixture.magnet,
                        destination = "/",
                        label = "失败重试",
                    ),
                )
            }
            eventually("Rejection must retain a retryable record") {
                app.cloudSubmissions.get(task.id)?.status == CLOUD_REVIEW
            }
            assertEquals(1, f.sends.size)
            f.reject = false
            runBlocking { CloudSubmissionWorker.retry(app, task) }
            eventually("Explicit retry must succeed") {
                app.cloudSubmissions.get(task.id)?.status == CLOUD_ACCEPTED
            }
            assertEquals(2, f.sends.size)
            assertTrue(app.session.loggedIn())
        }
    }

    @Test
    fun metadataOnlyNativeSessionReadsLocalPeerWithoutPayloadDownload() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val error = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val metadataRequests = AtomicInteger()
        val payloadRequests = AtomicInteger()
        val peer = Thread {
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 10000
                    val input = DataInputStream(socket.getInputStream())
                    val output = DataOutputStream(socket.getOutputStream())
                    val handshake = ByteArray(68)
                    input.readFully(handshake)
                    val response = handshake.copyOf()
                    response[25] = 0x10
                    "-UT0001-123456789012".toByteArray().copyInto(response, 48)
                    output.write(response)
                    output.flush()
                    fun send(body: ByteArray) {
                        output.writeInt(body.size)
                        output.write(body)
                        output.flush()
                    }
                    send(
                        byteArrayOf(20, 0) +
                            TorrentFixture.encode(
                                mapOf(
                                    "m" to mapOf("ut_metadata" to 1),
                                    "metadata_size" to TorrentFixture.info.size,
                                )
                            )
                    )
                    while (true) {
                        val n =
                            try {
                                input.readInt()
                            } catch (e: EOFException) {
                                break
                            }
                        if (n == 0) continue
                        require(n in 1..100000)
                        val body = ByteArray(n)
                        input.readFully(body)
                        if (body[0].toInt() == 6) payloadRequests.incrementAndGet()
                        if (body[0].toInt() == 20 && body.size > 2 && body[1].toInt() == 1) {
                            metadataRequests.incrementAndGet()
                            // Libtorrent announces its incoming extension ID in the extended
                            // handshake.
                            val h = lastHandshake
                            val match = Regex("11:ut_metadatai([0-9]+)e").find(h)
                            val incomingId = match?.groupValues?.get(1)?.toInt() ?: 1
                            send(
                                byteArrayOf(20, incomingId.toByte()) +
                                    TorrentFixture.encode(
                                        mapOf(
                                            "msg_type" to 1,
                                            "piece" to 0,
                                            "total_size" to TorrentFixture.info.size,
                                        )
                                    ) +
                                    TorrentFixture.info
                            )
                        }
                        if (body[0].toInt() == 20 && body[1].toInt() == 0)
                            lastHandshake =
                                String(body.copyOfRange(2, body.size), Charsets.ISO_8859_1)
                    }
                }
            } catch (e: Throwable) {
                if (!server.isClosed) error.set(e)
            }
        }
        val cache = File(app.cacheDir, "native-metadata-test-${System.nanoTime()}")
        try {
            peer.start()
            val result =
                MagnetMetadataResolver(cache)
                    .resolve(TorrentFixture.magnet + "&x.pe=127.0.0.1:${server.localPort}")
            assertEquals(TorrentFixture.hash, result.hash)
            assertEquals(listOf(0, 1, 2, 3, 4), result.files.map { it.index })
            assertTrue(metadataRequests.get() > 0)
            assertEquals(0, payloadRequests.get())
            assertFalse(cache.walkTopDown().any { it.isFile && it.extension != "torrent" })
        } finally {
            server.close()
            peer.join(1500)
            cache.deleteRecursively()
        }
        error.get()?.let { throw AssertionError("Local peer failed", it) }
    }

    private fun scrollTo(text: String): UiObject2 {
        repeat(24) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                device.findObject(By.text(text))?.let {
                    val bounds = it.visibleBounds
                    val view =
                        device.findObjects(By.pkg(app.packageName).scrollable(true)).maxByOrNull {
                            area ->
                            area.visibleBounds.height()
                        }
                    if (
                        bounds.height() > 35 &&
                            (view == null || bounds.bottom < view.visibleBounds.bottom - 24)
                    )
                        return it
                }
                val area =
                    device.findObject(By.text("115 云下载"))?.parent?.findObject(By.scrollable(true))
                        ?: device
                            .findObjects(By.pkg(app.packageName).scrollable(true))
                            .maxByOrNull { it.visibleBounds.height() }
                        ?: error("No scroll area for $text")
                val b = area.visibleBounds
                val start = if (it < 12) b.bottom - 40 else b.top + 40
                device.executeShellCommand(
                    "input swipe ${b.centerX()} $start ${b.centerX()} ${b.centerY()} 350"
                )
                device.waitForIdle()
                Thread.sleep(300)
            } catch (_: StaleObjectException) {
                device.waitForIdle()
            }
        }
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "filter-missing.xml"))
        return await(text)
    }

    private fun editRegex(value: String) {
        scrollTo("文件名正则")
        val selector = By.clazz("android.widget.EditText").hasDescendant(By.text("文件名正则"))
        eventually("Regex input must accept text") {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                device.findObject(selector)?.click() ?: return@eventually false
                device.waitForIdle()
                device.findObject(selector)?.text = value
                device.waitForIdle()
                device.findObject(selector)?.text == value
            } catch (_: StaleObjectException) {
                false
            }
        }
        device.pressBack()
    }

    @Test
    fun filterSettingsValidatePersistAndApplyToExternalDownloads() {
        val theme = app.themeMode
        val night = device.executeShellCommand("cmd uimode night").substringAfter(":").trim()
        Fixture().use { f ->
            File(app.cacheDir, "magnet-metadata").mkdirs()
            File(app.cacheDir, "magnet-metadata/${TorrentFixture.hash}.torrent")
                .writeBytes(TorrentFixture.torrent)
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    await("我的网盘")
                    device.findObjects(By.text("设置")).maxBy { it.visibleBounds.centerY() }.click()
                    scrollTo("磁力文件过滤").click()
                    scrollTo("启用文件过滤").click()
                    scrollTo("过滤时机：离线完成后整理").click()
                    await("下载前精确过滤").click()
                    editRegex("[")
                    scrollTo("正则表达式无效；不支持回溯引用或前后查找")
                    scrollTo("保存过滤设置")
                    eventually("Invalid settings must not be saved") {
                        !await("保存过滤设置").parent.isEnabled
                    }
                    assertFalse(app.cloudDownloadDefaults.filter(f.owner).enabled)
                    editRegex("Episode")
                    scrollTo("文件类型：全部").click()
                    await("视频").click()
                    await("字幕").click()
                    device.pressBack()
                    scenario.recreate()
                    scrollTo("文件类型：视频、字幕")
                    for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                        scenario.onActivity { app.setTheme(mode) }
                        scrollTo("自定义扩展名")
                        device.waitForIdle()
                        Thread.sleep(400)
                        device.executeShellCommand(
                            "screencap -p /data/local/tmp/v077-settings-filter-${mode.name}.png"
                        )
                    }
                    scrollTo("保存过滤设置").click()
                    eventually("Settings must be saved for this account") {
                        app.cloudDownloadDefaults.filter(f.owner).types ==
                            setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE)
                    }
                    assertEquals("Episode", app.cloudDownloadDefaults.filter(f.owner).regex)
                    assertEquals(
                        MagnetFileFilter(),
                        app.cloudDownloadDefaults.filter("other-owner"),
                    )
                    scrollTo("磁力文件过滤")
                    device.executeShellCommand(
                        "screencap -p /data/local/tmp/v077-settings-saved.png"
                    )
                    assertFalse(device.hasObject(By.text("保存过滤设置")))
                    scrollTo("默认后台播放").click()
                    lateinit var model: dev.jianpan.ui.CloudModel
                    scenario.onActivity {
                        model =
                            androidx.lifecycle
                                .ViewModelProvider(it)[dev.jianpan.ui.CloudModel::class.java]
                    }
                    val background = model.autoBackground
                    scenario.recreate()
                    assertEquals(background, model.autoBackground)
                    val removed = setOf("默认播放器", "播放记录", "外部磁力链接", "缓存范围", "登录状态", "播放手势", "关于")
                    scrollTo("搜索历史")
                    assertFalse(
                        device
                            .findObjects(By.pkg(app.packageName).clazz("android.widget.TextView"))
                            .any { it.text in removed }
                    )
                    device.executeShellCommand(
                        "screencap -p /data/local/tmp/v077-settings-bottom.png"
                    )
                }
                f.launch().use { scenario ->
                    await("115 云下载")
                    eventually("Stored filters must enable the exact preview") { confirmEnabled() }
                    scrollTo("文件过滤：下载前精确过滤")
                    assertFalse(device.hasObject(By.text("启用文件过滤")))
                    assertFalse(device.hasObject(By.text("保存过滤设置")))
                    assertFalse(device.hasObject(By.text("文件名正则")))
                    scrollTo("保留 2 / 4 个文件 · 1.1 KB")
                    for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                        scenario.onActivity {
                            app.setTheme(
                                if (mode == ThemeMode.LIGHT) ThemeMode.DARK else ThemeMode.LIGHT
                            )
                        }
                        device.executeShellCommand(
                            "cmd uimode night ${if (mode == ThemeMode.DARK) "yes" else "no"}"
                        )
                        eventually("System appearance must reach the external window") {
                            (app.resources.configuration.uiMode and
                                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                                android.content.res.Configuration.UI_MODE_NIGHT_YES) ==
                                (mode == ThemeMode.DARK)
                        }
                        await("115 云下载")
                        scrollTo("保留 2 / 4 个文件 · 1.1 KB")
                        device.waitForIdle()
                        Thread.sleep(400)
                        val title = await("115 云下载").visibleBounds
                        val shot = ins.uiAutomation.takeScreenshot()
                        try {
                            assertEquals(
                                android.graphics.Color.parseColor(
                                    if (mode == ThemeMode.DARK) "#1A1E26" else "#FFFFFF"
                                ),
                                shot.getPixel(shot.width / 2, title.top - 12),
                            )
                        } finally {
                            shot.recycle()
                        }
                        device.executeShellCommand(
                            "screencap -p /data/local/tmp/v077-download-${mode.name}.png"
                        )
                    }
                    scenario.recreate()
                    eventually("Recreated dialog must still apply saved settings") {
                        confirmEnabled()
                    }
                    await("确认下载").click()
                    eventually("External task must close") {
                        scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED
                    }
                    eventually("Saved filters must reach the backend") { f.sends.size == 1 }
                    assertEquals("0,3", f.sends.single().getString("wanted"))
                    eventually("Submission must finish") {
                        app.cloudSubmissions.state.value.any {
                            it.owner == f.owner && it.status == CLOUD_ACCEPTED
                        }
                    }
                }
            } finally {
                ins.runOnMainSync { app.setTheme(theme) }
                device.executeShellCommand("cmd uimode night $night")
            }
        }
    }

    @Test
    fun queuedSubmissionCannotUseAnotherAccount() {
        Fixture().use { f ->
            val task =
                app.cloudSubmissions.add(
                    CloudSubmission(
                        profile = f.profile.id,
                        owner = f.owner,
                        magnet = TorrentFixture.magnet,
                        destination = "/",
                        label = "账号隔离验证",
                    )
                )
            ins.runOnMainSync { app.activateProfile(f.original) }
            try {
                val work =
                    androidx.work
                        .OneTimeWorkRequestBuilder<CloudSubmissionWorker>()
                        .setInputData(androidx.work.workDataOf("id" to task.id))
                        .build()
                androidx.work.WorkManager.getInstance(app).enqueue(work).result.get()
                eventually("Wrong account must block queued submission") {
                    app.cloudSubmissions.get(task.id)?.status == CLOUD_BLOCKED
                }
                assertTrue(f.sends.isEmpty())
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { CloudSubmissionWorker.retry(app, task) }
                }
                ins.runOnMainSync { app.activateProfile(f.profile.id) }
                runBlocking { CloudSubmissionWorker.retry(app, task) }
                eventually("Original account can explicitly resume submission") {
                    app.cloudSubmissions.get(task.id)?.status == CLOUD_ACCEPTED
                }
                assertEquals(1, f.sends.size)
            } finally {
                app.cloudSubmissions.remove(task.id)
            }
        }
    }

    @Test
    fun interruptedSubmissionAndFilterDefaultsSurviveProcessRestart() {
        val marker = app.getSharedPreferences("cloud_restart_test", 0)
        val phase = InstrumentationRegistry.getArguments().getString("cloudRestartPhase")
        if (phase != "read") {
            val original = app.profile.id
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                app.session.bindAccount("cloud-restart-owner")
            }
            val owner = app.session.accountId()
            val filter =
                MagnetFileFilter(
                    enabled = true,
                    beforeDownload = true,
                    exclude = "sample",
                    regex = "Episode",
                    min = "0",
                    types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
                )
            app.cloudDownloadDefaults.setFilter(owner, filter)
            app.cloudDownloadDefaults.set(owner, "/77", "/重启后的默认目录")
            val task =
                app.cloudSubmissions.add(
                    CloudSubmission(
                        profile = profile.id,
                        owner = owner,
                        magnet = TorrentFixture.magnet,
                        destination = "/77",
                        label = "重启验证",
                        indices = listOf(0, 3),
                        status = CLOUD_SENDING,
                    )
                )
            marker
                .edit()
                .putString("original", original)
                .putString("profile", profile.id)
                .putString("owner", owner)
                .putString("task", task.id)
                .putInt("pid", android.os.Process.myPid())
                .commit()
            if (phase == "write") return
        }
        val id = marker.getString("profile", null)!!
        val owner = marker.getString("owner", null)!!
        val task = app.cloudSubmissions.get(marker.getString("task", null)!!)!!
        try {
            if (phase == "read")
                assertNotEquals(marker.getInt("pid", -1), android.os.Process.myPid())
            assertEquals(listOf(0, 3), task.indices)
            assertEquals(CLOUD_SENDING, task.status)
            val filter = app.cloudDownloadDefaults.filter(owner)
            assertEquals(
                CloudDestination("/77", "/重启后的默认目录"),
                app.cloudDownloadDefaults.get(owner),
            )
            assertTrue(filter.enabled)
            assertEquals("Episode", filter.regex)
            assertEquals(setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE), filter.types)
            // Rescheduling a started task may only flag uncertainty, never transmit it again.
            val work =
                androidx.work
                    .OneTimeWorkRequestBuilder<CloudSubmissionWorker>()
                    .setInputData(androidx.work.workDataOf("id" to task.id))
                    .build()
            androidx.work.WorkManager.getInstance(app).enqueue(work).result.get()
            eventually("Interrupted task must require review") {
                app.cloudSubmissions.get(task.id)?.status == CLOUD_REVIEW
            }
        } finally {
            app.cloudSubmissions.update(task.id, CLOUD_REVIEW)
            app.cloudSubmissions.remove(task.id)
            val profile = app.profiles.entries.first { it.id == id }
            ins.runOnMainSync {
                app.activateProfile(marker.getString("original", null)!!)
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(id)
            }
            app.getSharedPreferences("cloudDownloadDefaults", 0)
                .edit()
                .remove(owner)
                .remove("filter:$owner")
                .commit()
            marker.edit().clear().commit()
        }
    }

    @Volatile private var lastHandshake = ""
}
