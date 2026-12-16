package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.playback.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudModel
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
class ReleaseSixTest {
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
        device.wait(Until.findObject(By.text(text)), 10000)
            ?: run {
                device.dumpWindowHierarchy(
                    java.io.File(app.getExternalFilesDir(null), "release-six-failure.xml")
                )
                device.takeScreenshot(
                    java.io.File(app.getExternalFilesDir(null), "release-six-failure.png")
                )
                error("未显示：$text")
            }

    private fun desc(text: String) =
        device.wait(Until.findObject(By.desc(text)), 10000) ?: error("未显示：$text")

    private fun eventually(message: String, timeout: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue(message, condition())
    }

    private fun json(value: String) =
        MockResponse().setHeader("Content-Type", "application/json").setBody(value)

    private fun replace(name: String, value: Any) =
        app.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(app, value)

    private inner class Fixture(dispatch: (RecordedRequest, String) -> MockResponse) :
        AutoCloseable {
        private val oldHttp = app.http
        private val oldApi = app.api
        val server = MockWebServer()
        val seen = CopyOnWriteArrayList<RecordedRequest>()
        val base: String

        init {
            Configurator.getInstance().waitForIdleTimeout = 300
            val cert =
                HeldCertificate.Builder()
                    .commonName("test")
                    .addSubjectAlternativeName("pan.baidu.com")
                    .build()
            val serverCert = HandshakeCertificates.Builder().heldCertificate(cert).build()
            val clientCert =
                HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
            server.useHttps(serverCert.sslSocketFactory(), false)
            server.dispatcher =
                object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        seen.add(request)
                        return dispatch(request, base)
                    }
                }
            server.start()
            base =
                server.url("/").newBuilder().host("pan.baidu.com").build().toString().trimEnd('/')
            val http =
                OkHttpClient.Builder()
                    .sslSocketFactory(clientCert.sslSocketFactory(), clientCert.trustManager)
                    .dns(
                        object : Dns {
                            override fun lookup(hostname: String) =
                                listOf(InetAddress.getByName("127.0.0.1"))
                        }
                    )
                    .cookieJar(app.session)
                    .build()
            app.session.clear()
            replace("http", http)
            replace("api", PanApi(http, base, base))
        }

        override fun close() {
            app.session.clear()
            replace("http", oldHttp)
            replace("api", oldApi)
            server.shutdown()
        }
    }

    @Test
    fun actionMenuSortDirectionsAndDedicatedSearchPreserveBrowser() {
        val result = Node(99, "/别处/报告.txt", "报告.txt", false, 30)
        Fixture { r, _ ->
            if (r.requestUrl!!.encodedPath == "/api/search")
                json(
                    JSONObject()
                        .put("errno", 0)
                        .put("list", JSONArray().put(result.json()))
                        .toString()
                )
            else MockResponse().setResponseCode(404)
        }
            .use {
                context
                    .getSharedPreferences("settings", 0)
                    .edit()
                    .putInt("sort", 0)
                    .putBoolean("sortDescending", false)
                    .putString("history", "[\"旅行\"]")
                    .commit()
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    scenario.onActivity { a ->
                        ViewModelProvider(a)[CloudModel::class.java].apply {
                            account = Account("界面验证", "", 0, 1, 100)
                            files =
                                listOf(Node(1, "/资料", "资料", true)) +
                                    (1..80).map {
                                        Node(
                                            it.toLong() + 1,
                                            "/文件%02d.txt".format(it),
                                            "文件%02d.txt".format(it),
                                            false,
                                            it.toLong(),
                                            it.toLong(),
                                        )
                                    }
                        }
                    }
                    await("资料").longClick()
                    await("多选").click()
                    await("已选 1 项")
                    assertFalse(device.hasObject(By.text("首页")))
                    await("移动")
                    await("下载")
                    await("分享")
                    desc("已选文件更多").click()
                    await("重命名")
                    await("复制")
                    device.executeShellCommand("screencap -p /data/local/tmp/v06-file-sheet.png")
                    device.pressBack()
                    device.pressBack() // leave selection before sorting
                    desc("更多操作").click()
                    await("排序方式 ↑").click()
                    await("按名称 ↑").click()
                    await("按名称 ↓")
                    scenario.onActivity { a ->
                        val m = ViewModelProvider(a)[CloudModel::class.java]
                        assertTrue(m.sortDescending)
                        assertTrue(m.sortedFiles().first().directory)
                        assertEquals("文件80.txt", m.sortedFiles()[1].name)
                    }
                    await("按名称 ↓").click()
                    await("按名称 ↑")
                    await("按修改时间").click()
                    await("按修改时间 ↓").click()
                    await("按修改时间 ↑")
                    await("按大小").click()
                    await("按大小 ↓").click()
                    await("按大小 ↑")
                    device.pressBack()
                    scenario.onActivity { a ->
                        ViewModelProvider(a)[CloudModel::class.java].listState()
                            .requestScrollToItem(25, 13)
                    }
                    Thread.sleep(250)
                    var index = 0
                    var offset = 0
                    scenario.onActivity { a ->
                        val s = ViewModelProvider(a)[CloudModel::class.java].listState()
                        index = s.firstVisibleItemIndex
                        offset = s.firstVisibleItemScrollOffset
                    }
                    desc("搜索文件").click()
                    await("搜索历史")
                    assertFalse("搜索页不显示底栏", device.hasObject(By.text("传输")))
                    device.findObject(By.clazz("android.widget.EditText")).text = "报告"
                    await("搜索").click()
                    await("报告.txt")
                    device.executeShellCommand("screencap -p /data/local/tmp/v06-search.png")
                    await("报告.txt").longClick()
                    await("多选").click()
                    await("已选 1 项")
                    await("下载")
                    desc("已选文件更多").click()
                    await("复制")
                    device.pressBack()
                    device.pressBack() // clear selection
                    desc("关闭搜索").click()
                    await("首页")
                    scenario.onActivity { a ->
                        val m = ViewModelProvider(a)[CloudModel::class.java]
                        assertEquals("/", m.path)
                        assertEquals(index, m.listState().firstVisibleItemIndex)
                        assertEquals(offset, m.listState().firstVisibleItemScrollOffset)
                    }
                    assertTrue(
                        context
                            .getSharedPreferences("settings", 0)
                            .getBoolean("sortDescending", true)
                            .not()
                    )
                }
            }
    }

    @Test
    fun baiduTransferUsesSignedDownloadAndResumesParallelWritesToAndroidStorage() {
        ins.uiAutomation.grantRuntimePermission(
            context.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val bytes = ByteArray(10 * 1024 * 1024 + 19).also { java.util.Random(21).nextBytes(it) }
        val md5 =
            MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val node =
            Node(21, "/range-test.bin", "range-test.bin", false, bytes.size.toLong(), md5 = md5)
        val releaseLaterRanges = CountDownLatch(1)
        val chunk = 1024 * 1024
        Fixture { r, base ->
            when (r.requestUrl!!.encodedPath) {
                "/api/gettemplatevariable" ->
                    json(
                        """{"errno":0,"result":{"bdstoken":"sample","sign1":"a","sign3":"b","timestamp":123}}"""
                    )
                "/api/download" ->
                    if (
                        r.getHeader("Cookie")?.contains("BDUSS=test-only") == true &&
                            r.requestUrl!!.queryParameter("bdstoken") == "sample" &&
                            r.requestUrl!!.queryParameter("fidlist") == "[21]"
                    )
                        json("""{"errno":0,"dlink":[{"dlink":"$base/ticket"}]}""")
                    else MockResponse().setResponseCode(403)
                "/ticket" ->
                    MockResponse().setResponseCode(302).setHeader("Location", "$base/payload")
                "/payload" -> {
                    val range = r.getHeader("Range")?.removePrefix("bytes=")
                    val start = range?.substringBefore('-')?.toInt() ?: 0
                    val end = range?.substringAfter('-')?.toIntOrNull() ?: bytes.lastIndex
                    if (start > 0) releaseLaterRanges.await(20, TimeUnit.SECONDS)
                    MockResponse().apply {
                        setHeader("ETag", "\"fixture\"")
                        if (range != null)
                            setResponseCode(206)
                                .setHeader("Content-Range", "bytes $start-$end/${bytes.size}")
                        setBody(Buffer().write(bytes, start, end - start + 1))
                    }
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
            .use { fixture ->
                ActivityScenario.launch(MainActivity::class.java).use {
                    app.session.importCookie("BDUSS=test-only")
                    app.session.bindAccount("range-verification")
                    val uri =
                        requireNotNull(
                            context.contentResolver.insert(
                                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                android.content.ContentValues().apply {
                                    put(
                                        android.provider.MediaStore.Downloads.DISPLAY_NAME,
                                        "jianpan-range-test.bin",
                                    )
                                    put(
                                        android.provider.MediaStore.Downloads.MIME_TYPE,
                                        "application/octet-stream",
                                    )
                                    put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                                },
                            )
                        )
                    // MediaStore inserts a row first; SAF createDocument already creates the empty
                    // file.
                    requireNotNull(context.contentResolver.openOutputStream(uri)).close()
                    val task =
                        Transfer(
                            upload = false,
                            node = node,
                            local = uri.toString(),
                            treeUri = uri.toString(),
                            owner = app.session.accountId(),
                        )
                    app.transfers.add(task)
                    try {
                        TransferWorker.enqueue(context, app.transfers, task.id)
                        eventually("第一个并行分段应写入系统存储") {
                            val current = app.transfers.get(task.id)!!
                            if (current.status == ERROR)
                                error(
                                    "${current.error}; requests=${fixture.seen.map { it.requestUrl!!.encodedPath }}"
                                )
                            current.done == chunk.toLong()
                        }
                        TransferWorker.pause(context, app.transfers, task.id)
                        assertEquals(chunk.toLong(), DocumentDownloadTarget(app, uri).length())
                        val prior = fixture.seen.size
                        releaseLaterRanges.countDown()
                        TransferWorker.enqueue(context, app.transfers, task.id)
                        eventually("恢复后应完成下载", 30000) {
                            app.transfers.get(task.id)?.status in setOf(DONE, ERROR)
                        }
                        val final = app.transfers.get(task.id)!!
                        assertEquals(final.error, DONE, final.status)
                        assertEquals(bytes.size.toLong(), final.done)
                        assertArrayEquals(
                            bytes,
                            context.contentResolver.openInputStream(uri)!!.use { it.readBytes() },
                        )
                        assertTrue(
                            fixture.seen.drop(prior).any {
                                it.getHeader("Range") == "bytes=$chunk-${chunk * 2 - 1}" &&
                                    it.getHeader("If-Range") == "\"fixture\""
                            }
                        )
                        assertFalse(
                            fixture.seen.any { it.requestUrl!!.encodedPath in setOf("/api/filemetas", "/rest/2.0/pcs/file") }
                        )
                        assertTrue(
                            fixture.seen
                                .filter { it.requestUrl!!.encodedPath == "/ticket" }
                                .all { it.getHeader("Range") == "bytes=0-4095" }
                        )
                    } finally {
                        releaseLaterRanges.countDown()
                        TransferWorker.pause(context, app.transfers, task.id)
                        app.transfers.remove(task.id)
                        context.contentResolver.delete(uri, null, null)
                    }
                }
            }
    }

    @Test
    fun systemDirectoryPickerWorkerResumeAndCollisionWriteDirectlyToDocuments() {
        ins.uiAutomation.grantRuntimePermission(
            context.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val bytes = ByteArray(1024 * 1024 + 97) { ((it * 17 + 47) % 251).toByte() }
        val node =
            Node(
                11,
                "/测试目录/子目录/download.bin",
                "download.bin",
                false,
                bytes.size.toLong(),
                md5 =
                    MessageDigest.getInstance("MD5").digest(bytes).joinToString("") {
                        "%02x".format(it)
                    },
            )
        Fixture { r, base ->
            when (r.requestUrl!!.encodedPath) {
                "/api/list" -> {
                    val path = r.requestUrl!!.queryParameter("dir")
                    val list =
                        if (path == "/测试目录")
                            listOf(
                                Node(9, "/测试目录/子目录", "子目录", true),
                                Node(10, "/测试目录/空目录", "空目录", true),
                            )
                        else if (path == "/测试目录/子目录") listOf(node) else emptyList()
                    json(
                        JSONObject()
                            .put("errno", 0)
                            .put("list", JSONArray(list.map { it.json() }))
                            .toString()
                    )
                }
                "/api/filemetas" -> json("""{"errno":0,"info":[{"dlink":"$base/payload"}]}""")
                "/payload" -> {
                    val range = r.getHeader("Range")
                    val start =
                        range?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                    val end = range?.substringAfter('-')?.toIntOrNull() ?: bytes.lastIndex
                    val response =
                        MockResponse()
                            .setHeader("Content-Type", "application/octet-stream")
                            .setHeader("ETag", "v06-fixture")
                            .setBody(Buffer().write(bytes, start, end - start + 1))
                    if (range != null)
                        response
                            .setResponseCode(206)
                            .setHeader("Content-Range", "bytes $start-$end/${bytes.size}")
                    if (range != "bytes=0-4095")
                        response.throttleBody(16384, 150, TimeUnit.MILLISECONDS)
                    response
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
            .use { fixture ->
                val tree =
                    Uri.parse(
                        "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FJianpanVerification"
                    )
                device.executeShellCommand("mkdir -p /sdcard/Download/JianpanVerification")
                context
                    .getSharedPreferences("settings", 0)
                    .edit()
                    .putString("downloadTree", tree.toString())
                    .putString("downloadFolderName", "下载验证目录")
                    .commit()
                var taskId = ""
                var incompleteId = ""
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    scenario.onActivity { a ->
                        ViewModelProvider(a)[CloudModel::class.java].apply {
                            account = Account("下载验证", "", 0, 1, 100)
                            files = listOf(Node(7, "/测试目录", "测试目录", true))
                        }
                    }
                    app.session.importCookie("BDUSS=test-only")
                    app.session.bindAccount("v06-test")
                    await("测试目录").longClick()
                    await("下载").click()
                    await("更改").click()
                    val useButton =
                        By.text(
                                java.util.regex.Pattern.compile(
                                    "(?i)use this folder|使用此文件夹"
                                )
                            )
                            .enabled(true)
                    assertTrue(
                        device.wait(
                            Until.hasObject(
                                By.pkg(
                                    java.util.regex.Pattern.compile(
                                        "com\\.(google\\.)?android\\.documentsui"
                                    )
                                )
                            ),
                            10000,
                        ) || device.wait(Until.hasObject(useButton), 2000)
                    )
                    Thread.sleep(700) // Let the system picker finish its window transition.
                    device.executeShellCommand("screencap -p /data/local/tmp/v06-system-picker.png")
                    val use =
                        device.wait(Until.findObject(useButton), 10000)
                            ?: error("目录选择器未显示可用的授权按钮")
                    use.click()
                    device
                        .wait(
                            Until.findObject(
                                By.text(java.util.regex.Pattern.compile("(?i)allow|允许"))
                            ),
                            5000,
                        )
                        ?.click()
                    await("保存位置")
                    eventually("持久授权应保存") {
                        app.contentResolver.persistedUriPermissions.any {
                            it.uri == tree && it.isWritePermission && it.isReadPermission
                        }
                    }
                    val existing = DocumentDownloads.create(app, tree, "测试目录/子目录/download.bin")
                    app.contentResolver.openOutputStream(existing)!!.use {
                        it.write("keep existing".toByteArray())
                    }
                    try {
                        device.executeShellCommand(
                            "screencap -p /data/local/tmp/v06-download-location.png"
                        )
                        await("开始下载").click()
                        eventually("应创建文档下载任务") {
                            app.transfers.state.value.any {
                                it.node.path == node.path && it.owner == app.session.accountId()
                            }
                        }
                        val task = app.transfers.state.value.last { it.node.path == node.path }
                        taskId = task.id
                        eventually("应直接写入文档") {
                            val t = app.transfers.get(task.id)!!
                            t.local.startsWith("content://") && t.done >= 32768
                        }
                        TransferWorker.pause(context, app.transfers, task.id)
                        Thread.sleep(600)
                        val partial = app.transfers.get(task.id)!!
                        val uri = Uri.parse(partial.local)
                        assertNotEquals("同名文件不可覆盖", existing, uri)
                        val length = DocumentDownloadTarget(app, uri).length()
                        assertTrue("暂停后所选目录应保留断点", length in 1 until bytes.size)
                        assertFalse(
                            java.io
                                .File(
                                    context.getExternalFilesDir(
                                        android.os.Environment.DIRECTORY_DOWNLOADS
                                    ),
                                    node.name,
                                )
                                .exists()
                        )
                        TransferWorker.enqueue(context, app.transfers, task.id)
                        eventually("下载应完成", 30000) {
                            app.transfers.get(task.id)?.status in setOf(DONE, ERROR)
                        }
                        val final = app.transfers.get(task.id)!!
                        assertEquals("下载失败：${final.error}", DONE, final.status)
                        assertEquals(partial.local, final.local)
                        assertArrayEquals(
                            bytes,
                            app.contentResolver.openInputStream(uri)!!.use { it.readBytes() },
                        )
                        assertEquals(
                            "keep existing",
                            app.contentResolver.openInputStream(existing)!!.bufferedReader().use {
                                it.readText()
                            },
                        )
                        assertTrue(
                            "继续下载必须请求实际文件断点",
                            fixture.seen.any {
                                it.requestUrl!!.encodedPath == "/payload" &&
                                    it.getHeader("Range") == "bytes=$length-"
                            },
                        )
                        val empty =
                            DocumentsContract.buildDocumentUriUsingTree(
                                tree,
                                DocumentsContract.getTreeDocumentId(tree) + "/测试目录/空目录",
                            )
                        val emptyExists =
                            app.contentResolver
                                .query(
                                    empty,
                                    arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE),
                                    null,
                                    null,
                                    null,
                                )
                                ?.use { c ->
                                    c.moveToFirst() &&
                                        c.getString(0) == DocumentsContract.Document.MIME_TYPE_DIR
                                } ?: false
                        assertTrue("文件夹下载应保留空目录", emptyExists)
                        assertEquals(PAUSED, partial.status)
                        lateinit var model: CloudModel
                        scenario.onActivity { a ->
                            model = ViewModelProvider(a)[CloudModel::class.java]
                            model.transferAction(partial, "pause")
                            assertEquals(DONE, app.transfers.get(task.id)?.status)
                            model.transferAction(partial, "remove")
                        }
                        eventually("已完成下载记录应已移除") {
                            var removed = false
                            ins.runOnMainSync {
                                removed = app.transfers.get(task.id) == null && !model.busy
                            }
                            removed
                        }
                        assertArrayEquals(
                            "使用旧快照移除已完成任务后必须保留 SAF 文档",
                            bytes,
                            app.contentResolver.openInputStream(uri)!!.use { it.readBytes() },
                        )
                        val incompleteUri =
                            DocumentDownloads.create(app, tree, "测试目录/子目录/unfinished.bin")
                        app.contentResolver.openOutputStream(incompleteUri)!!.use {
                            it.write("partial".toByteArray())
                        }
                        val incomplete =
                            Transfer(
                                upload = false,
                                node =
                                    Node(
                                        12,
                                        "/测试目录/子目录/unfinished.bin",
                                        "unfinished.bin",
                                        false,
                                        100,
                                    ),
                                local = incompleteUri.toString(),
                                treeUri = tree.toString(),
                                status = PAUSED,
                                done = 7,
                                total = 100,
                                owner = app.session.accountId(),
                            )
                        app.transfers.add(incomplete)
                        incompleteId = incomplete.id
                        scenario.onActivity { model.transferAction(incomplete, "remove") }
                        eventually("未完成下载记录应已移除") {
                            var removed = false
                            ins.runOnMainSync {
                                removed = app.transfers.get(incomplete.id) == null && !model.busy
                            }
                            removed
                        }
                        val incompleteExists =
                            runCatching {
                                app.contentResolver.openInputStream(incompleteUri)?.use { true }
                                    ?: false
                            }
                                .getOrDefault(false)
                        assertFalse("未完成下载移除应清理 SAF 文档", incompleteExists)
                    } finally {
                        if (taskId.isNotBlank()) {
                            TransferWorker.pause(context, app.transfers, taskId)
                            app.transfers.remove(taskId)
                        }
                        if (incompleteId.isNotBlank()) app.transfers.remove(incompleteId)
                        runCatching {
                            DocumentsContract.deleteDocument(
                                app.contentResolver,
                                DocumentDownloads.createDirectory(app, tree, "测试目录"),
                            )
                        }
                        runCatching {
                            app.contentResolver.releasePersistableUriPermission(
                                tree,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        context
                            .getSharedPreferences("settings", 0)
                            .edit()
                            .remove("downloadTree")
                            .remove("downloadFolderName")
                            .commit()
                    }
                }
            }
    }

    @Test
    fun videoStartsLandscapeWithoutMetadataPrefetchAndTracksAdjustOrientation() {
        var video = ins.context.assets.open("landscape.mp4").use { it.readBytes() }
        var gate = CountDownLatch(1)
        var requested = CountDownLatch(1)
        Fixture { r, base ->
            when (r.requestUrl!!.encodedPath) {
                "/api/filemetas" -> {
                    requested.countDown()
                    if (!gate.await(30, TimeUnit.SECONDS)) MockResponse().setResponseCode(504)
                    else json("""{"errno":0,"info":[{"dlink":"$base/video.mp4"}]}""")
                }
                "/video.mp4" ->
                    MockResponse()
                        .setHeader("Content-Type", "video/mp4")
                        .setBody(Buffer().write(video))
                else -> MockResponse().setResponseCode(404)
            }
        }
            .use { fixture ->
                for (landscape in listOf(true, false)) {
                    video =
                        ins.context.assets
                            .open(if (landscape) "landscape.mp4" else "portrait.mp4")
                            .use { it.readBytes() }
                    val node =
                        Node(
                            if (landscape) 1001 else 1002,
                            "/${if (landscape) "横屏" else "竖屏"}.mp4",
                            "方向测试.mp4",
                            false,
                            video.size.toLong(),
                            category = 1,
                        )
                    gate = CountDownLatch(1)
                    requested = CountDownLatch(1)
                    fixture.seen.clear()
                    var controller: MediaController? = null
                    try {
                        ActivityScenario.launch<PlayerActivity>(
                                Intent(context, PlayerActivity::class.java)
                                    .putExtra("node", node.json().toString())
                            )
                            .use { scenario ->
                                assertTrue("播放器应先打开并在后台请求线路", requested.await(8, TimeUnit.SECONDS))
                                scenario.onActivity { a ->
                                    assertEquals(
                                        "线路尚未返回时已横屏加载",
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                                        a.requestedOrientation,
                                    )
                                }
                                assertFalse(
                                    "加载前不能预取视频元数据",
                                    fixture.seen.any {
                                        it.requestUrl!!.encodedPath == "/video.mp4"
                                    },
                                )
                                gate.countDown()
                                lateinit var future:
                                    com.google.common.util.concurrent.ListenableFuture<
                                        MediaController
                                    >
                                ins.runOnMainSync {
                                    future =
                                        MediaController.Builder(
                                                context,
                                                SessionToken(
                                                    context,
                                                    ComponentName(
                                                        context,
                                                        PlaybackService::class.java,
                                                    ),
                                                ),
                                            )
                                            .buildAsync()
                                }
                                controller = future.get(10, TimeUnit.SECONDS)
                                eventually("应实际解码并按轨道方向旋转") {
                                    var good = false
                                    scenario.onActivity { a ->
                                        good =
                                            controller!!.videoSize.width > 0 &&
                                                a.requestedOrientation ==
                                                    if (landscape)
                                                        ActivityInfo
                                                            .SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                    else
                                                        ActivityInfo
                                                            .SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    }
                                    good
                                }
                                assertEquals(
                                    "每个视频只进行一次线路探测",
                                    1,
                                    fixture.seen.count {
                                        it.requestUrl!!.encodedPath == "/video.mp4" &&
                                            it.getHeader("Range") == "bytes=0-4095"
                                    },
                                )
                            }
                    } finally {
                        gate.countDown()
                        ins.runOnMainSync { controller?.release() }
                        context.stopService(Intent(context, PlaybackService::class.java))
                    }
                }
            }
    }
}
