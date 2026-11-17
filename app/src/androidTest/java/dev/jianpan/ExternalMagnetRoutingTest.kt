package dev.jianpan

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.text.SpannableString
import android.view.InputDevice
import android.view.MotionEvent
import android.view.inspector.WindowInspector
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.CloudDownloadDefaults
import dev.jianpan.core.CloudProvider
import dev.jianpan.ui.CloudDownloadActivity
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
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

    private val ed2k = "ed2k://|file|Ubuntu%20Linux.iso|5368709120|${"a".repeat(32)}|/"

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
    fun unifiedAppRegistersCloudDownloadMagnetHandler() {
        val resolved =
            app.packageManager.queryIntentActivities(
                view(magnet),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        assertEquals(
            true,
            resolved.any { it.activityInfo.packageName == app.packageName },
        )
        assertEquals(1, resolved.size)
        assertEquals(CloudDownloadActivity::class.java.name, resolved.single().activityInfo.name)
    }

    @Test
    fun ed2kBrowserHandlerKeepsLinkOnRecreationAndRepeatedLaunch() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        val resolved =
            app.packageManager.queryIntentActivities(view(ed2k), PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(CloudDownloadActivity::class.java.name, resolved.single().activityInfo.name)
        val before = app.cloudSubmissions.state.value.size
        Configurator.getInstance().waitForIdleTimeout = 300
        val original = view(ed2k)
        ActivityScenario.launch<CloudDownloadActivity>(original).use { scenario ->
            lateinit var activity: CloudDownloadActivity
            scenario.onActivity { activity = it }
            try {
                await("115 云下载")
                assertEquals(ed2k, field().text)
                await("ed2k 为单文件任务，按完整文件下载，不应用磁力文件过滤。")
                await("登录 115").click()
                await("使用 CK 登录 115")
                await("取消").click()
                assertEquals(ed2k, field().text)
                scenario.recreate()
                scenario.onActivity { activity = it }
                await("115 云下载")
                assertEquals(ed2k, field().text)
                field().text = ""
                scenario.onActivity { it.startActivity(view(ed2k)) }
                assertTrue(
                    device.wait(
                        Until.hasObject(By.clazz("android.widget.EditText").text(ed2k)),
                        5000,
                    )
                )
                val next = ed2k.replace("Ubuntu", "Debian")
                scenario.onActivity { it.startActivity(view(next)) }
                assertTrue(
                    device.wait(
                        Until.hasObject(By.clazz("android.widget.EditText").text(next)),
                        5000,
                    )
                )
            } finally {
                // ActivityScenario matches lifecycle events against its original launch intent.
                ins.runOnMainSync { activity.intent = original }
            }
        }
        assertEquals(before, app.cloudSubmissions.state.value.size)
    }

    @Test
    fun sharedAndSelectedEd2kTakePriorityOverShareUrlsWithoutRoutingLoop() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)) {
            val intent =
                Intent(action)
                    .setType("text/plain")
                    .setPackage(app.packageName)
                    .putExtra(
                        if (action == Intent.ACTION_SEND) Intent.EXTRA_TEXT
                        else Intent.EXTRA_PROCESS_TEXT,
                        SpannableString("https://115.com/s/example\n下载：$ed2k\n请保存") as CharSequence,
                    )
            ActivityScenario.launch<CloudDownloadActivity>(intent).use {
                await("115 云下载")
                assertEquals(ed2k, field().text)
                assertFalse(device.hasObject(By.text("我的网盘")))
            }
        }
    }

    @Test
    fun invalidAndMixedEd2kImportsShowErrorWithoutAddingTasks() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        val before = app.cloudSubmissions.state.value.size
        for (intent in
            listOf(
                view("ed2k://|file|broken"),
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .setPackage(app.packageName)
                    .putExtra(Intent.EXTRA_TEXT, "$ed2k\n$magnet"),
            )) {
            ActivityScenario.launch<CloudDownloadActivity>(intent).use {
                await("下载链接无效")
                assertFalse(device.hasObject(By.text("确认下载")))
            }
        }
        assertEquals(before, app.cloudSubmissions.state.value.size)
    }

    @Test
    fun ed2kCancellationReturnsToCallingApp() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        device.executeShellCommand("am start -a android.settings.SETTINGS")
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        ins.targetContext.startActivity(view(ed2k).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        await("115 云下载")
        await("取消").click()
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        device.pressHome()
    }

    @Test
    fun browserClickColdLaunchWarmLaunchAndRecreationKeepPendingMagnet() {
        app.ensureProvider(CloudProvider.CLOUD115)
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
        app.ensureProvider(CloudProvider.CLOUD115)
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
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        ActivityScenario.launch<CloudDownloadActivity>(view("magnet:?xt=urn:btih:invalid")).use {
            await("下载链接无效")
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
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        device.executeShellCommand("am start -a android.settings.SETTINGS")
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        ins.targetContext.startActivity(view(magnet).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        await("115 云下载")
        assertFalse(device.hasObject(By.text("磁力搜索")))
        await("取消").click()
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        assertEquals("com.android.settings", device.currentPackageName)
        device.pressHome()
    }

    @Test
    fun cancelRemovesTheDialogWithinAFrameBudgetWithoutAddingTasks() {
        app.ensureProvider(CloudProvider.CLOUD115)
        app.session.clear()
        Configurator.getInstance().waitForIdleTimeout = 200
        val count = app.cloudSubmissions.state.value.size
        val samples = JSONArray()
        device.executeShellCommand("am start -a android.settings.SETTINGS")
        for (link in listOf(magnet, ed2k, magnet)) {
            ins.targetContext.startActivity(view(link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            await("115 云下载")
            val button = await("取消").visibleBounds
            lateinit var dialog: android.view.View
            ins.runOnMainSync { dialog = WindowInspector.getGlobalWindowViews().last() }
            val start = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event =
                    MotionEvent.obtain(
                        start,
                        SystemClock.uptimeMillis(),
                        action,
                        button.exactCenterX(),
                        button.exactCenterY(),
                        0,
                    )
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try {
                    assertTrue(ins.uiAutomation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
            var visible = true
            while (visible && SystemClock.uptimeMillis() - start < 1500) {
                ins.runOnMainSync { visible = dialog.isAttachedToWindow && dialog.isShown }
                if (visible) Thread.sleep(5)
            }
            val elapsed = SystemClock.uptimeMillis() - start
            samples.put(elapsed)
            File(app.getExternalFilesDir(null), "external-cancel-timings.json")
                .writeText(JSONObject().put("milliseconds", samples).toString())
            assertFalse("The canceled dialog must be removed", visible)
            assertTrue("Dialog dismissal took $elapsed ms", elapsed < 250)
            assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 10000))
        }
        assertEquals(count, app.cloudSubmissions.state.value.size)
        device.pressHome()
    }
}
