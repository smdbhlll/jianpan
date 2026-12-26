package dev.jianpan

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveFusionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as CloudApp
    private val device = UiDevice.getInstance(instrumentation)
    private val deleted = CopyOnWriteArrayList<String>()
    private val settings = app.getSharedPreferences("settings", 0)
    private val savedFileScope = settings.getString("fileDriveSource", null)
    private val savedSearchScope = settings.getString("searchDriveSource", null)

    @Before
    fun resetScopes() {
        settings.edit().remove("fileDriveSource").remove("searchDriveSource").apply()
    }

    @After
    fun restoreScopes() {
        settings.edit().putString("fileDriveSource", savedFileScope).putString("searchDriveSource", savedSearchScope).apply()
    }

    private fun fixture(profile: AccountProfile) {
        val baidu = profile.provider == CloudProvider.BAIDU
        val accountName = if (baidu) "百度测试用户" else "115 测试用户"
        instrumentation.runOnMainSync {
            app.profiles.rename(profile.id, accountName)
            app.activateProfile(profile.id)
        }
        val provider = app.profile.provider.id
        val identity = if (baidu) "9123001" else "115:9123002"
        app.session.importCookie(if (baidu) "BDUSS=fixture-cloud" else "UID=9123002_A1; CID=fixture; SEID=fixture")
        app.session.bindAccount(identity)
        val entries = listOf("照片归档", "海边日落.mp4", "读书笔记.pdf", "旅行照片.jpg", "音乐.flac", "源文件.zip").mapIndexed { index, name ->
            Node(index.toLong() + 1, "/${index + 1}", name, index == 0, 2_420_520, 1788108000, provider = provider)
        }
        val adapter = object : CloudApi by PanApi(app.http) {
            override fun withClient(client: OkHttpClient): CloudApi = this
            override fun account() = Account(accountName, "", 1, if (baidu) 1200000000 else 3600000000, 5000000000, identity)
            override fun listProgressive(path: String, progress: (List<Node>) -> Unit) = list(path).also(progress)
            override fun list(path: String) = if (path == "/") entries else entries.drop(1)
            override fun search(keyword: String, directory: String) = list(directory).filter { it.name.contains(keyword) }
            override fun openShare(link: ShareLink, password: String): ShareListing {
                check(link.provider.id == provider && password == "xy12")
                return ShareListing(link, "fixture", identity, entries)
            }
            override fun manage(operation: String, files: List<Node>, destination: String, newName: String) {
                check(operation == "delete" && files.all { it.provider == provider })
                deleted.add(provider)
            }
        }
        app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, adapter)
    }

    private fun await(text: String) = device.wait(Until.findObject(By.text(text)), 15000) ?: error("找不到：$text")

    private fun action(description: String) = device.wait(Until.findObject(By.desc(description)), 10000)
        ?: error("找不到：$description")

    @Test
    fun downloadNoticeStaysBesideAddButton() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: CloudModel
            scenario.onActivity {
                model = ViewModelProvider(it)[CloudModel::class.java]
                model.openPage(FILES)
            }
            val button = action("更多操作").visibleBounds
            val notice = DownloadNotice(12345)
            scenario.onActivity { model.notice = notice }
            val feedback = await(notice.message)
            device.waitForIdle(700)
            val bounds = feedback.visibleBounds
            device.takeScreenshot(File(app.getExternalFilesDir(null), "download-notice.png"))
            assertTrue("$bounds / $button", bounds.right < button.left)
            assertTrue("$bounds / $button", kotlin.math.abs(bounds.centerY() - button.centerY()) <= 2)
            assertTrue(bounds.height() < button.height())
        }
    }

    @Test
    fun homeShareDetectsProviderAndRoutesToItsAccount() {
        val original = app.profile.id
        val primary = app.profiles.add(CloudProvider.BAIDU)
        val secondary = app.profiles.add(CloudProvider.CLOUD115)
        try {
            fixture(primary)
            fixture(secondary)
            ActivityScenario.launch(MainActivity::class.java).use {
                await("打开分享").click()
                await("打开并读取")
                val input = device.findObjects(By.clazz("android.widget.EditText")).first()
                input.text = "https://115cdn.com/s/fixture?password=aa22"
                await("打开 115 分享")
                input.text = "https://pan.baidu.com/s/1fixture 提取码：xy12"
                await("打开百度网盘分享")
                await("打开并读取").click()
                await("分享内容")
                assertEquals(primary.id, app.profile.id)
            }
        } finally {
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(primary.id)
                app.removeAccount(secondary.id)
            }
        }
    }

    @Test
    fun favoritesPersistAndRecentRemovalLeavesFilesIntact() {
        val original = app.profile.id
        val profile = app.profiles.add(CloudProvider.BAIDU)
        try {
            fixture(profile)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("最近访问")
                assertFalse(device.hasObject(By.desc("切换网盘")))
                assertFalse(device.hasObject(By.text("视频")))
                await("文件").click()
                action("收藏 照片归档").click()
                action("取消收藏 照片归档")
                action("收藏 海边日落.mp4").click()
                action("取消收藏 海边日落.mp4")
                scenario.onActivity {
                    val fusion = ViewModelProvider(it)[CloudModel::class.java].fusion
                    fusion.visit(Node(21, "/21", "文件夹.mp4", true))
                    fusion.visit(Node(22, "/22", "压缩包.zip", false))
                    fusion.visit(Node(23, "/23", "笔记.txt", false))
                    assertEquals(listOf("笔记.txt"), fusion.recents().map { node -> node.name })
                    fusion.visit(Node(24, "/24", "照片.jpg", false))
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("笔记.txt")
                assertFalse(device.hasObject(By.desc("删除选中的访问记录")))
                await("笔记.txt").longClick()
                await("已选 1 项")
                device.pressBack()
                await("最近访问")
                assertFalse(device.hasObject(By.desc("删除选中的访问记录")))
                action("最近访问切换为网格").click()
                action("最近访问切换为列表")
                await("照片.jpg").longClick()
                await("已选 1 项")
                await("笔记.txt").click()
                await("已选 2 项")
                val delete = action("删除选中的访问记录")
                assertTrue(delete.visibleCenter.x < action("隐藏最近访问").visibleCenter.x)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "recent-selected.png"))
                delete.click()
                await("还没有访问记录")
                action("最近访问切换为列表").click()
                await("收藏").click()
                action("返回首页")
                action("取消收藏 海边日落.mp4").click()
                assertTrue(device.wait(Until.gone(By.text("海边日落.mp4")), 3000))
                await("照片归档").click()
                await("根目录")
                scenario.onActivity {
                    val model = ViewModelProvider(it)[CloudModel::class.java]
                    assertEquals("/1", model.path)
                    assertTrue(model.fusion.recents().isEmpty())
                    assertTrue(model.fusion.favorites().single().directory)
                    assertTrue(deleted.isEmpty())
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(profile.id)
            }
        }
    }

    @Test
    fun fileMenuUsesLongPressAndProgressSpansRow() {
        val original = app.profile.id
        val profile = app.profiles.add(CloudProvider.BAIDU)
        try {
            fixture(profile)
            val video = app.api.list("/").first { it.video }
            val history = requireNotNull(app.playbackHistory.open(app.session.accountId(), video))
            instrumentation.runOnMainSync { history.record(4000, 10000, completed = false) }
            ActivityScenario.launch(MainActivity::class.java).use {
                await("文件").click()
                await("根目录")
                device.waitForIdle(1500)
                assertFalse(device.hasObject(By.descStartsWith("文件操作 ")))
                val track = action("播放进度").visibleBounds
                assertTrue(track.left < action("文件类型 ${video.name}").visibleCenter.x)
                assertTrue(track.right > action("收藏 ${video.name}").visibleCenter.x)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "compact-files.png"))
                await(video.name).longClick()
                await("详细信息")
                await("多选").click()
                await("已选 1 项")
                await("照片归档").click()
                await("已选 2 项")
                device.pressBack()
                action("收藏 照片归档")
            }
        } finally {
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(profile.id)
            }
        }
    }

    @Test
    fun hiddenRecentsSurviveReopeningAndKeepNewVisits() {
        val original = app.profile.id
        val profile = app.profiles.add(CloudProvider.BAIDU)
        val previous = settings.getBoolean("recentHidden", false)
        settings.edit().putBoolean("recentHidden", false).apply()
        try {
            fixture(profile)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    ViewModelProvider(it)[CloudModel::class.java].fusion.visit(Node(41, "/41", "上次访问.txt", false))
                }
                await("上次访问.txt")
                action("隐藏最近访问").click()
                action("显示最近访问")
                assertFalse(device.hasObject(By.text("上次访问.txt")))
                assertFalse(device.hasObject(By.text("还没有访问记录")))
                scenario.onActivity {
                    ViewModelProvider(it)[CloudModel::class.java].fusion.visit(Node(42, "/42", "新访问.txt", false))
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                val show = action("显示最近访问")
                assertFalse(device.hasObject(By.text("新访问.txt")))
                show.click()
                await("新访问.txt")
                await("上次访问.txt")
            }
        } finally {
            settings.edit().putBoolean("recentHidden", previous).apply()
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(profile.id)
            }
        }
    }

    @Test
    fun compactHeaderAndIndependentRecentViews() {
        val original = app.profile.id
        val primary = app.profiles.add(CloudProvider.BAIDU)
        val secondary = app.profiles.add(CloudProvider.CLOUD115)
        val previous = settings.getBoolean("recentGridView", false)
        settings.edit().putBoolean("recentGridView", false).apply()
        try {
            fixture(secondary)
            fixture(primary)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: CloudModel
                scenario.onActivity {
                    model = ViewModelProvider(it)[CloudModel::class.java]
                    listOf("短片.mp4", "旅行照片.jpg", "读书笔记.txt").forEachIndexed { index, name ->
                        model.fusion.visit(Node(index + 1L, "/${index + 1}", name, false, 2420520))
                    }
                }
                val filesGrid = model.grid
                await("读书笔记.txt")
                await("115 网盘").click()
                await("根目录")
                scenario.onActivity {
                    assertEquals(FILES, model.page)
                    assertEquals(CloudProvider.CLOUD115, model.fusion.source)
                    assertTrue(requireNotNull(model.pageOrigin).x > device.displayWidth / 2)
                }
                await("首页").click()
                await("读书笔记.txt")
                device.waitForIdle(1500)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "recent-list.png"))
                action("最近访问切换为网格").click()
                action("最近访问切换为列表")
                scenario.onActivity {
                    assertTrue(model.recentGrid)
                    assertTrue(settings.getBoolean("recentGridView", false))
                    assertEquals(filesGrid, model.grid)
                }
                device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 25)
                device.waitForIdle(1500)
                assertTrue(kotlin.math.abs(await("短片.mp4").visibleCenter.x - device.displayWidth / 2) < device.displayWidth / 20)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "recent-grid.png"))
                action("最近访问切换为列表").click()
                action("最近访问切换为网格")
                await("文件").click()
                await("根目录")
                device.waitForIdle(1500)
                val avatar = action("账号设置")
                assertFalse(device.hasObject(By.desc("切换网盘")))
                val search = action("搜索文件")
                val title = device.findObjects(By.text("文件")).minBy { it.visibleBounds.top }
                assertTrue(search.visibleBounds.contains(search.visibleCenter.x, title.visibleCenter.y))
                assertTrue(search.visibleCenter.x in title.visibleBounds.right..avatar.visibleBounds.left)
                avatar.click()
                await("添加网盘")
                scenario.onActivity { assertEquals(SETTINGS, model.page) }
                action("账号头像，切换网盘").click()
                await("账号与网盘")
                await("115 测试用户").click()
                device.waitForIdle(1500)
                scenario.onActivity {
                    assertEquals(secondary.id, app.profile.id)
                    assertEquals(CloudProvider.CLOUD115, model.fusion.source)
                }
            }
        } finally {
            settings.edit().putBoolean("recentGridView", previous).apply()
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(primary.id)
                app.removeAccount(secondary.id)
            }
        }
    }

    @Test
    fun samePathRemainsDistinctAcrossProviders() {
        val original = app.profile.id
        val primary = app.profiles.add(CloudProvider.BAIDU)
        val secondary = app.profiles.add(CloudProvider.CLOUD115)
        try {
            fixture(secondary)
            fixture(primary)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: CloudModel
                scenario.onActivity { model = ViewModelProvider(it)[CloudModel::class.java] }
                fun awaitCount(expected: Int) {
                    val deadline = android.os.SystemClock.uptimeMillis() + 10000
                    var count = 0
                    do {
                        scenario.onActivity { count = model.sortedFiles().size }
                        if (count == expected) break
                        Thread.sleep(80)
                    } while (android.os.SystemClock.uptimeMillis() < deadline)
                    assertEquals(expected, count)
                    device.waitForIdle(1500)
                }
                await("文件").click()
                awaitCount(12)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "files.png"))
                scenario.onActivity {
                    val visible = model.sortedFiles()
                    assertEquals(12, visible.size)
                    assertTrue(visible.take(2).all { it.directory })
                }
                val initialTop = action("选择网盘").visibleCenter.y
                val center = device.displayWidth / 2
                device.swipe(center, device.displayHeight * 2 / 3, center, device.displayHeight / 3, 25)
                device.waitForIdle(1500)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "collapsed.png"))
                assertTrue(action("选择网盘").visibleCenter.y < initialTop)
                device.swipe(center, device.displayHeight / 3, center, device.displayHeight / 2, 25)
                device.waitForIdle(1500)
                action("搜索文件")
                action("选择网盘").click()
                await("115 网盘").click()
                awaitCount(6)
                scenario.onActivity { assertEquals(CloudProvider.CLOUD115, model.fusion.source) }
                assertEquals("115", settings.getString("fileDriveSource", null))
                await("照片归档").click()
                awaitCount(5)
                scenario.onActivity {
                    assertEquals(secondary.id, app.profile.id)
                    assertEquals("/1", model.path)
                    assertTrue(model.sortedFiles().all { node -> node.provider == "115" })
                }
                assertFalse(device.hasObject(By.text("全部")))
                await("根目录").click()
                awaitCount(6)
                scenario.onActivity { assertEquals(CloudProvider.CLOUD115, model.fusion.source) }
                action("选择网盘").click()
                await("全部网盘").click()
                awaitCount(12)
                scenario.onActivity {
                    assertNull(model.fusion.source)
                    model.beginSearch()
                    model.search("日落")
                }
                await("取消")
                awaitCount(2)
                scenario.onActivity {
                    model.selectDisplayedFiles()
                    assertEquals(2, model.selection().size)
                }
                await("已选 2 项")
                device.waitForIdle(1200)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "selection.png"))
                await("移动").click()
                await("暂不支持跨网盘同时执行此操作")
                await("删除").click()
                await("将同时删除百度网盘 1 项与 115 网盘 1 项。")
                await("删除").click()
                assertTrue(device.wait(Until.gone(By.text("已选 2 项")), 10000))
                assertEquals(setOf("baidu", "115"), deleted.toSet())
            }
        } finally {
            instrumentation.runOnMainSync {
                app.activateProfile(original)
                app.removeAccount(primary.id)
                app.removeAccount(secondary.id)
            }
        }
    }
}
