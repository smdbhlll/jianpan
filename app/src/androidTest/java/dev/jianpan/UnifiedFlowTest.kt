package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import dev.jianpan.transfer.*
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class UnifiedFlowTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun await(text: String): UiObject2 =
        device.wait(Until.findObject(By.text(text)), 15000)
            ?: run {
                val dump = File(app.getExternalFilesDir(null), "unified-failure.xml")
                device.dumpWindowHierarchy(dump)
                device.takeScreenshot(File(app.getExternalFilesDir(null), "unified-failure.png"))
                error("未显示 $text: ${dump.readText()}; profiles=${app.profiles.entries}")
            }

    private fun eventually(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(80)
        }
        assertTrue(message, condition())
    }

    private fun tab(label: String) {
        // Wait for the tab transition to finish instead of trusting a single injected tap.
        repeat(3) {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            val item =
                device.wait(Until.findObjects(By.text(label)), 10000)?.maxByOrNull {
                    it.visibleBounds.bottom
                } ?: error("未显示底栏 $label")
            item.parent.click()
            if (device.wait(Until.hasObject(By.selected(true).hasDescendant(By.text(label))), 1500))
                return
        }
        device.dumpWindowHierarchy(File(app.getExternalFilesDir(null), "unified-tab-failure.xml"))
        error("底栏未切换到 $label")
    }

    @Test
    fun switchesProvidersAndMultipleAccountsWithoutLosingEncryptedSessions() {
        Configurator.getInstance().waitForIdleTimeout = 200
        val original = app.profile.id
        val baidu = app.profiles.add(CloudProvider.BAIDU)
        val cloud115 = app.profiles.add(CloudProvider.CLOUD115)
        val another115 = app.profiles.add(CloudProvider.CLOUD115)
        val profiles = listOf(baidu, cloud115, another115)
        var task: Transfer? = null
        fun prepare(profile: AccountProfile, name: String, identity: String) {
            ins.runOnMainSync { app.activateProfile(profile.id) }
            val cookie =
                if (profile.provider == CloudProvider.BAIDU) "BDUSS=fixture-$identity"
                else "UID=${identity}_A1; CID=fixture-cid-$identity; SEID=fixture-seid-$identity"
            app.session.importCookie(cookie)
            app.session.bindAccount(
                if (profile.provider == CloudProvider.BAIDU) identity else "115:$identity"
            )
            app.profiles.rename(profile.id, name)
            val node = Node(10, "/10", "$name.txt", false, provider = profile.provider.id)
            val fixture =
                object : CloudApi by PanApi(app.http) {
                    override fun account() =
                        Account(
                            name,
                            "",
                            1,
                            1024,
                            4096,
                            if (profile.provider == CloudProvider.BAIDU) identity
                            else "115:$identity",
                        )

                    override fun list(path: String) = listOf(node)

                    override fun listProgressive(path: String, progress: (List<Node>) -> Unit) =
                        listOf(node).also(progress)
                }
            app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, fixture)
        }
        try {
            prepare(baidu, "百度测试用户", "1001")
            val baiduOwner = app.session.accountId()
            prepare(cloud115, "115测试用户甲", "2001")
            val first115Owner = app.session.accountId()
            prepare(another115, "115测试用户乙", "2002")
            ins.runOnMainSync { app.activateProfile(baidu.id) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("百度测试用户.txt")
                tab("设置")
                await("百度测试用户")
                fun select(name: String) {
                    await(app.profiles.active.name).click()
                    await("账号与网盘")
                    val list =
                        device.wait(Until.findObject(By.desc("账号列表")), 5000) ?: error("账号列表未就绪")
                    repeat(5) {
                        val row = device.findObject(By.text(name))
                        if (row != null && !row.visibleBounds.isEmpty) return@repeat
                        list.scroll(Direction.DOWN, .65f)
                    }
                    await(name).click()
                    assertTrue("账号菜单应在切换后关闭", device.wait(Until.gone(By.desc("账号列表")), 5000))
                    await(name)
                }
                val running =
                    Transfer(
                        upload = false,
                        node = Node(9, "/queued", "queued", false),
                        local = "",
                        owner = baiduOwner,
                        status = RUNNING,
                    )
                app.transfers.add(running)
                task = running
                select("115测试用户甲")
                assertEquals(PAUSED, app.transfers.get(running.id)?.status)
                assertEquals(first115Owner, app.session.accountId())
                tab("首页")
                await("115测试用户甲.txt")
                assertTrue(device.hasObject(By.text("磁力搜索")))
                tab("设置")
                await("115测试用户甲")
                select("115测试用户乙")
                assertNotEquals(first115Owner, app.session.accountId())
                select("百度测试用户")
                assertEquals(baiduOwner, app.session.accountId())
                assertFalse(device.hasObject(By.text("磁力搜索")))
                tab("首页")
                await("百度测试用户.txt")
                scenario.recreate()
                await("百度测试用户.txt")
                scenario.onActivity {
                    androidx.lifecycle
                        .ViewModelProvider(it)[dev.jianpan.ui.CloudModel::class.java]
                        .logout()
                }
                assertFalse(app.session.loggedIn())
                assertTrue(SessionStore(app, cloud115.provider, cloud115.sessionStorage).loggedIn())
                assertTrue(
                    SessionStore(app, another115.provider, another115.sessionStorage).loggedIn()
                )
                app.session.importCookie("BDUSS=fixture-1001")
                app.session.bindAccount("1001")
            }
            val reloaded = AccountProfiles(app)
            assertEquals(baidu.id, reloaded.active.id)
            profiles.forEach { profile ->
                val session = SessionStore(app, profile.provider, profile.sessionStorage)
                assertTrue(session.loggedIn())
                val allowed =
                    if (profile.provider == CloudProvider.BAIDU) "pan.baidu.com"
                    else "webapi.115.com"
                val denied =
                    if (profile.provider == CloudProvider.BAIDU) "webapi.115.com"
                    else "pan.baidu.com"
                assertTrue(session.header(allowed).isNotEmpty())
                assertEquals("", session.header(denied))
                val stored =
                    File(app.applicationInfo.dataDir, "shared_prefs/${profile.sessionStorage}.xml")
                        .readText()
                assertFalse("Cookie must stay encrypted", stored.contains("fixture-"))
            }
        } finally {
            task?.let { app.transfers.remove(it.id) }
            ins.runOnMainSync { app.activateProfile(original) }
            profiles.forEach {
                SessionStore(app, it.provider, it.sessionStorage).clear()
                app.profiles.remove(it.id)
            }
        }
    }

    @Test
    fun lightDarkAndSystemThemesRenderAndSurviveRecreation() {
        Configurator.getInstance().waitForIdleTimeout = 200
        device.executeShellCommand("cmd uimode night no")
        ins.runOnMainSync { app.setTheme(ThemeMode.SYSTEM) }
        fun backgroundIsDark(): Boolean {
            val bitmap = ins.uiAutomation.takeScreenshot() ?: error("No screenshot")
            val pixel = bitmap.getPixel(8, bitmap.height / 2)
            bitmap.recycle()
            return (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3 < 90
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("设置").click()
                fun choose(mode: String) {
                    await("主题模式").click()
                    await(mode).click()
                    device.waitForIdle()
                }
                choose("暗")
                eventually("暗模式应该呈现深色背景") { backgroundIsDark() }
                scenario.recreate()
                await("主题模式")
                assertEquals(ThemeMode.DARK, app.themeMode)
                assertTrue(backgroundIsDark())
                choose("白")
                eventually("白模式应该呈现浅色背景") { !backgroundIsDark() }
                device.executeShellCommand("cmd uimode night yes")
                await("主题模式")
                assertFalse("白模式不应被系统暗色覆盖", backgroundIsDark())
                choose("跟随系统")
                eventually("跟随系统应该切换到暗色") { backgroundIsDark() }
                device.executeShellCommand("cmd uimode night no")
                eventually("跟随系统应该切换到浅色") { !backgroundIsDark() }
                assertEquals(
                    "SYSTEM",
                    app.getSharedPreferences("settings", 0).getString("themeMode", null),
                )
            }
        } finally {
            device.executeShellCommand("cmd uimode night no")
            ins.runOnMainSync { app.setTheme(ThemeMode.SYSTEM) }
        }
    }

    @Test
    fun videoSwipesSeekWithVisibleClickableContainerAndHiddenControls() {
        val video = File(app.cacheDir, "unified-gesture.mp4")
        ins.context.assets.open("landscape.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        var controller: MediaController? = null
        try {
            ActivityScenario.launch<PlayerActivity>(
                    Intent(app, PlayerActivity::class.java)
                        .putExtra("url", video.toURI().toString())
                )
                .use { scenario ->
                    lateinit var future:
                        com.google.common.util.concurrent.ListenableFuture<MediaController>
                    ins.runOnMainSync {
                        future =
                            MediaController.Builder(
                                    app,
                                    SessionToken(
                                        app,
                                        ComponentName(app, PlaybackService::class.java),
                                    ),
                                )
                                .buildAsync()
                    }
                    controller = future.get(15, TimeUnit.SECONDS)
                    eventually("视频应该已经解码且可跳转") {
                        var ready = false
                        ins.runOnMainSync {
                            ready =
                                controller!!.videoSize.width > 0 &&
                                    controller!!.isCurrentMediaItemSeekable
                        }
                        ready
                    }
                    // The first fullscreen tutorial can cover the video and intercept swipes.
                    device.wait(Until.findObject(By.res("com.android.systemui:id/ok")), 4000)?.click()
                    var duration = 0L
                    scenario.onActivity {
                        controller!!.pause()
                        controller!!.repeatMode = Player.REPEAT_MODE_ONE
                        duration = controller!!.duration
                    }
                    for (shown in listOf(true, false)) {
                        lateinit var view: PlayerView
                        scenario.onActivity {
                            view = it.findViewById(R.id.cloud_player)
                            // Reproduce vendors/Media3 versions that make the full-screen container
                            // clickable.
                            it.findViewById<android.view.View>(
                                    androidx.media3.ui.R.id.exo_controller
                                )
                                .isClickable = true
                            view.controllerShowTimeoutMs = 0
                            if (shown) view.showController() else view.hideController()
                            controller!!.seekTo(duration * 3 / 4)
                        }
                        Thread.sleep(600)
                        fun position(): Long {
                            var result = 0L
                            ins.runOnMainSync { result = controller!!.currentPosition }
                            return result
                        }
                        fun swipe(from: Float, to: Float) {
                            val bounds = IntArray(2)
                            var x1 = 0
                            var x2 = 0
                            var y = 0
                            scenario.onActivity {
                                view.getLocationOnScreen(bounds)
                                x1 = bounds[0] + (view.width * from).toInt()
                                x2 = bounds[0] + (view.width * to).toInt()
                                y = bounds[1] + (view.height * .35f).toInt()
                            }
                            assertTrue(device.swipe(x1, y, x2, y, 20))
                        }
                        swipe(.8f, .2f)
                        eventually("左滑应快退，controls=$shown") { position() < duration / 3 }
                        if (shown) scenario.onActivity { view.showController() }
                        Thread.sleep(400)
                        swipe(.2f, .8f)
                        eventually("右滑应快进，controls=$shown") { position() > duration / 2 }
                        if (shown) {
                            scenario.onActivity { view.showController() }
                            val play =
                                device.wait(
                                    Until.findObject(By.res(app.packageName, "exo_play_pause")),
                                    5000,
                                )!!
                            play.click()
                            eventually("播放按钮应仍可正常响应") {
                                var playing = false
                                ins.runOnMainSync { playing = controller!!.playWhenReady }
                                playing
                            }
                            scenario.onActivity { controller!!.pause() }
                        }
                    }
                }
        } finally {
            ins.runOnMainSync {
                controller?.release()
                PlaybackService.endPlayback(app)
            }
            video.delete()
        }
    }
}
