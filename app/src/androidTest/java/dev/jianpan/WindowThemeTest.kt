package dev.jianpan

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.ui.CloudDownloadActivity
import dev.jianpan.ui.CloudModel
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WindowThemeTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private lateinit var theme: ThemeMode

    @Before
    fun prepare() {
        Configurator.getInstance().waitForIdleTimeout = 200
        theme = app.themeMode
        device.executeShellCommand("cmd uimode night no")
        ins.runOnMainSync { app.setTheme(ThemeMode.LIGHT) }
    }

    @After
    fun cleanup() {
        device.executeShellCommand("cmd uimode night no")
        ins.runOnMainSync { app.setTheme(theme) }
    }

    private fun text(label: String) =
        device.wait(Until.findObject(By.text(label)), 15000) ?: error("未显示 $label")

    private fun eventually(label: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(80)
        }
        error(label)
    }

    @Suppress("DEPRECATION")
    private fun checkBars(window: Window, dark: Boolean) {
        assertEquals(Color.TRANSPARENT, window.statusBarColor)
        assertEquals(Color.TRANSPARENT, window.navigationBarColor)
        assertFalse(window.isStatusBarContrastEnforced)
        assertFalse(window.isNavigationBarContrastEnforced)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals(!dark, controller.isAppearanceLightStatusBars)
        assertEquals(!dark, controller.isAppearanceLightNavigationBars)
    }

    private fun shot(name: String) {
        device.waitForIdle()
        Thread.sleep(400)
        val out = File(app.getExternalFilesDir(null), "window-theme").apply { mkdirs() }
        device.takeScreenshot(File(out, "$name.png"))
        device.dumpWindowHierarchy(File(out, "$name.xml"))
    }

    @Test
    fun transparentBarsAndBackgroundTrackAppThemeBeforeAndAfterScroll() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                ViewModelProvider(it)[CloudModel::class.java].apply {
                    openPage(FILES)
                    account = Account("主题检查", "", 0, 100, 1000, "window-fixture")
                    files =
                        (1..80).map { index ->
                            Node(
                                index.toLong(),
                                "/$index",
                                "主题文件%02d.txt".format(index),
                                false,
                                1024,
                            )
                        }
                }
            }
            text("主题文件01.txt")
            fun verify(dark: Boolean, name: String) {
                val expected = if (dark) Color.BLACK else 0xFFF5F6F8.toInt()
                eventually("系统栏及底色应跟随应用") {
                    var statusY = 1
                    var nativeMatches = false
                    scenario.onActivity {
                        val insets =
                            ViewCompat.getRootWindowInsets(it.window.decorView)
                                ?.getInsets(WindowInsetsCompat.Type.statusBars())
                                ?.top ?: 1
                        statusY = (insets / 2).coerceAtLeast(1)
                        val controller =
                            WindowCompat.getInsetsController(it.window, it.window.decorView)
                        nativeMatches =
                            controller.isAppearanceLightStatusBars == !dark &&
                                (it.window.decorView.background as? ColorDrawable)?.color ==
                                    expected
                    }
                    val bitmap = ins.uiAutomation.takeScreenshot() ?: return@eventually false
                    val matches =
                        bitmap.getPixel(4, statusY) == expected &&
                            bitmap.getPixel(4, bitmap.height / 2) == expected
                    bitmap.recycle()
                    nativeMatches && matches
                }
                scenario.onActivity { checkBars(it.window, dark) }
                shot(name)
            }
            verify(false, "light-rest")
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                device.displayWidth / 2,
                device.displayHeight / 4,
                30,
            )
            verify(false, "light-scrolled")
            ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
            verify(true, "dark-scrolled")
            // Explicit dark must stay dark while the system remains light.
            assertTrue(device.executeShellCommand("cmd uimode night").contains("no"))
            scenario.recreate()
            verify(true, "dark-recreated")
        }
    }

    @Test
    @androidx.test.filters.SdkSuppress(minSdkVersion = 31)
    fun systemModeClearsAppOverrideAndExplicitLightSurvivesSystemDark() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun awaitNight(expected: Boolean) {
                eventually("应用夜间配置应正确更新") {
                    var matches = false
                    scenario.onActivity {
                        val dark =
                            it.resources.configuration.uiMode and
                                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                                android.content.res.Configuration.UI_MODE_NIGHT_YES
                        matches = dark == expected
                    }
                    matches
                }
                scenario.onActivity { checkBars(it.window, expected) }
            }
            ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
            awaitNight(true)
            ins.runOnMainSync { app.setTheme(ThemeMode.SYSTEM) }
            awaitNight(false)
            device.executeShellCommand("cmd uimode night yes")
            awaitNight(true)
            ins.runOnMainSync { app.setTheme(ThemeMode.LIGHT) }
            awaitNight(false)
            assertTrue(
                "应用不得修改全局夜间模式",
                device.executeShellCommand("cmd uimode night").contains("yes"),
            )
            shot("light-app-dark-system")
        }
    }

    @Test
    fun externalDownloadFollowsAppDarkAndKeepsHostTransparent() {
        ins.runOnMainSync { app.setTheme(ThemeMode.DARK) }
        val intent =
            Intent(app, CloudDownloadActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("ed2k://|file|theme-sample.iso|1024|" + "a".repeat(32) + "|/")
            }
        ActivityScenario.launch<CloudDownloadActivity>(intent).use { scenario ->
            text("取消")
            eventually("外部窗口应使用暗色图标配置") {
                var matches = false
                scenario.onActivity {
                    matches =
                        !WindowCompat.getInsetsController(it.window, it.window.decorView)
                            .isAppearanceLightStatusBars
                }
                matches
            }
            scenario.onActivity {
                checkBars(it.window, true)
                assertEquals(
                    Color.TRANSPARENT,
                    (it.window.decorView.background as? ColorDrawable)?.color ?: Color.TRANSPARENT,
                )
            }
            shot("external-dark-transparent")
            text("取消").click()
        }
    }
}
