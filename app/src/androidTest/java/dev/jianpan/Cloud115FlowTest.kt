package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudDownloadActivity
import java.io.File
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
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
class Cloud115FlowTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String): UiObject2 =
        device.wait(Until.findObject(By.text(text)), 20000)
            ?: run {
                val dump = File(app.getExternalFilesDir(null), "115-flow-failure.xml")
                device.dumpWindowHierarchy(dump)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "115-flow-failure.png"))
                error("未显示 $text: ${dump.readText()}")
            }

    private fun eventually(label: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < until) {
            if (condition()) return
            Thread.sleep(80)
        }
        error(label)
    }

    private fun assertCopiedMagnet(hash: String) {
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        eventually("磁力链接应写入剪贴板") {
            clipboard.primaryClip?.getItemAt(0)?.text?.contains(hash) == true
        }
        if (android.os.Build.VERSION.SDK_INT >= 33)
            assertFalse(device.hasObject(By.pkg(app.packageName).text("已复制磁力链接")))
    }

    @Test
    fun switchingMagnetSitesRestoresThePreviousResultsWithoutAnotherRequest() {
        val originalProfile = app.profile.id
        val originalSearch = app.magnetSearch
        lateinit var profile: AccountProfile
        val searchField = app.javaClass.getDeclaredField("magnetSearch").apply { isAccessible = true }
        val btsowMagnet = "a".repeat(40)
        val nyaaMagnet = "magnet:?xt=urn:btih:${"b".repeat(40)}"
        MockWebServer().use { server ->
            val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
            val tls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
            server.useHttps(
                HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(),
                false,
            )
            server.enqueue(MockResponse().setBody(
                """{"code":200,"data":[{"hash":"$btsowMagnet","name":"Ubuntu BTSOW 测试结果"}]}"""
            ))
            server.enqueue(MockResponse().setBody(
                """<table class="torrent-list"><tbody><tr><td></td>
                    <td><a title="Ubuntu Nyaa 测试结果" href="/view/1">Ubuntu</a></td>
                    <td><a href="$nyaaMagnet">magnet</a></td><td>1 GiB</td><td></td>
                    <td>2</td><td>1</td><td>3</td></tr></tbody></table>""".trimIndent()
            ))
            val base = server.url("/").toString()
            val repository = MagnetSearchRepository(
                mapOf(MagnetSource.BTSOW to listOf(base), MagnetSource.NYAA to listOf(base)),
                OkHttpClient.Builder().sslSocketFactory(tls.sslSocketFactory(), tls.trustManager).build(),
            )
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                searchField.set(app, repository)
            }
            try {
                ActivityScenario.launch(MainActivity::class.java).use {
                    await("资源搜索").click()
                    await("磁力").click()
                    device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text = "Ubuntu"
                    device.wait(Until.findObject(By.desc("搜索磁力")), 5000)!!.click()
                    await("Ubuntu BTSOW 测试结果")
                    await("磁力").click()
                    await("Nyaa").click()
                    await("Ubuntu Nyaa 测试结果")
                    await("磁力").click()
                    await("BTSOW").click()
                    await("Ubuntu BTSOW 测试结果").longClick()
                    assertCopiedMagnet(btsowMagnet)
                    assertEquals(2, server.requestCount)
                }
            } finally {
                ins.runOnMainSync {
                    searchField.set(app, originalSearch)
                    app.activateProfile(originalProfile)
                    app.profiles.remove(profile.id)
                }
            }
        }
    }

    @Test
    fun ckOnlyUiAndEncryptedSessionStayOn115Domains() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        ActivityScenario.launch(MainActivity::class.java).use {
            await("使用 CK 登录 115").click()
            await("使用 CK 登录 115")
            assertFalse(device.hasObject(By.text("账号密码登录")))
            device.pressBack()
        }
        val marker = "fixture-cid-115"
        try {
            app.session.importCookie(
                "UID=123_A1_fixture; CID=$marker; SEID=fixture-session; KID=fixture-kid"
            )
            app.session.bindAccount("115:123")
            val reloaded =
                SessionStore(ins.targetContext, app.profile.provider, app.profile.sessionStorage)
            assertTrue(reloaded.loggedIn())
            assertEquals(app.session.accountId(), reloaded.accountId())
            assertEquals(
                4,
                reloaded
                    .loadForRequest(
                        HttpUrl.Builder().scheme("https").host("webapi.115.com").build()
                    )
                    .size,
            )
            listOf(
                    "https://pan.baidu.com/",
                    "https://cdn.115cdn.com/",
                    "https://115.com.evil.org/",
                    "http://115.com/",
                )
                .forEach { url ->
                    assertTrue(reloaded.loadForRequest(url.toHttpUrl()).isEmpty())
                }
            val prefsFile =
                File(
                    ins.targetContext.applicationInfo.dataDir,
                    "shared_prefs/${app.profile.sessionStorage}.xml",
                )
            assertFalse(prefsFile.readText().contains(marker))
        } finally {
            app.session.clear()
        }
    }

    @Test
    fun hdrModeCanBeSelectedAndPersists() {
        Configurator.getInstance().waitForIdleTimeout = 200
        app.ensureProvider(CloudProvider.CLOUD115)
        val prefs = app.getSharedPreferences("settings", 0)
        val saved = prefs.getString("hdrMode", null)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                await("设置").parent.click()
                val list =
                    device.wait(Until.findObject(By.scrollable(true)), 5000) ?: error("设置列表未就绪")
                for (attempt in 0..5) {
                    val row = device.findObject(By.text("HDR / 杜比视界"))
                    if (row != null && row.visibleCenter.y < list.visibleBounds.centerY()) break
                    list.scroll(Direction.DOWN, .35f)
                }
                await("HDR / 杜比视界").click()
                await("系统 SDR 映射").click()
                assertEquals("SDR", prefs.getString("hdrMode", null))
                await("已设置系统 SDR 映射，请重新打开视频")
                await("系统 SDR 映射")
            }
        } finally {
            prefs
                .edit()
                .apply { if (saved == null) remove("hdrMode") else putString("hdrMode", saved) }
                .commit()
        }
    }

    @Test
    fun browsePreviewDownloadUploadAndCloudTasksThroughHttps() {
        app.ensureProvider(CloudProvider.CLOUD115)
        Configurator.getInstance().waitForIdleTimeout = 300
        val oldApi = app.api
        val oldHttp = app.http
        val oldSearch = app.magnetSearch
        app.getSharedPreferences("cloudDownloadDefaults", 0).edit().clear().commit()
        val names =
            listOf(
                "webapi.115.com",
                "proapi.115.com",
                "115.com",
                "my.115.com",
                "uplb.115.com",
                "clouddownload.115.com",
                "cdn.115cdn.com",
                "fixture115.oss-cn-shenzhen.aliyuncs.com",
                "example.org",
                "btsow.live",
                "clm10.xyz",
                "nyaa.si",
            )
        val cert =
            HeldCertificate.Builder()
                .commonName("115-test")
                .apply { names.forEach { addSubjectAlternativeName(it) } }
                .build()
        val server = MockWebServer()
        server.useHttps(
            HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(),
            false,
        )
        val uploaded = AtomicBoolean(false)
        val partRequests = AtomicInteger()
        val cloudAdds = AtomicInteger()
        val cloudWire = Cloud115WireFixture()
        val rejectCloud = AtomicBoolean(false)
        val cloudRejections = AtomicInteger()
        val searchRequests = AtomicInteger()
        val leakedCookie = AtomicBoolean(false)
        val authenticatedMediaRequests = AtomicInteger()
        val text = "115 HTTPS 文本预览".toByteArray()
        val sha = Cipher115.digest("SHA-1", text)
        val multipartBytes = ByteArray(10 * 1024 * 1024 + 1) { it.toByte() }
        val multipartSha = Cipher115.digest("SHA-1", multipartBytes)
        val video = ins.context.assets.open("landscape.mp4").use { it.readBytes() }
        val videoNode =
            JSONObject()
                .put("fid", "12")
                .put("cid", "0")
                .put("n", "sample.mp4")
                .put("s", video.size)
                .put("pc", "pick12")
        fun file(id: String, name: String) =
            JSONObject()
                .put("fid", id)
                .put("cid", "0")
                .put("n", name)
                .put("s", text.size)
                .put("pc", "pick$id")
                .put("sha", sha)
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(r: RecordedRequest): MockResponse {
                    val host =
                        (r.getHeader("Host") ?: r.getHeader(":authority"))?.substringBefore(':')
                            ?: r.requestUrl!!.host
                    val path = r.requestUrl!!.encodedPath
                    val response: Any =
                        when {
                            host == "btsow.live" -> {
                                searchRequests.incrementAndGet()
                                if (r.getHeader("Cookie") != null) leakedCookie.set(true)
                                assertEquals("POST", r.method)
                                return MockResponse()
                                    .setHeader("Content-Type", "application/json")
                                    .setBody(
                                        JSONObject()
                                            .put("code", 200)
                                            .put(
                                                "data",
                                                JSONArray(
                                                    (0..29).map { index ->
                                                        JSONObject()
                                                            .put(
                                                                "hash",
                                                                if (index == 0)
                                                                    "0123456789abcdef0123456789abcdef01234567"
                                                                else
                                                                    index
                                                                        .toString(16)
                                                                        .padStart(40, '0'),
                                                            )
                                                            .put(
                                                                "name",
                                                                if (index == 0) "Ubuntu Linux 测试镜像"
                                                                else "Ubuntu Linux 测试镜像 $index",
                                                            )
                                                            .put("size", 1048576)
                                                            .put("lastUpdateTime", 1700000000)
                                                    }
                                                ),
                                            )
                                            .toString()
                                    )
                            }
                            host == "fixture115.oss-cn-shenzhen.aliyuncs.com" -> {
                                if (r.getHeader("Cookie") != null) leakedCookie.set(true)
                                if (
                                    r.getHeader("Authorization")?.startsWith("OSS fixture:") != true
                                )
                                    return MockResponse().setResponseCode(403)
                                when {
                                    r.requestUrl!!.queryParameterNames.contains("uploads") ->
                                        return MockResponse()
                                            .setBody(
                                                "<InitiateMultipartUploadResult><UploadId>fixture-upload</UploadId></InitiateMultipartUploadResult>"
                                            )
                                    r.method == "GET" ->
                                        return MockResponse()
                                            .setBody(
                                                "<ListPartsResult><IsTruncated>false</IsTruncated>" +
                                                    if (partRequests.get() == 0)
                                                        "</ListPartsResult>"
                                                    else
                                                        "<Part><PartNumber>1</PartNumber><ETag>\"fixture-etag\"</ETag><Size>${multipartBytes.size}</Size></Part></ListPartsResult>"
                                            )
                                    r.method == "PUT" -> {
                                        assertArrayEquals(multipartBytes, r.body.readByteArray())
                                        partRequests.incrementAndGet()
                                        return MockResponse().setHeader("ETag", "\"fixture-etag\"")
                                    }
                                    else -> {
                                        uploaded.set(true)
                                        JSONObject().put("state", true)
                                    }
                                }
                            }
                            path == "/video.mp4" -> {
                                if (!r.getHeader("Cookie").orEmpty().contains("SEID=fixture-seid"))
                                    return MockResponse().setResponseCode(403)
                                authenticatedMediaRequests.incrementAndGet()
                                assertEquals(Pan115Api.UA, r.getHeader("User-Agent"))
                                val range = r.getHeader("Range")
                                val start =
                                    range
                                        ?.substringAfter("bytes=")
                                        ?.substringBefore('-')
                                        ?.toIntOrNull() ?: 0
                                val end =
                                    range
                                        ?.substringAfter('-')
                                        ?.toIntOrNull()
                                        ?.coerceAtMost(video.lastIndex) ?: video.lastIndex
                                return MockResponse()
                                    .setResponseCode(if (range == null) 200 else 206)
                                    .setHeader("Content-Type", "video/mp4")
                                    .apply {
                                        if (range != null)
                                            setHeader(
                                                "Content-Range",
                                                "bytes $start-$end/${video.size}",
                                            )
                                    }
                                    .setBody(Buffer().write(video.copyOfRange(start, end + 1)))
                            }
                            path == "/content.txt" -> {
                                if (!r.getHeader("Cookie").orEmpty().contains("SEID=fixture-seid"))
                                    return MockResponse().setResponseCode(403)
                                authenticatedMediaRequests.incrementAndGet()
                                assertEquals(Pan115Api.UA, r.getHeader("User-Agent"))
                                val range = r.getHeader("Range")
                                val start =
                                    range
                                        ?.substringAfter("bytes=")
                                        ?.substringBefore('-')
                                        ?.toIntOrNull() ?: 0
                                val end =
                                    range
                                        ?.substringAfter('-')
                                        ?.toIntOrNull()
                                        ?.coerceAtMost(text.lastIndex) ?: text.lastIndex
                                return MockResponse()
                                    .setResponseCode(if (range == null) 200 else 206)
                                    .setHeader("Content-Type", "text/plain")
                                    .apply {
                                        if (range != null)
                                            setHeader(
                                                "Content-Range",
                                                "bytes $start-$end/${text.size}",
                                            )
                                    }
                                    .setBody(Buffer().write(text.copyOfRange(start, end + 1)))
                            }
                            path == "/redirect.mp4" ->
                                return MockResponse()
                                    .setResponseCode(302)
                                    .setHeader(
                                        "Location",
                                        "https://example.org:${server.port}/unrelated",
                                    )
                            path == "/unrelated" -> {
                                if (r.getHeader("Cookie") != null) leakedCookie.set(true)
                                return MockResponse().setBody("ok")
                            }
                            path == "/files/uploadinfo" ->
                                JSONObject()
                                    .put("state", true)
                                    .put("user_id", "123")
                                    .put("userkey", "fixture-key")
                            host == "my.115.com" ->
                                JSONObject()
                                    .put("state", true)
                                    .put("data", JSONObject().put("user_name", "115 测试账号"))
                            path == "/android/user/space_info" ->
                                JSONObject()
                                    .put("state", true)
                                    .put(
                                        "data",
                                        JSONObject()
                                            .put("all_total", JSONObject().put("size", 100000))
                                            .put("all_use", JSONObject().put("size", 100)),
                                    )
                            path == "/files" ->
                                JSONObject()
                                    .put("state", true)
                                    .put("cid", r.requestUrl!!.queryParameter("cid") ?: "0")
                                    .put(
                                        "count",
                                        if (r.requestUrl!!.queryParameter("cid") == "77") 0
                                        else if (uploaded.get()) 4 else 3,
                                    )
                                    .put(
                                        "data",
                                        JSONArray()
                                            .put(
                                                JSONObject()
                                                    .put("cid", "77")
                                                    .put("pid", "0")
                                                    .put("n", "磁力下载")
                                            )
                                            .put(file("10", "readme.txt"))
                                            .put(videoNode)
                                            .apply {
                                                if (uploaded.get()) put(
                                                    file("11", "upload.txt")
                                                        .put("s", multipartBytes.size)
                                                        .put("sha", multipartSha)
                                                )
                                                if (r.requestUrl!!.queryParameter("cid") == "77") {
                                                    while (length() > 0) remove(0)
                                                }
                                            },
                                    )
                            path == "/app/chrome/downurl" ->
                                JSONObject()
                                    .put("state", true)
                                    .put(
                                        "data",
                                        JSONObject()
                                            .put(
                                                "10",
                                                JSONObject()
                                                    .put(
                                                        "url",
                                                        JSONObject()
                                                            .put(
                                                                "url",
                                                                "https://cdn.115cdn.com:${server.port}/content.txt",
                                                            ),
                                                    ),
                                            )
                                            .put(
                                                "12",
                                                JSONObject()
                                                    .put(
                                                        "url",
                                                        JSONObject()
                                                            .put(
                                                                "url",
                                                                "https://cdn.115cdn.com:${server.port}/video.mp4",
                                                            ),
                                                    ),
                                            ),
                                    )
                            path == "/4.0/initupload.php" ->
                                JSONObject()
                                    .put("state", true)
                                    .put("status", 1)
                                    .put("bucket", "fixture115")
                                    .put("object", "fixture-object")
                                    .put("pickcode", "fixture-pick")
                                    .put(
                                        "callback",
                                        JSONObject()
                                            .put("callback", "{}")
                                            .put("callback_var", "{}"),
                                    )
                            path == "/3.0/resumeupload.php" ->
                                JSONObject()
                                    .put("state", true)
                                    .put(
                                        "callback",
                                        JSONObject()
                                            .put("callback", "{}")
                                            .put("callback_var", "{}"),
                                    )
                            path == "/3.0/gettoken.php" ->
                                JSONObject()
                                    .put("AccessKeyId", "fixture")
                                    .put("AccessKeySecret", "fixture-secret")
                                    .put("SecurityToken", "fixture-token")
                                    .put(
                                        "endpoint",
                                        "https://oss-cn-shenzhen.aliyuncs.com:${server.port}",
                                    )
                            host == "115.com" ->
                                return MockResponse()
                                    .setHeader("Content-Type", "text/html")
                                    .setBody("<html>web cookie login required</html>")
                            host == "clouddownload.115.com" && r.method == "POST" -> {
                                assertEquals("/lixianssp/", path)
                                assertEquals(Pan115Api.CLOUD_UA, r.getHeader("User-Agent"))
                                assertTrue(
                                    r.getHeader("Cookie").orEmpty().contains("SEID=fixture-seid")
                                )
                                val body = cloudWire.decodeRequest(r.body.readUtf8())
                                if (body.getString("ac") == "add_task_url") {
                                    if (rejectCloud.get()) {
                                        cloudRejections.incrementAndGet()
                                        return MockResponse()
                                            .setHeader("Content-Type", "text/html")
                                            .setBody(
                                                "<html>cloud login or verification required</html>"
                                            )
                                    }
                                    if (cloudAdds.get() < 2)
                                        assertEquals("77", body.getString("wp_path_id"))
                                    cloudAdds.incrementAndGet()
                                    cloudWire.encryptedResponse(
                                        JSONObject()
                                            .put("state", true)
                                            .put("info_hash", "accepted-fixture")
                                    )
                                } else {
                                    assertEquals("task_lists", body.getString("ac"))
                                    cloudWire.encryptedResponse(
                                        JSONObject()
                                            .put("page_count", 1)
                                            .put(
                                                "tasks",
                                                JSONArray()
                                                    .put(
                                                        JSONObject()
                                                            .put("info_hash", "fixturehash")
                                                            .put("name", "测试云下载任务")
                                                            .put("status", 1)
                                                            .put("percentDone", 10)
                                                    ),
                                            )
                                    )
                                }
                            }
                            else -> return MockResponse().setResponseCode(404)
                        }
                    return MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(response.toString())
                }
            }
        server.start()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client =
            oldHttp
                .newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .dns(
                    object : Dns {
                        override fun lookup(hostname: String) =
                            listOf(InetAddress.getByName("127.0.0.1"))
                    }
                )
                .build()
        fun base(host: String) = "https://$host:${server.port}"
        val api =
            Pan115Api(
                client,
                Pan115Api.Endpoints(
                    base("webapi.115.com"),
                    base("proapi.115.com"),
                    base("115.com"),
                    base("my.115.com"),
                    base("uplb.115.com"),
                    base("clouddownload.115.com"),
                ),
                cloudCipher = cloudWire::clientCipher,
            )
        fun replace(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        val stage = File(ins.targetContext.cacheDir, "115-upload-fixture")
        val target = File(ins.targetContext.cacheDir, "115-download-fixture")
        try {
            replace("http", client)
            replace("api", api)
            replace(
                "magnetSearch",
                MagnetSearchRepository(
                    mapOf(
                        MagnetSource.BTSOW to listOf(base("btsow.live")),
                        MagnetSource.CILIMAO to listOf(base("clm10.xyz")),
                        MagnetSource.NYAA to listOf(base("nyaa.si")),
                    ),
                    client,
                ),
            )
            app.session.clear()
            app.clearCloudCache()
            app.session.importCookie("UID=123_A1_fixture; CID=fixture-cid; SEID=fixture-seid")
            // The 0.1.0 request profile is deliberately rejected by this fixture.
            client
                .newCall(
                    Request.Builder()
                        .url("https://cdn.115cdn.com:${server.port}/content.txt")
                        .header("User-Agent", Pan115Api.UA)
                        .build()
                )
                .execute()
                .use { assertEquals(403, it.code) }
            app.session.clear()
            val incomingMagnet = "magnet:?xt=urn:btih:" + "c".repeat(40)
            val externalIntent =
                Intent(Intent.ACTION_VIEW, Uri.parse(incomingMagnet))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(app.packageName)
            ActivityScenario.launch<CloudDownloadActivity>(externalIntent).use { scenario ->
                await("115 云下载")
                await("登录 115").click()
                await("使用 CK 登录 115")
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text =
                    "UID=123_A1_fixture; CID=fixture-cid; SEID=fixture-seid"
                await("连接").click()
                await("账号：115 测试账号")
                assertEquals(
                    incomingMagnet,
                    device.findObject(By.clazz("android.widget.EditText")).text,
                )
                assertEquals(0, cloudAdds.get())
                assertFalse(device.hasObject(By.text("资源搜索")))
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("readme.txt").click()
                await("115 HTTPS 文本预览")
                device.pressBack()
                await("sample.mp4").click()
                lateinit var future:
                    com.google.common.util.concurrent.ListenableFuture<MediaController>
                ins.runOnMainSync {
                    future =
                        MediaController.Builder(
                                ins.targetContext,
                                SessionToken(
                                    ins.targetContext,
                                    ComponentName(
                                        ins.targetContext,
                                        dev.jianpan.playback.PlaybackService::class.java,
                                    ),
                                ),
                            )
                            .buildAsync()
                }
                val controller = future.get(15, java.util.concurrent.TimeUnit.SECONDS)
                try {
                    var ready = false
                    val until = System.currentTimeMillis() + 30000
                    while (!ready && System.currentTimeMillis() < until) {
                        ins.runOnMainSync {
                            ready = controller.isPlaying && controller.videoSize.width == 640
                        }
                        if (!ready) Thread.sleep(100)
                    }
                    assertTrue("115 original should actually decode", ready)
                    ins.runOnMainSync {
                        assertTrue(
                            controller.currentMediaItem!!.mediaId.endsWith("OPEN115_ORIGINAL")
                        )
                        val extras = controller.currentMediaItem!!.requestMetadata.extras!!
                        assertTrue(extras.getString("mediaAuthId").orEmpty().isNotBlank())
                        assertFalse(extras.toString().contains("fixture-seid"))
                    }
                } finally {
                    ins.runOnMainSync { controller.release() }
                }
                device.pressBack()
                await("设置").click()
                await("默认云下载目录").click()
                await("磁力下载").click()
                (device.wait(Until.findObject(By.desc("确认选择目录").enabled(true)), 10000)
                        ?: error("Directory still loading"))
                    .click()
                val saveDeadline = System.currentTimeMillis() + 5000
                while (
                    app.cloudDownloadDefaults.get(app.session.accountId())?.path != "/77" &&
                        System.currentTimeMillis() < saveDeadline
                ) Thread.sleep(50)
                assertEquals("/77", app.cloudDownloadDefaults.get(app.session.accountId())?.path)
                await("资源搜索").click()
                await("磁力").click()
                val tabs =
                    listOf("首页", "资源搜索", "传输", "设置").map { label ->
                        device
                            .findObjects(By.text(label))
                            .maxBy { it.visibleBounds.centerY() }
                            .visibleBounds
                            .centerX()
                    }
                assertTrue(
                    "Magnet tab must be between home and transfers",
                    tabs.zipWithNext().all { (a, b) -> a < b },
                )
                assertFalse(device.hasObject(By.text("添加磁力")))
                assertFalse(device.hasObject(By.text("搜索并保存到 115 网盘")))
                await("磁力").click()
                await("Nyaa").click()
                await("磁力").click()
                await("BTSOW").click()
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)!!.text =
                    "Ubuntu Linux"
                device.wait(Until.findObject(By.desc("搜索磁力")), 5000)!!.click()
                await("Ubuntu Linux 测试镜像")
                await("筛选").click()
                await("文件大小").click()
                await("20 GB 及以上").click()
                device.pressBack()
                await("已加载结果中没有符合筛选条件的项目，可重置筛选或加载更多。")
                assertFalse(device.hasObject(By.text("Ubuntu Linux 测试镜像")))
                await("筛选").click()
                await("重置筛选").click()
                device.pressBack()
                await("Ubuntu Linux 测试镜像")
                assertEquals(1, searchRequests.get())
                await("Ubuntu Linux 测试镜像").longClick()
                assertCopiedMagnet("0123456789abcdef0123456789abcdef01234567")
                assertFalse(device.hasObject(By.text("复制磁力")))
                device.takeScreenshot(File(app.getExternalFilesDir(null), "compact-magnet.png"))
                val width = device.displayWidth
                val height = device.displayHeight
                device.swipe(width / 2, height * 3 / 4, width / 2, height / 4, 35)
                assertTrue(device.wait(Until.gone(By.desc("搜索磁力")), 5000))
                device.takeScreenshot(
                    File(app.getExternalFilesDir(null), "hidden-magnet-header.png")
                )
                device.swipe(width / 2, height / 3, width / 2, height * 2 / 3, 30)
                assertTrue(device.wait(Until.hasObject(By.desc("搜索磁力")), 5000))
                val field = device.findObject(By.clazz("android.widget.EditText"))
                field.click()
                device.pressKeyCode(android.view.KeyEvent.KEYCODE_ENTER)
                eventually("Enter should submit search") { searchRequests.get() == 2 }
                await("Ubuntu Linux 测试镜像")
                await("传输").click()
                await("上传与下载共用队列 · 支持暂停和继续")
                device.findObjects(By.text("资源搜索")).maxBy { it.visibleBounds.centerY() }.click()
                await("磁力").click()
                await("Ubuntu Linux 测试镜像")
                assertEquals(
                    "Ubuntu Linux",
                    device.findObject(By.clazz("android.widget.EditText")).text,
                )
                assertEquals(2, searchRequests.get())
                device.findObjects(By.text("保存到 115")).minBy { it.visibleBounds.top }.click()
                await("确认")
                assertFalse(device.hasObject(By.clazz("android.widget.EditText")))
                assertFalse(device.hasObject(By.text("本机提交记录")))
                assertFalse(device.hasObject(By.text("刷新云下载任务")))
                device.takeScreenshot(File(app.getExternalFilesDir(null), "compact-save.png"))
                assertTrue(device.wait(Until.hasObject(By.desc("保存目录：/磁力下载")), 10000))
                await("取消").click()
                assertEquals(0, cloudAdds.get())
                device.findObjects(By.text("保存到 115")).minBy { it.visibleBounds.top }.click()
                await("确认").click()
                eventually("First cloud task should be accepted") { cloudAdds.get() == 1 }
                assertTrue(device.wait(Until.gone(By.text("确认")), 5000))
                await("设置").click()
                await("提交记录").click()
                await("115 已接收")
                device.takeScreenshot(
                    File(app.getExternalFilesDir(null), "submission-settings.png")
                )
                await("关闭").click()
                val externalMagnet = "magnet:?xt=urn:btih:" + "b".repeat(40)
                fun openExternal() {
                    ins.targetContext.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(externalMagnet))
                            .addCategory(Intent.CATEGORY_BROWSABLE)
                            .setPackage(app.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    await("115 云下载")
                }
                openExternal()
                assertEquals(
                    externalMagnet,
                    device.findObject(By.clazz("android.widget.EditText")).text,
                )
                assertTrue(device.wait(Until.hasObject(By.desc("保存目录：/磁力下载")), 10000))
                await("确认下载").click()
                assertTrue(device.wait(Until.gone(By.text("115 云下载")), 5000))
                eventually("External cloud task should be accepted") { cloudAdds.get() == 2 }
                openExternal()
                assertTrue(
                    device.wait(
                        Until.hasObject(By.clazz("android.widget.EditText").text(externalMagnet)),
                        5000,
                    )
                )
                assertEquals(
                    "External open must not resubmit automatically",
                    2,
                    cloudAdds.get(),
                )
                await("取消").click()
                await("设置").click()
                await("CK 登录 / 更换账号")
                assertFalse(device.hasObject(By.text("账号密码登录")))
            }
            val node = api.list("/").first { it.remoteId == "10" }
            val download =
                Transfer(
                    upload = false,
                    node = node,
                    local = target.path,
                    owner = app.session.accountId(),
                )
            app.transfers.add(download)
            try {
                TransferWorker.enqueue(app, app.transfers, download.id)
                val until = System.currentTimeMillis() + 20000
                while (
                    app.transfers.get(download.id)?.status !in setOf(DONE, ERROR) &&
                        System.currentTimeMillis() < until
                ) Thread.sleep(100)
                val finished = app.transfers.get(download.id)
                assertEquals(finished?.error, DONE, finished?.status)
                assertArrayEquals(text, target.readBytes())
            } finally {
                TransferWorker.pause(app, app.transfers, download.id)
                app.transfers.remove(download.id)
            }
            stage.writeBytes(multipartBytes)
            var checkpoint = ""
            val uploadTask =
                Transfer(
                    upload = true,
                    node = api.uploadNode("/", "upload.txt", stage.length()),
                    local = stage.path,
                )
            assertThrows(java.io.InterruptedIOException::class.java) {
                Upload115(api).upload(uploadTask, {}) { state, _ ->
                    checkpoint = state
                    if ((JSONObject(state).optJSONArray("parts")?.length() ?: 0) == 1)
                        throw java.io.InterruptedIOException("fixture pause")
                }
            }
            assertFalse(uploaded.get())
            Upload115(api).upload(uploadTask.copy(uploadId = checkpoint), {}) { state, _ ->
                checkpoint = state
            }
            assertTrue(checkpoint.contains("fixture-upload"))
            assertFalse(checkpoint.contains("fixture-secret"))
            assertEquals(1, partRequests.get())
            assertTrue(uploaded.get())
            api.addMagnet("magnet:?xt=urn:btih:" + "a".repeat(40), "/")
            assertEquals(3, cloudAdds.get())
            assertEquals("测试云下载任务", api.cloudTasks().single().name)
            rejectCloud.set(true)
            val savedOwner = app.session.accountId()
            ActivityScenario.launch<CloudDownloadActivity>(externalIntent).use { scenario ->
                await("115 云下载")
                await("确认下载").click()
                assertTrue(device.wait(Until.gone(By.text("115 云下载")), 5000))
                eventually("Rejected submission must be retained") {
                    app.cloudSubmissions.state.value.any {
                        it.owner == savedOwner &&
                            it.magnet == incomingMagnet &&
                            it.status == CLOUD_REVIEW
                    }
                }
                assertTrue(app.session.loggedIn())
                assertEquals(savedOwner, app.session.accountId())
                assertEquals(1, cloudRejections.get())
                assertEquals(3, cloudAdds.get())
            }
            ActivityScenario.launch<CloudDownloadActivity>(
                    Intent(app, CloudDownloadActivity::class.java).putExtra("showTasks", true)
                )
                .use {
                    await("115 云下载")
                    val list =
                        device.findObjects(By.scrollable(true)).maxByOrNull {
                            it.visibleBounds.height()
                        }
                    repeat(8) {
                        if (!device.hasObject(By.text("刷新云下载任务"))) list?.scroll(Direction.DOWN, .5f)
                    }
                    await("刷新云下载任务").click()
                    repeat(5) {
                        if (!device.hasObject(By.text("测试云下载任务"))) list?.scroll(Direction.DOWN, .5f)
                    }
                    await("测试云下载任务")
                    assertEquals(1, cloudRejections.get())
                }
            assertTrue(
                "Media should carry the authorized 115 session",
                authenticatedMediaRequests.get() >= 2,
            )
            val grant = MediaRequestAuth(app.session.header("proapi.115.com"), "cdn.115cdn.com")
            val tagged =
                Request.Builder()
                    .url("https://cdn.115cdn.com:${server.port}/redirect.mp4")
                    .tag(MediaRequestAuth::class.java, grant)
                    .build()
            client.newCall(tagged).execute().use { assertTrue(it.isSuccessful) }
            assertFalse("CK leaked to OSS or an unrelated redirect", leakedCookie.get())
        } finally {
            app.session.clear()
            app.clearCloudCache()
            replace("http", oldHttp)
            replace("api", oldApi)
            replace("magnetSearch", oldSearch)
            stage.delete()
            target.delete()
            server.shutdown()
        }
    }
}
