package dev.jianpan

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.CloudDownloadDefaults
import dev.jianpan.ui.CloudDownloadActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExternalMagnetRoutingTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val magnet
        get() = "magnet:?xt=urn:btih:$hash"

    private fun view(link: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse(link))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(app.packageName)

    private fun await(text: String) =
        device.wait(Until.findObject(By.text(text)), 10000) ?: error("Missing $text")

    private fun field() =
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10000)
            ?: error("Missing magnet input")

    @Test
    fun buildRegistersOnlyThe115MagnetHandler() {
        val resolved =
            app.packageManager.queryIntentActivities(
                view(magnet),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        assertEquals(
            BuildConfig.CLOUD115,
            resolved.any { it.activityInfo.packageName == app.packageName },
        )
        if (BuildConfig.CLOUD115) {
            assertEquals(1, resolved.size)
            assertEquals(
                CloudDownloadActivity::class.java.name,
                resolved.single().activityInfo.name,
            )
        }
    }

    @Test
    fun browserClickColdLaunchWarmLaunchAndRecreationKeepPendingMagnet() {
        assumeTrue(BuildConfig.CLOUD115)
        app.session.clear()
        Configurator.getInstance().waitForIdleTimeout = 300
        val original = view(magnet)
        ActivityScenario.launch<CloudDownloadActivity>(original).use { scenario ->
            lateinit var activity: CloudDownloadActivity
            scenario.onActivity { activity = it }
            try {
                await("115 云下载")
                assertEquals(magnet, field().text)
                assertFalse(device.hasObject(By.text("磁力搜索")))
                await("登录 115")
                assertEquals(magnet, field().text)
                await("登录 115").click()
                await("使用 CK 登录 115")
                await("取消").click()
                assertEquals(magnet, field().text)
                scenario.recreate()
                await("115 云下载")
                assertEquals(magnet, field().text)
                field().text = ""
                scenario.onActivity {
                    it.startActivity(view(magnet).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
                assertTrue(
                    "Repeated same link must open a fresh form",
                    device.wait(
                        Until.hasObject(By.clazz("android.widget.EditText").text(magnet)),
                        5000,
                    ),
                )
            } finally {
                ins.runOnMainSync { activity.intent = original }
            }
        }
    }

    @Test
    fun selectedHashAndSharedProseOpenCloudDownload() {
        assumeTrue(BuildConfig.CLOUD115)
        app.session.clear()
        val selected =
            Intent(Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .setPackage(app.packageName)
                .putExtra(Intent.EXTRA_PROCESS_TEXT, hash)
        ActivityScenario.launch<CloudDownloadActivity>(selected).use {
            await("115 云下载")
            assertEquals(magnet, field().text)
        }
        val shared =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .setPackage(app.packageName)
                .putExtra(Intent.EXTRA_TEXT, "测试链接：\n$magnet\n保存到网盘")
        ActivityScenario.launch<CloudDownloadActivity>(shared).use {
            await("115 云下载")
            assertEquals(magnet, field().text)
        }
    }

    @Test
    fun invalidBrowserMagnetShowsValidationError() {
        assumeTrue(BuildConfig.CLOUD115)
        app.session.clear()
        ActivityScenario.launch<CloudDownloadActivity>(view("magnet:?xt=urn:btih:invalid")).use {
            await("磁力链接无效")
            assertFalse(device.hasObject(By.text("115 云下载")))
        }
    }

    @Test
    fun defaultDirectoriesPersistAndStayWithTheirAccount() {
        val store = CloudDownloadDefaults(app)
        store.set("fixture-owner-one", "/77", "/磁力下载")
        store.set("fixture-owner-two", "/88", "/另一个目录")
        val reloaded = CloudDownloadDefaults(app)
        assertEquals("/77", reloaded.get("fixture-owner-one")?.path)
        assertEquals("/磁力下载", reloaded.get("fixture-owner-one")?.label)
        assertEquals("/88", reloaded.get("fixture-owner-two")?.path)
        assertNull(reloaded.get(""))
        assertNull(reloaded.get("fixture-new-account"))
    }

    @Test
    fun externalWindowClosesBackToTheCallingAppWithoutOpeningHome() {
        assumeTrue(BuildConfig.CLOUD115)
        app.session.clear()
        device.executeShellCommand("am start -a android.settings.SETTINGS")
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        ins.targetContext.startActivity(view(magnet).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        await("115 云下载")
        assertFalse(device.hasObject(By.text("磁力搜索")))
        await("关闭").click()
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        assertEquals("com.android.settings", device.currentPackageName)
        device.pressHome()
    }
}
