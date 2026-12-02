package dev.jianpan

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import dev.jianpan.ui.CloudModel
import java.io.File
import java.util.regex.Pattern
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalAccountManagementTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private fun item(selector: BySelector) =
        device.wait(Until.findObject(selector), 8000) ?: error("界面未找到 $selector")

    private fun openManager() {
        val manager = By.desc("管理网盘账号")
        repeat(5) {
            device.wait(Until.findObject(manager), 700)?.let { row ->
                row.click()
                return
            }
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                device.displayWidth / 2,
                device.displayHeight / 3,
                25,
            )
        }
        item(manager).click()
    }

    @Test
    fun removeLocalAccountsAndShowTransferSpeedOnFreshInstall() {
        // Opt in only on a disposable install. Never operate on a developer's saved accounts.
        assumeTrue(InstrumentationRegistry.getArguments().getString("emptyTestInstall") == "true")
        assumeTrue(
            app.profiles.entries.map { it.id } == listOf("baidu", "115") &&
                app.profile.id == "baidu" &&
                app.profiles.entries.all {
                    it.name == "未登录" && !app.storedSession(it).loggedIn()
                } &&
                app.transfers.state.value.isEmpty()
        )
        Configurator.getInstance().waitForIdleTimeout = 300
        val file = File.createTempFile("keep-download", ".bin", app.filesDir)
        file.writeText("already saved")
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val current = app.profiles.active
                val currentSession = app.session
                val other = app.profiles.add(CloudProvider.BAIDU)
                val otherSession = app.storedSession(other)
                val mine =
                    Transfer(
                        upload = false,
                        node =
                            Node(
                                1,
                                "/speed.bin",
                                "speed.bin",
                                false,
                                4 * 1024 * 1024L,
                            ),
                        local = file.absolutePath,
                        status = RUNNING,
                        owner =
                            run {
                                currentSession.bindAccount("only-this-fixture")
                                currentSession.accountId()
                            },
                    )
                scenario.onActivity {
                    currentSession.importCookie("BDUSS=fixture-current")
                    currentSession.bindAccount("only-this-fixture")
                    otherSession.importCookie("BDUSS=fixture-inactive")
                    otherSession.bindAccount("other-fixture")
                    app.profiles.rename(current.id, "测试当前")
                    app.profiles.rename(other.id, "测试备用")
                    app.profiles.rename("115", "测试最后")
                    app.getSharedPreferences("settings", 0)
                        .edit()
                        .putString("defaultResourceTab", "MAGNET")
                        .commit()
                    app.transfers.add(mine)
                    ViewModelProvider(it)[CloudModel::class.java].openPage(1)
                }
                item(By.text("下载 · 0 B/s"))
                val observed = mutableListOf<String>()
                val rates = By.textStartsWith("下载 · ")
                for (i in 1..12) {
                    app.transfers.update(mine.id) { it.copy(done = i * 128 * 1024L) }
                    android.os.SystemClock.sleep(500)
                    val label = device.findObject(rates)?.text.orEmpty()
                    observed.add(label)
                    if (Regex("下载 · [1-9].*/s").matches(label)) break
                }
                assertTrue("任务写入后应显示非零速度：$observed，" +
                    device.findObjects(By.text(Pattern.compile(".+"))).joinToString { it.text },
                    observed.any { Regex("下载 · [1-9].*/s").matches(it) })
                scenario.onActivity { ViewModelProvider(it)[CloudModel::class.java].openPage(2) }
                openManager()
                val deleteOther = By.desc("删除百度网盘账号 测试备用")
                item(deleteOther).click()
                item(By.text("取消")).click()
                item(deleteOther).click()
                assertTrue(otherSession.loggedIn())
                item(By.text("确认删除")).click()
                item(By.desc("删除百度网盘账号 测试当前"))
                assertTrue(currentSession.loggedIn())
                assertEquals(current.id, app.profile.id)
                assertEquals(RUNNING, app.transfers.get(mine.id)?.status)
                val url = "https://pan.baidu.com/".toHttpUrl()
                otherSession.saveFromResponse(
                    url,
                    listOf(Cookie.parse(url, "BDUSS=late-response")!!),
                )
                assertFalse(otherSession.loggedIn())
                assertFalse(SessionStore(app, other.provider, other.sessionStorage).loggedIn())

                item(By.desc("删除百度网盘账号 测试当前")).click()
                item(By.text("确认删除")).click()
                ins.waitForIdleSync()
                if (!device.wait(Until.hasObject(By.desc("删除115 网盘账号 测试最后")), 800)) openManager()
                item(By.desc("删除115 网盘账号 测试最后")).click()
                assertEquals("115", app.profile.id)
                assertFalse(currentSession.loggedIn())
                assertEquals(PAUSED, app.transfers.get(mine.id)?.status)
                assertEquals("already saved", file.readText())
                assertEquals(
                    "MAGNET",
                    app.getSharedPreferences("settings", 0).getString("defaultResourceTab", null),
                )
                item(By.text("确认删除")).click()
                ins.waitForIdleSync()
                if (!device.wait(Until.hasObject(By.text("暂无已添加账号")), 800)) openManager()
                item(By.text("暂无已添加账号"))
                val reloaded = AccountProfiles(app)
                assertTrue(reloaded.entries.isEmpty())
                assertEquals(app.profile.id, reloaded.active.id)
                assertFalse(app.session.loggedIn())
                item(By.text("完成")).click()
                scenario.onActivity {
                    ViewModelProvider(it)[CloudModel::class.java].addAccount(CloudProvider.BAIDU)
                }
                assertEquals(CloudProvider.BAIDU, app.profile.provider)
                assertEquals(app.profile.id, AccountProfiles(app).entries.single().id)
                assertFalse(app.session.loggedIn())
            }
        } finally {
            file.delete()
        }
    }
}
