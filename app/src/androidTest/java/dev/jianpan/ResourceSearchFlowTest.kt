package dev.jianpan

import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResourceSearchFlowTest {
    @Test fun defaultCategoryControlsTheNextVisitAndSurvivesRelaunch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val prefs = instrumentation.targetContext.getSharedPreferences("settings", 0)
        val original = prefs.getString("defaultResourceTab", null)
        fun text(label: String) = device.wait(Until.findObject(By.text(label)), 6000) ?: error("未显示 $label")
        fun defaultTo(label: String) {
            text("设置").click()
            text("默认资源搜索").click()
            text(label).click()
        }
        try {
            prefs.edit().remove("defaultResourceTab").commit()
            ActivityScenario.launch(MainActivity::class.java).use {
                text("我的网盘")
                text("资源搜索").click()
                text("网盘分享")
                assertFalse(device.hasObject(By.text("筛选")))
                assertFalse(device.hasObject(By.textStartsWith("一起搜索")))
                text("磁力").click()
                val filter = text("筛选").visibleBounds
                for (label in listOf("网盘分享", "磁力")) {
                    val button = text(label).visibleBounds
                    assertTrue(button.centerY() in filter.top..filter.bottom && button.right <= filter.left)
                }
                assertFalse(device.hasObject(By.text("BTSOW")))
                text("磁力").click()
                text("磁力猫").click()
                assertTrue(device.wait(Until.gone(By.text("BTSOW")), 3000))
                text("筛选").click()
                text("文件大小").click()
                text("20 GB 及以上").click()
                device.pressBack()
                text("仅筛选已加载结果；缺少对应日期或大小的结果不参与该项筛选。")
                text("网盘分享").click()
                assertTrue(device.wait(Until.gone(By.text("筛选")), 3000))
                defaultTo("磁力")
                text("资源搜索").click()
                text("筛选")
                text("网盘分享").click()
                text("首页").click()
                text("我的网盘")
                text("资源搜索").click()
                text("筛选")
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                text("我的网盘")
                text("资源搜索").click()
                text("筛选")
                assertFalse(device.hasObject(By.text("BTSOW")))
                defaultTo("网盘分享")
                text("资源搜索").click()
                text("网盘分享")
                assertFalse(device.hasObject(By.text("筛选")))
            }
        } finally {
            prefs.edit().putString("defaultResourceTab", original).commit()
        }
    }

    @Test fun mergedSharesSaveOnlyToTheMatchingConfirmedAccount() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as CloudApp
        val device = UiDevice.getInstance(instrumentation)
        fun text(label: String) = device.wait(Until.findObject(By.text(label)), 12000) ?: error("未显示 $label")
        val original = app.profile.id
        val originalResources = app.resourceSearch
        val originalMagnets = app.magnetSearch
        val baidu = app.profiles.add(CloudProvider.BAIDU)
        val other = app.profiles.add(CloudProvider.CLOUD115)
        val reads = CopyOnWriteArrayList<String>()
        val writes = CopyOnWriteArrayList<String>()
        val passage = "本课程先讲目录结构，再讲文件格式。"
        fun inject(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        fun configure(profile: AccountProfile, name: String, previewHttp: OkHttpClient) {
            app.activateProfile(profile.id)
            val is115 = profile.provider == CloudProvider.CLOUD115
            val owner = if (is115) "115:9001" else "9002"
            app.session.importCookie(if (is115) "UID=9001_A1; CID=fixture; SEID=fixture" else "BDUSS=fixture-9002")
            app.session.bindAccount(owner)
            app.profiles.rename(profile.id, name)
            inject("http", previewHttp)
            val folder = Node(10, "/讲义", "讲义", true, provider = profile.provider.id)
            val file = Node(12, "/讲义/简介.txt", "简介.txt", false, size = passage.toByteArray().size.toLong(),
                provider = profile.provider.id, shareContentUrl = if (is115) "https://115.com/preview.txt" else "https://pan.baidu.com/preview.txt")
            val pdf = Node(13, "/课程.pdf", "课程.pdf", false, provider = profile.provider.id,
                thumbnail = if (is115) "https://115.com/cover.png" else "")
            val root = if (is115) "0" else "/"
            inject("api", object : CloudApi by PanApi(app.http) {
                override fun account() = Account(name, "", 0, 0, 4096, owner)
                override fun listProgressive(path: String, progress: (List<Node>) -> Unit) = emptyList<Node>().also(progress)
                override fun openShare(link: ShareLink, password: String): ShareListing {
                    reads.add("${profile.id}:$password")
                    return ShareListing(link, "demo", owner, listOf(folder, pdf), root)
                }
                override fun shareList(share: ShareListing, directory: String) = share.copy(directory = directory,
                    nodes = when (directory) {
                        root -> listOf(folder, pdf)
                        (if (is115) folder.remoteId else folder.path) -> listOf(file)
                        else -> error("读取了错误的分享目录")
                    })
                override fun saveShare(share: ShareListing, files: List<Node>, destination: String) {
                    writes.add("${profile.id}:$destination:${files.single().name}")
                }
            })
        }
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val http = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        MockWebServer().use { server ->
            server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    if (url.encodedPath == "/cover.png") {
                        val cover = android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
                        val buffer = okio.Buffer()
                        cover.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, buffer.outputStream())
                        cover.recycle()
                        return MockResponse().setHeader("Content-Type", "image/png").setBody(buffer)
                    }
                    val body = when (url.encodedPath) {
                        "/search" -> """<h1 class="search-title">搜索结果1条</h1><article class="search-item"><a class="search-item-title" href="/doc/${url.queryParameter("type")}">${url.queryParameter("type")} 课程</a></article>"""
                        "/preview.txt" -> passage
                        "/doc/BDY", "/doc/115" -> {
                            val link = if (url.encodedPath.endsWith("115")) "https://115.com/s/demo?password=C115" else "https://pan.baidu.com/s/1demo?pwd=B123"
                            """<article class="resource-box"><a class="jump-link" href="$link"></a></article>"""
                        }
                        "/bts/data/api/search" -> """{"code":200,"data":[]}"""
                        else -> "<strong class='mac_total'>0</strong>"
                    }
                    return MockResponse().setBody(body)
                }
            }
            val origin = server.url("/")
            val previewHttp = http.newBuilder().addInterceptor { chain ->
                val request = chain.request()
                check(request.url.encodedPath in setOf("/cover.png", "/preview.txt"))
                chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
            }.build()
            try {
                instrumentation.runOnMainSync {
                    configure(other, "115 课程账号", previewHttp)
                    configure(baidu, "百度课程账号", previewHttp)
                    inject("resourceSearch", ResourceSearchRepository(origin, origin, http))
                    inject("magnetSearch", MagnetSearchRepository(mapOf(MagnetSource.BTSOW to listOf(origin.toString())), http))
                }
                ActivityScenario.launch(MainActivity::class.java).use {
                    text("资源搜索").click()
                    text("网盘分享")
                    device.wait(Until.findObject(By.clazz("android.widget.EditText")), 8000)!!.text = "course"
                    device.findObject(By.desc("搜索资源")).click()
                    assertTrue(device.wait(Until.hasObject(By.desc("百度网盘")), 12000))
                    assertTrue(device.wait(Until.hasObject(By.desc("115 网盘")), 12000))
                    text("磁力").click()
                    text("网盘分享").click()
                    text("BDY 课程").click()
                    text("本层 2 项 · 已选 0 项")
                    text("课程.pdf").click()
                    text("文件预览")
                    assertTrue(device.hasObject(By.textStartsWith("网盘没有为此文件提供")))
                    text("官方分享页")
                    text("返回文件列表").click()
                    text("关闭").click()
                    assertTrue(writes.isEmpty())
                    fun chooseTextAndSave(button: String) {
                        text("讲义").click()
                        text("简介.txt").click()
                        text(passage)
                        text("返回文件列表").click()
                        text("本层 1 项 · 已选 0 项")
                        device.findObject(By.desc("勾选 简介.txt")).click()
                        text("返回上级").click()
                        text("本层 2 项 · 已选 1 项")
                        text(button).click()
                        assertTrue(device.wait(Until.gone(By.text("分享内容")), 8000))
                    }
                    text("BDY 课程").click()
                    chooseTextAndSave("保存到百度")
                    text("115 课程").click()
                    text("选择115 网盘账号")
                    assertEquals(baidu.id, app.profile.id)
                    text("取消").click()
                    assertEquals(1, writes.size)
                    text("115 课程").click()
                    text("115 课程账号").click()
                    text("本层 2 项 · 已选 0 项")
                    text("课程.pdf").click()
                    text("分享预览图（非原文件）")
                    text("返回文件列表").click()
                    assertEquals(1, writes.size)
                    chooseTextAndSave("保存到 115")
                    assertEquals(listOf("${baidu.id}:B123", "${baidu.id}:B123", "${other.id}:C115"), reads.toList())
                    assertEquals(listOf("${baidu.id}:/:简介.txt", "${other.id}:/:简介.txt"), writes.toList())
                    assertEquals(9, server.requestCount)
                }
            } finally {
                instrumentation.runOnMainSync {
                    app.activateProfile(original)
                    inject("resourceSearch", originalResources)
                    inject("magnetSearch", originalMagnets)
                    listOf(other, baidu).forEach { app.storedSession(it).clear(); app.profiles.remove(it.id) }
                }
            }
        }
    }

    @Test fun partialDetailFailureKeepsLoadMoreAndRetriesFailedPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as CloudApp
        val device = UiDevice.getInstance(instrumentation)
        val prefs = instrumentation.targetContext.getSharedPreferences("settings", 0)
        val originalTab = prefs.getString("defaultResourceTab", null)
        val originalResources = app.resourceSearch
        val originalMagnets = app.magnetSearch
        val page2Fail = AtomicBoolean(true)
        val paths = CopyOnWriteArrayList<String>()
        fun text(label: String) = device.wait(Until.findObject(By.text(label)), 12000) ?: error("未显示 $label")
        fun inject(name: String, value: Any) {
            app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
        }
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val http = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        MockWebServer().use { server ->
            server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    paths.add(path)
                    return when (path) {
                        "/search" -> MockResponse().setBody("""<h1 class="search-title">搜索结果0条</h1>""")
                        "/bts/data/api/search" -> MockResponse().setBody("""{"code":200,"data":[]}""")
                        "/index.php/vod/search/wd/course.html" -> MockResponse().setBody(
                            """<div class="video-info-header"><h3><a href="/index.php/vod/detail/id/1.html">课程1</a></h3></div>""" +
                                """<div class="video-info-header"><h3><a href="/index.php/vod/detail/id/2.html">课程2</a></h3></div>""" +
                                """<a href="/index.php/vod/search/page/2/wd/course.html">下一页</a>"""
                        )
                        "/index.php/vod/detail/id/1.html" ->
                            MockResponse().setBody("""<div id="download-list"><div class="module-row-one"><a data-clipboard-text="https://anxia.com/s/p1"><h4>第1页课程</h4></a></div></div>""")
                        "/index.php/vod/detail/id/2.html" -> MockResponse().setResponseCode(500)
                        "/index.php/vod/search/page/2/wd/course.html" ->
                            if (page2Fail.get()) MockResponse().setResponseCode(500)
                            else MockResponse().setBody("""<div class="video-info-header"><h3><a href="/index.php/vod/detail/id/3.html">课程3</a></h3></div>""")
                        "/index.php/vod/detail/id/3.html" ->
                            MockResponse().setBody("""<div id="download-list"><div class="module-row-one"><a data-clipboard-text="https://pan.baidu.com/s/1p2"><h4>第2页课程</h4></a></div></div>""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            val origin = server.url("/")
            try {
                prefs.edit().remove("defaultResourceTab").commit()
                instrumentation.runOnMainSync {
                    inject("resourceSearch", ResourceSearchRepository(origin, origin, http))
                    inject("magnetSearch", MagnetSearchRepository(mapOf(MagnetSource.BTSOW to listOf(origin.toString())), http))
                }
                ActivityScenario.launch(MainActivity::class.java).use {
                    text("资源搜索").click()
                    text("网盘分享")
                    (device.wait(Until.findObject(By.clazz("android.widget.EditText")), 8000)
                        ?: error("未找到搜索输入框")).click()
                    device.waitForIdle(1000)
                    device.executeShellCommand("input text course")
                    device.waitForIdle(1000)
                    if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
                    (device.wait(Until.findObject(By.desc("搜索资源").enabled(true)), 6000)
                        ?: error("未找到可点击的「搜索资源」按钮")).click()
                    text("第1页课程")
                    text("二小盘：部分详情暂未读到 · 重试第 1 页")
                    text("加载更多 · 二小盘").click()

                    text("二小盘：搜索站点返回 HTTP 500 · 重试")
                    assertTrue(device.wait(Until.gone(By.text("加载更多 · 二小盘")), 3000))
                    assertTrue(device.hasObject(By.text("第1页课程")))

                    page2Fail.set(false)
                    text("二小盘：搜索站点返回 HTTP 500 · 重试").click()
                    text("第2页课程")
                    assertTrue(device.hasObject(By.text("第1页课程")))
                    assertTrue(device.wait(Until.gone(By.text("二小盘：搜索站点返回 HTTP 500 · 重试")), 3000))
                    assertFalse(device.hasObject(By.text("加载更多 · 二小盘")))
                    assertEquals(1, paths.count { it == "/index.php/vod/search/wd/course.html" })
                    assertEquals(2, paths.count { it == "/index.php/vod/search/page/2/wd/course.html" })
                }
            } finally {
                prefs.edit().putString("defaultResourceTab", originalTab).commit()
                instrumentation.runOnMainSync {
                    inject("resourceSearch", originalResources)
                    inject("magnetSearch", originalMagnets)
                }
            }
        }
    }
}
