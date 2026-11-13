package dev.jianpan

import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.ImageRequest
import coil.request.SuccessResult
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.*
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
class BrowserCacheTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    private val ins = InstrumentationRegistry.getInstrumentation()
    private val context
        get() = ins.targetContext

    private val app
        get() = context.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String) =
        device.wait(
            Until.findObject(
                if (text.startsWith("文件夹")) By.textStartsWith(text) else By.text(text)
            ),
            10000,
        ) ?: error("未显示：" + text)

    private fun eventually(message: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < until) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue(message, condition())
    }

    private fun scrollTo(text: String): UiObject2 {
        repeat(8) {
            device.waitForIdle()
            val candidate =
                device.findObject(By.desc(text))
                    ?: device.findObject(By.text(text))
                    ?: device.findObject(By.textStartsWith(text))
            if (candidate != null) {
                val bounds = candidate.visibleBounds
                if (
                    bounds.width() > 0 &&
                        bounds.height() > 20 &&
                        bounds.centerY() > device.displayHeight / 10 &&
                        bounds.centerY() < device.displayHeight * 9 / 10
                )
                    return candidate
            }
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                device.displayWidth / 2,
                device.displayHeight / 2,
                25,
            )
            Thread.sleep(300)
        }
        return await(text)
    }

    @Test
    fun cachedStartupProgressiveListNavigationTextAndThumbnails() {
        Configurator.getInstance().waitForIdleTimeout = 500
        val oldHttp = app.http
        val oldApi = app.api
        val cert =
            HeldCertificate.Builder()
                .commonName("test")
                .addSubjectAlternativeName("pan.baidu.com")
                .build()
        val serverCert = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientCert =
            HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverCert.sslSocketFactory(), false)
        val accountGate = CountDownLatch(1)
        val secondPageGate = CountDownLatch(1)
        val listCount = AtomicInteger()
        val thumbCount = AtomicInteger()
        val textCount = AtomicInteger()
        val text = "这是小文本预览。\n中文、Markdown 和代码以纯文本显示。\nhello"
        val thumb =
            ByteArrayOutputStream()
                .apply {
                    Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.PNG, 100, this)
                }
                .toByteArray()
        var base = ""
        val root =
            (1..450).map { Node(it.toLong(), "/文件夹%03d".format(it), "文件夹%03d".format(it), true) }
        val txt =
            Node(
                800,
                "/文件夹100/说明.txt",
                "说明.txt",
                false,
                text.toByteArray().size.toLong(),
                modified = 17,
            )
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(r: RecordedRequest): MockResponse {
                    val u = r.requestUrl!!
                    return when (u.encodedPath) {
                        "/api/gettemplatevariable" -> {
                            accountGate.await(30, TimeUnit.SECONDS)
                            json(
                                """{"errno":0,"result":{"bdstoken":"fixture","username":"缓存测试账号","photo":"","vip_type":0,"uk":"cache-fixture"}}"""
                            )
                        }
                        "/api/quota" -> json("""{"errno":0,"used":100,"total":10000}""")
                        "/api/list" -> {
                            listCount.incrementAndGet()
                            val path = u.queryParameter("dir")!!
                            if (path == "/") {
                                val page = u.queryParameter("page")!!.toInt()
                                if (page == 2) secondPageGate.await(30, TimeUnit.SECONDS)
                                val list = root.drop((page - 1) * 200).take(200)
                                json(
                                    JSONObject()
                                        .put("errno", 0)
                                        .put("list", JSONArray(list.map { it.json() }))
                                        .put("has_more", if (page < 3) 1 else 0)
                                        .toString()
                                )
                            } else
                                json(
                                    JSONObject()
                                        .put("errno", 0)
                                        .put("list", JSONArray(listOf(txt.json())))
                                        .toString()
                                )
                        }
                        "/thumb" -> {
                            thumbCount.incrementAndGet()
                            MockResponse()
                                .setHeader("Content-Type", "image/png")
                                .setBody(Buffer().write(thumb))
                        }
                        "/api/filemetas" ->
                            json(
                                JSONObject()
                                    .put("errno", 0)
                                    .put(
                                        "info",
                                        JSONArray().put(JSONObject().put("dlink", base + "/text")),
                                    )
                                    .toString()
                            )
                        "/text" -> {
                            textCount.incrementAndGet()
                            MockResponse().setHeader("Content-Type", "text/plain").setBody(text)
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
        server.start()
        base = server.url("/").newBuilder().host("pan.baidu.com").build().toString().trimEnd('/')
        val http =
            OkHttpClient.Builder()
                .readTimeout(30, TimeUnit.SECONDS)
                .sslSocketFactory(clientCert.sslSocketFactory(), clientCert.trustManager)
                .dns(
                    object : Dns {
                        override fun lookup(hostname: String) =
                            listOf(InetAddress.getByName("127.0.0.1"))
                    }
                )
                .cookieJar(app.session)
                .build()
        fun replace(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        app.session.clear()
        app.clearCloudCache()
        context.getSharedPreferences("settings", 0).edit().remove("accountSnapshot").commit()
        app.session.importCookie("BDUSS=cache-test-only")
        app.session.bindAccount("cache-fixture")
        replace("http", http)
        replace("api", PanApi(http, base, base))
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            val startupStore = ViewModelStore()
            lateinit var startup: CloudModel
            ins.runOnMainSync {
                startup =
                    ViewModelProvider(
                        startupStore,
                        ViewModelProvider.AndroidViewModelFactory.getInstance(app),
                    )[CloudModel::class.java]
            }
            try {
                eventually("首批文件应先于账号信息加载") {
                    var count = 0
                    ins.runOnMainSync { count = startup.files.size }
                    count >= 200
                }
                ins.runOnMainSync {
                    assertNull("账号信息仍被延迟", startup.account)
                    assertEquals("第二页尚未返回", 200, startup.files.size)
                    assertTrue("仍在恢复会话", startup.restoringSession)
                    assertTrue("已有会话，不应进入登录状态", startup.hasSession)
                }
                accountGate.countDown()
                secondPageGate.countDown()
                eventually("全部分页必须完整加载") {
                    var done = false
                    ins.runOnMainSync {
                        done = startup.files.size == 450 && !startup.restoringSession
                    }
                    done
                }
            } finally {
                ins.runOnMainSync { startupStore.clear() }
            }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("文件夹001")
            assertFalse("恢复会话不可闪现登录页", device.hasObject(By.text("账号密码登录")))
            scenario.onActivity {
                ViewModelProvider(it)[CloudModel::class.java].listState()
                    .requestScrollToItem(98, 19)
            }
            await("文件夹100")
            var beforeIndex = 0
            var beforeOffset = 0
            scenario.onActivity {
                val m = ViewModelProvider(it)[CloudModel::class.java]
                beforeIndex = m.listState().firstVisibleItemIndex
                beforeOffset = m.listState().firstVisibleItemScrollOffset
                assertTrue(beforeIndex > 80)
            }
            val icon = device.wait(Until.findObject(By.desc("文件类型 文件夹100")), 5000)!!
            assertTrue(
                "文件图标应靠近左侧",
                icon.visibleBounds.left / context.resources.displayMetrics.density <= 20,
            )
            await("文件夹100").click()
            await("说明.txt")
            await("说明.txt").click()
            await("复制全文")
            assertTrue(device.hasObject(By.textContains("这是小文本预览")))
            val reads = textCount.get()
            await("返回").click()
            await("说明.txt").click()
            await("复制全文")
            assertEquals("重复文本预览命中缓存", reads, textCount.get())
            await("返回").click()
            device.pressBack()
            await("文件夹100")
            scenario.onActivity {
                val state = ViewModelProvider(it)[CloudModel::class.java].listState()
                assertEquals("返回恢复索引", beforeIndex, state.firstVisibleItemIndex)
                assertEquals("返回恢复像素偏移", beforeOffset, state.firstVisibleItemScrollOffset)
            }
            assertEquals("已缓存根目录不应重复请求", 4, listCount.get())
            val image =
                ImageLoader.Builder(context)
                    .okHttpClient(http)
                    .diskCache(null)
                    .components { add(CachedImageFactory(http, app.cache)) }
                    .build()
            try {
                fun request(url: String) =
                    ImageRequest.Builder(context)
                        .data(CachedImage(url, app.session.accountId() + ":fixture-thumbnail"))
                        .memoryCacheKey("fixture-thumbnail")
                        .build()
                val first = runBlocking { image.execute(request(base + "/thumb?token=one")) }
                assertTrue(first is SuccessResult)
                image.memoryCache!!.clear()
                val second = runBlocking { image.execute(request(base + "/thumb?token=two")) }
                assertEquals(DataSource.DISK, (second as SuccessResult).dataSource)
                assertEquals(1, thumbCount.get())
                app.cache.clear()
                image.memoryCache!!.clear()
                assertTrue(
                    runBlocking { image.execute(request(base + "/thumb?token=three")) }
                        is SuccessResult
                )
                assertEquals(2, thumbCount.get())
            } finally {
                image.shutdown()
            }
            device.executeShellCommand("screencap -p /data/local/tmp/jianpan-050-files.png")
            scenario.close()
            scenario = null
            app.directoryCache.write(app.session.accountId(), "/", root, app.cache.generation)
            app.directoryCache.invalidate()
            val listRequests = listCount.get()
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("文件夹001")
            assertFalse(device.hasObject(By.text("账号密码登录")))
            scenario.onActivity {
                assertNotNull(ViewModelProvider(it)[CloudModel::class.java].account)
            }
            eventually("账号元数据恢复完成") {
                var done = false
                scenario!!.onActivity {
                    done = !ViewModelProvider(it)[CloudModel::class.java].restoringSession
                }
                done
            }
            assertEquals("冷启动读取目录磁盘缓存", listRequests, listCount.get())
            await("设置").click()
            scrollTo("缓存大小上限").click()
            await("64 MB").click()
            await("64 MB")
            assertEquals(64, app.cacheLimitMb)
            val keep =
                File(context.getExternalFilesDir(null), "cache-test-download.txt").apply {
                    writeText("keep download")
                }
            app.cache.write("clean-fixture", ByteArray(100))
            try {
                Thread.sleep(700)
                // Start at the top after the size picker and wait for scroll animations.
                repeat(4) {
                    device.swipe(
                        device.displayWidth / 2,
                        device.displayHeight / 3,
                        device.displayWidth / 2,
                        device.displayHeight * 3 / 4,
                        20,
                    )
                    Thread.sleep(200)
                }
                scrollTo("清理缓存").click()
                eventually("缓存应清空") { app.cache.size() == 0L }
                assertTrue(keep.exists())
                assertTrue(app.session.loggedIn())
            } finally {
                keep.delete()
            }
        } finally {
            accountGate.countDown()
            secondPageGate.countDown()
            scenario?.close()
            app.session.clear()
            app.clearCloudCache()
            app.setCacheLimit(256)
            context.getSharedPreferences("settings", 0).edit().remove("accountSnapshot").commit()
            replace("http", oldHttp)
            replace("api", oldApi)
            server.shutdown()
        }
    }

    private fun json(s: String) =
        MockResponse().setHeader("Content-Type", "application/json").setBody(s)
}
