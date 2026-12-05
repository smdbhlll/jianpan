package dev.jianpan

import android.os.Build
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudModel
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** UI fixtures stay in the test APK. No production session or remote account is used. */
@RunWith(AndroidJUnit4::class)
class UiRefreshTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private lateinit var previous: String
    private lateinit var profile: AccountProfile
    private lateinit var theme: ThemeMode
    private val tasks = mutableListOf<Transfer>()
    private val longName = "旅行影像与年度回忆合集_包含照片视频与行程记录_2026年秋季完整版.mp4"
    private val nodes
        get() =
            listOf(
                Node(1, "/1", "工作资料", true),
                Node(2, "/2", "旅行相册", true),
                Node(3, "/3", longName, false, 2147483648L, 1794000000),
                Node(4, "/4", "夜间电台.flac", false, 28672000, 1794000000),
                Node(5, "/5", "山间清晨.jpg", false, 6240000, 1794000000),
                Node(6, "/6", "项目笔记.pdf", false, 428000, 1794000000),
            )

    @Before
    fun prepare() {
        Configurator.getInstance().waitForIdleTimeout = 200
        previous = app.profile.id
        theme = app.themeMode
        ins.runOnMainSync {
            profile = app.profiles.add(CloudProvider.CLOUD115)
            app.activateProfile(profile.id)
            app.setTheme(ThemeMode.LIGHT)
        }
        app.session.importCookie("UID=80008_A1; CID=ui-fixture; SEID=ui-fixture")
        app.session.bindAccount("115:80008")
        val fixture =
            object : CloudApi by PanApi(app.http) {
                override fun reset() {}

                override fun account() =
                    Account(
                        "林间的云",
                        "",
                        1,
                        286L * 1024 * 1024 * 1024,
                        2L * 1024 * 1024 * 1024 * 1024,
                        "115:80008",
                    )

                override fun list(path: String) = if (path == "/") nodes else emptyList()

                override fun listProgressive(path: String, progress: (List<Node>) -> Unit) =
                    list(path).also(progress)
            }
        app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, fixture)
    }

    @After
    fun cleanup() {
        tasks.forEach { app.transfers.remove(it.id) }
        device.executeShellCommand("settings put system font_scale 1.0")
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
        ins.runOnMainSync {
            app.activateProfile(previous)
            app.setTheme(theme)
            SessionStore(app, profile.provider, profile.sessionStorage).clear()
            app.profiles.remove(profile.id)
        }
    }

    private fun text(label: String): UiObject2 {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        return device.wait(Until.findObject(By.text(label)), 15000) ?: error("未显示 $label")
    }

    private fun desc(label: String): UiObject2 =
        device.wait(Until.findObject(By.desc(label)), 10000) ?: error("未显示 $label")

    private fun tab(label: String) {
        repeat(3) {
            if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            val item =
                device.wait(Until.findObjects(By.text(label)), 5000)?.maxByOrNull {
                    it.visibleBounds.bottom
                }
                    ?: run {
                        shot("navigation-missing")
                        error("未显示导航 $label")
                    }
            item.parent.click()
            if (device.wait(Until.hasObject(By.selected(true).hasDescendant(By.text(label))), 1500))
                return
        }
        shot("navigation-failure")
        error("导航未切换到 $label")
    }

    private fun shot(name: String) {
        Thread.sleep(350) // Let theme/menu transitions finish before collecting visual evidence.
        device.waitForIdle()
        val out = File(app.getExternalFilesDir(null), "ui-refresh").apply { mkdirs() }
        device.takeScreenshot(File(out, "$name.png"))
        device.dumpWindowHierarchy(File(out, "$name.xml"))
    }

    private fun assertVisibleWithinScreen(item: UiObject2) {
        val bounds = item.visibleBounds
        assertFalse(bounds.isEmpty)
        assertTrue(bounds.left >= 0 && bounds.right <= device.displayWidth)
        assertTrue(bounds.top >= 0 && bounds.bottom <= device.displayHeight)
    }

    @Test
    fun navigationRetargetsWithoutMovingTouchAreas() {
        ActivityScenario.launch(MainActivity::class.java).use {
            text("工作资料")
            val labels = listOf("首页", "资源搜索", "传输", "设置")
            fun navigationTab(label: String): UiObject2 =
                device.findObjects(By.text(label)).maxByOrNull { it.visibleBounds.bottom }?.parent
                    ?: error("未显示导航 $label")
            val bounds = labels.associateWith { navigationTab(it).visibleBounds }
            listOf("设置", "传输", "资源搜索", "首页", "传输").forEach { label ->
                val area = bounds.getValue(label)
                device.click(area.centerX(), area.centerY())
            }
            assertTrue(device.wait(Until.hasObject(By.selected(true).hasDescendant(By.text("传输"))), 5000))
            labels.forEach { label ->
                val item = navigationTab(label)
                assertEquals(label == "传输", item.isSelected)
                assertEquals(bounds.getValue(label), item.visibleBounds)
            }
        }
    }

    @Test
    fun fileSelectionThemesAndSettingsRemainUsable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            text("工作资料")
            text("6 项")
            val name = text(longName)
            assertTrue(
                "长文件名应显示两行",
                name.visibleBounds.height() > text("项目笔记.pdf").visibleBounds.height() * 1.5,
            )
            shot("files-light")
            text("工作资料").longClick()
            text("已选 1 项")
            assertFalse(device.hasObject(By.text("首页")))
            assertNotNull(device.findObject(By.desc("已选文件删除")))
            shot("selection-light")
            desc("退出多选").click()
            shot("selection-cancelled")
            tab("设置")
            text("林间的云")
            shot("settings-light")
            text("主题模式").click()
            text("暗").click()
            assertEquals(ThemeMode.DARK, app.themeMode)
            shot("settings-dark")
            tab("首页")
            text("工作资料")
            shot("files-dark")
            scenario.recreate()
            text("工作资料")
            assertEquals(ThemeMode.DARK, app.themeMode)
            assertNotNull(device.findObject(By.selected(true).hasDescendant(By.text("首页"))))
        }
    }

    @Test
    fun selectionReusesTopBarAndInvertsOnlyDisplayedItems() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: CloudModel
            scenario.onActivity { model = ViewModelProvider(it)[CloudModel::class.java] }
            fun assertSelection(expected: Set<String>) {
                scenario.onActivity {
                    assertEquals("当前列表：${model.sortedFiles().map { it.path }}", expected, model.selected)
                }
            }

            val deadline = System.currentTimeMillis() + 10000
            while (true) {
                var ready = false
                scenario.onActivity { ready = !model.busy && !model.listingLoading && model.files.size == 6 }
                if (ready) break
                check(System.currentTimeMillis() < deadline) { "文件列表未完成初次加载" }
                Thread.sleep(80)
            }
            val originalBounds = text("工作资料").visibleBounds
            val titleBounds = text("我的网盘").visibleBounds
            text("工作资料").longClick()
            val countBounds = text("已选 1 项").visibleBounds
            assertTrue(countBounds.top < titleBounds.bottom)
            assertEquals(originalBounds, text("工作资料").visibleBounds)
            assertFalse(device.hasObject(By.text("我的网盘")))
            assertSelection(setOf("/1"))

            text("反选").click()
            assertSelection(setOf("/2", "/3", "/4", "/5", "/6"))
            try {
                text("已选 5 项")
            } catch (failure: IllegalStateException) {
                shot("inversion-count-missing")
                throw failure
            }
            text("全选").click()
            text("已选 6 项")
            assertSelection(nodes.map { it.path }.toSet())
            text("反选").click()
            text("我的网盘")
            assertSelection(emptySet())

            desc("筛选文件类型").click()
            text("其他").click()
            text("项目笔记.pdf").longClick()
            text("全选").click()
            assertSelection(setOf("/6"))
            text("反选").click()
            text("我的网盘")
            assertSelection(emptySet())

            desc("筛选文件类型").click()
            text("全部").click()
            text("工作资料").click()
            text("文件夹为空")
            desc("跳转目录").click()
            text("全部文件").click()
            text("工作资料")
        }
    }

    @Test
    fun unknownTransferSizeAndSelectedCategorySurviveRecreation() {
        tasks +=
            Transfer(
                upload = true,
                node = Node(11, "/11", "等待确认大小.zip", false),
                local = "",
                owner = app.session.accountId(),
                status = RUNNING,
                total = 0,
            )
        tasks +=
            Transfer(
                upload = false,
                node = Node(12, "/12", "旅行影像.mp4", false, 1000),
                local = "",
                owner = app.session.accountId(),
                status = PAUSED,
                done = 420,
                total = 1000,
            )
        tasks +=
            Transfer(
                upload = false,
                node = Node(13, "/13", "项目归档.zip", false, 1000),
                local = "",
                owner = app.session.accountId(),
                status = ERROR,
                error = "连接已中断，请重试",
            )
        tasks.forEach(app.transfers::add)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            text("工作资料")
            tab("传输")
            text("等待确认大小.zip")
            text("0 B · 大小未知")
            text("42%")
            assertFalse("未知大小不能显示为 0%", device.hasObject(By.text("0%")))
            assertNotNull(device.findObject(By.desc("移除 等待确认大小.zip")))
            shot("transfers-light")
            text("错误 (1)").click()
            text("连接已中断，请重试")
            text("重试")
            scenario.recreate()
            text("连接已中断，请重试")
            assertTrue(device.hasObject(By.selected(true).hasDescendant(By.text("错误 (1)"))))
            ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
            shot("transfers-error-dark")
            device.findObject(By.desc("移除 项目归档.zip")).click()
            text("移除传输记录？")
            text("取消").click()
            text("项目归档.zip")
        }
    }

    @Test
    fun narrowScreenLargeTextAndTabletKeepControlsVisible() {
        device.executeShellCommand("wm size 720x1560")
        device.executeShellCommand("wm density 320")
        device.executeShellCommand("settings put system font_scale 1.5")
        ActivityScenario.launch(MainActivity::class.java).use {
            text("工作资料")
            assertVisibleWithinScreen(text(longName))
            for (label in listOf("首页", "资源搜索", "传输", "设置")) assertVisibleWithinScreen(text(label))
            shot("files-large-text")
            tab("设置")
            text("林间的云")
            assertVisibleWithinScreen(text("主题模式"))
            text("主题模式").click()
            text("暗").click()
            shot("settings-large-text")
        }
        device.executeShellCommand("settings put system font_scale 1.0")
        device.executeShellCommand("wm size 1600x1200")
        device.executeShellCommand("wm density 160")
        ActivityScenario.launch(MainActivity::class.java).use {
            text("工作资料")
            val card = device.findObject(By.clickable(true).hasDescendant(By.text("工作资料")))!!
            assertTrue("平板上的内容应限制宽度", card.visibleBounds.width() <= 840)
            assertTrue(
                "平板上的内容应居中",
                kotlin.math.abs(
                    card.visibleBounds.centerX() - (device.displayWidth + text("首页").parent.visibleBounds.right) / 2
                ) < 32,
            )
            shot("files-tablet")
            tab("设置")
            text("林间的云")
            shot("settings-tablet")
        }
    }
}
