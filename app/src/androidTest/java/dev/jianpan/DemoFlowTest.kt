package dev.jianpan

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudModel
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** UI fixtures are injected only by this test APK, never bundled into production. */
@RunWith(AndroidJUnit4::class)
class DemoFlowTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context
        get() = instrumentation.targetContext

    private val device
        get() = UiDevice.getInstance(instrumentation)

    private fun await(text: String): UiObject2 =
        device.wait(Until.findObject(By.text(text)), 10000) ?: throw AssertionError("未显示：$text")

    @Test
    fun homeTransferSettingsAndSearchHistory() {
        context
            .getSharedPreferences("settings", 0)
            .edit()
            .putString("history", "[\"旅行\",\"会议\",\"课程\"]")
            .commit()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { a ->
            ViewModelProvider(a)[CloudModel::class.java].apply {
                account =
                    Account(
                        "界面测试账号",
                        "",
                        2,
                        2L * 1024 * 1024 * 1024,
                        10L * 1024 * 1024 * 1024,
                        "fixture",
                    )
                files =
                    listOf(
                        Node(1, "/资料", "资料", true),
                        Node(2, "/风景.mp4", "风景.mp4", false, 102400, 1731000000, 1),
                        Node(3, "/封面.png", "封面.png", false, 3400, 1731000000, 3),
                    )
            }
        }
        await("首页")
        await("传输")
        await("设置")
        await("风景.mp4")
        device.findObject(By.desc("搜索文件")).click()
        await("搜索历史")
        device.findObject(By.desc("删除历史 旅行")).click()
        assertTrue(device.wait(Until.gone(By.desc("删除历史 旅行")), 3000))
        await("管理").click()
        await("全选").click()
        await("删除 2").click()
        assertTrue(device.wait(Until.gone(By.text("搜索历史")), 3000))
        device.findObject(By.desc("关闭搜索")).click()
        await("设置").click()
        await("界面测试账号")
        assertTrue(device.hasObject(By.textContains("会员用户")))
        device.takeScreenshot(File(context.getExternalFilesDir(null), "settings-test.png"))
        await("传输").click()
        await("进行中 (0)")
        await("已完成 (0)")
        await("错误 (0)")
        scenario.close()
    }

    @Test
    fun deepLinkOpensShareDialog() {
        val scenario =
            ActivityScenario.launch<MainActivity>(
                Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse("https://pan.baidu.com/s/1abcdef?pwd=a1b2"))
            )
        await("打开百度网盘分享")
        await("提取码（可留空）")
        await("官方页面")
        device.pressBack()
        scenario.close()
    }

    @Test
    fun transferQueueShowsPausedErrorAndCompleted() {
        val app = context.applicationContext as CloudApp
        app.transfers.state.value.forEach { app.transfers.remove(it.id) }
        val sample =
            File(
                    context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "test.txt",
                )
                .apply {
                    parentFile?.mkdirs()
                    writeText("verified test")
                }
        val pause =
            Transfer(
                upload = false,
                node = Node(5, "/paused.zip", "paused.zip", false, 1000),
                local = "${sample.parent}/paused.zip",
                status = PAUSED,
                done = 500,
                total = 1000,
            )
        val fail =
            Transfer(
                upload = true,
                node = Node(6, "/failed.zip", "failed.zip", false, 100),
                local = "none",
                status = ERROR,
                error = "测试网络错误",
            )
        val done =
            Transfer(
                upload = false,
                node = Node(7, "/test.txt", "test.txt", false, sample.length()),
                local = sample.absolutePath,
                status = DONE,
                done = sample.length(),
                total = sample.length(),
            )
        listOf(pause, fail, done).forEach(app.transfers::add)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        await("传输").click()
        await("paused.zip")
        await("继续")
        await("错误 (1)").click()
        await("测试网络错误")
        await("重试")
        await("已完成 (1)").click()
        await("test.txt")
        await("导出到设备")
        scenario.close()
        listOf(pause, fail, done).forEach { app.transfers.remove(it.id) }
        sample.delete()
    }

    @Test
    fun tabletKeepsCompactFileBrowserAndHiddenTools() {
        device.executeShellCommand("wm size 2560x1600")
        device.executeShellCommand("wm density 240")
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            scenario.onActivity { a ->
                ViewModelProvider(a)[CloudModel::class.java].apply {
                    account = Account("平板界面测试", "", 0, 1024, 10000, "fixture")
                    files =
                        listOf(
                            Node(1, "/资料", "资料", true),
                            Node(2, "/平板视频.mp4", "平板视频.mp4", false, 102400, 1731000000, 1),
                        )
                }
            }
            await("平板视频.mp4")
            assertFalse(device.hasObject(By.text("新建文件夹")))
            assertFalse(device.hasObject(By.text("视频")))
            device.findObject(By.desc("更多操作")).click()
            await("筛选文件类型")
            await("新建文件夹")
            assertFalse(device.hasObject(By.text("播放本地音视频")))
            device.pressBack()
            await("首页")
            await("传输")
            await("设置")
            device.executeShellCommand("screencap -p /data/local/tmp/jianpan-030-tablet.png")
        } finally {
            scenario?.close()
            device.executeShellCommand("wm size reset")
            device.executeShellCommand("wm density reset")
        }
    }

    @Test
    fun compactBarsCollapseAndFileToolsLiveInMenu() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { a ->
            ViewModelProvider(a)[CloudModel::class.java].apply {
                account = Account("布局测试", "", 0, 100, 1000, "fixture")
                files =
                    (1..80).map { Node(it.toLong(), "/测试文件$it.mp4", "测试文件$it.mp4", false, 1000) }
            }
        }
        try {
            await("测试文件1.mp4")
            assertFalse(device.hasObject(By.text("新建文件夹")))
            assertFalse(device.hasObject(By.text("视频")))
            val search = device.findObject(By.desc("搜索文件"))
            val density = context.resources.displayMetrics.density
            assertTrue("顶栏动作区应保持48dp", search.visibleBounds.height() / density <= 49)
            val beforeBottom = await("首页").visibleBounds.top
            assertTrue("底栏文字应靠近底部", (device.displayHeight - beforeBottom) / density < 90)
            device.executeShellCommand("screencap -p /data/local/tmp/jianpan-030-phone.png")
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                device.displayWidth / 2,
                device.displayHeight / 4,
                30,
            )
            device.waitForIdle()
            assertTrue("上滑应隐藏顶栏", device.wait(Until.gone(By.desc("搜索文件")), 3000))
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight / 3,
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                30,
            )
            assertNotNull(device.wait(Until.findObject(By.desc("搜索文件")), 3000))
            device.findObject(By.desc("更多操作")).click()
            await("筛选文件类型").click()
            await("视频")
            await("图片").click()
            assertTrue(device.wait(Until.gone(By.text("测试文件1.mp4")), 3000))
            val moreAfterFilter = device.wait(Until.findObject(By.desc("更多操作")), 5000)
            if (moreAfterFilter == null) {
                device.takeScreenshot(
                    File(context.getExternalFilesDir(null), "filter-toolbar-failure.png")
                )
                device.dumpWindowHierarchy(
                    File(context.getExternalFilesDir(null), "filter-toolbar-failure.xml")
                )
                error("筛选后工具栏未显示")
            }
            moreAfterFilter.click()
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("排序方式")), 10000))
            await("新建文件夹")
            await("上传文件")
            assertFalse(device.hasObject(By.text("播放本地音视频")))
            device.pressBack()
            await("设置").click()
            assertFalse(device.hasObject(By.text("播放本地音视频")))
        } finally {
            scenario.close()
        }
    }
}
