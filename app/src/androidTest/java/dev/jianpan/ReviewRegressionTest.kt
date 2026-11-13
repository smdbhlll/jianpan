package dev.jianpan

import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewRegressionTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private lateinit var original: String
    private lateinit var existing: Set<String>
    private lateinit var profile: AccountProfile
    private lateinit var theme: ThemeMode
    private var store: ViewModelStore? = null

    @Before
    fun prepare() {
        Configurator.getInstance().waitForIdleTimeout = 200
        original = app.profile.id
        existing = app.profiles.entries.map { it.id }.toSet()
        theme = app.themeMode
        ins.runOnMainSync {
            profile = app.profiles.add(CloudProvider.BAIDU)
            app.activateProfile(profile.id)
            app.setTheme(ThemeMode.LIGHT)
        }
    }

    @After
    fun cleanup() {
        ins.runOnMainSync {
            store?.clear()
            app.activateProfile(original)
            app.setTheme(theme)
            app.profiles.entries
                .filter { it.id !in existing }
                .forEach {
                    SessionStore(app, it.provider, it.sessionStorage).clear()
                    app.profiles.remove(it.id)
                }
        }
    }

    private fun bind(api: CloudApi) {
        app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, api)
    }

    private fun fixture(
        listing: (String) -> List<Node> = { emptyList() },
        mkdir: (String, String) -> Unit = { _, _ -> },
        account: () -> Account = { Account("界面审核账号", "", 0, 1024, 4096, "review-${profile.id}") },
    ) =
        object : CloudApi by PanApi(app.http) {
            override fun reset() {}

            override fun account() = account.invoke()

            override fun list(path: String) = listing(path)

            override fun listProgressive(path: String, progress: (List<Node>) -> Unit) =
                listing(path).also(progress)

            override fun mkdir(parent: String, name: String) = mkdir.invoke(parent, name)
        }

    private fun signedIn() {
        app.session.importCookie("BDUSS=review-fixture")
        app.session.bindAccount("review-${profile.id}")
    }

    private fun model(): CloudModel {
        lateinit var model: CloudModel
        ins.runOnMainSync {
            store = ViewModelStore()
            model =
                ViewModelProvider(
                    store!!,
                    ViewModelProvider.AndroidViewModelFactory.getInstance(app),
                )[CloudModel::class.java]
        }
        return model
    }

    private fun eventually(message: String, predicate: () -> Boolean) {
        val until = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < until) {
            var ok = false
            ins.runOnMainSync { ok = predicate() }
            if (ok) return
            Thread.sleep(60)
        }
        var ok = false
        ins.runOnMainSync { ok = predicate() }
        assertTrue(message, ok)
    }

    private fun await(text: String): UiObject2 =
        device.wait(Until.findObject(By.text(text)), 10000) ?: error("未显示：$text")

    private fun description(text: String): UiObject2 =
        device.wait(Until.findObject(By.desc(text)), 10000) ?: error("未显示：$text")

    private fun shot(name: String) {
        device.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "review-ui").apply { mkdirs() }
        device.takeScreenshot(File(dir, "$name.png"))
        device.dumpWindowHierarchy(File(dir, "$name.xml"))
    }

    @Test
    fun authenticatedCookieSurvivesDirectoryFailureAndCanRetry() {
        var fail = true
        bind(
            fixture(
                listing = {
                    if (fail) throw IOException("模拟目录连接中断")
                    else listOf(Node(1, "/ok.txt", "ok.txt", false))
                }
            )
        )
        val model = model()
        ins.runOnMainSync { model.loginCookie("BDUSS=review-fixture") }
        eventually("目录读取应失败并结束加载") { model.error.contains("模拟目录连接中断") && !model.busy }
        assertTrue("目录网络失败不能清除已验证的 CK", app.session.loggedIn())
        assertTrue(model.hasSession)
        assertNotNull(model.account)
        assertTrue(app.session.accountId().isNotBlank())
        fail = false
        ins.runOnMainSync { model.refresh() }
        eventually("刷新应恢复文件列表") { model.files.any { it.name == "ok.txt" } && !model.listingLoading }
    }

    @Test
    fun rejectedCookieStillClearsUnverifiedSession() {
        bind(fixture(account = { throw PanException(-6, "模拟登录失效") }))
        val model = model()
        ins.runOnMainSync { model.loginCookie("BDUSS=invalid-fixture") }
        eventually("认证失败应结束") { model.error.contains("模拟登录失效") && !model.busy }
        assertFalse(app.session.loggedIn())
        assertFalse(model.hasSession)
        assertNull(model.account)
    }

    @Test
    fun queuedFolderCreationKeepsTheOriginalParent() {
        val target = AtomicReference<String>()
        bind(fixture(mkdir = { parent, _ -> target.set(parent) }))
        val model = model()
        val gate = CompletableDeferred<Unit>()
        ins.runOnMainSync {
            model.path = "/original"
            model.runTask { gate.await() }
        }
        eventually("前一个任务应持有串行锁") { model.busy }
        ins.runOnMainSync {
            model.mkdir("new")
            model.browse("/later")
        }
        gate.complete(Unit)
        eventually("新建操作应执行") { target.get() != null && !model.busy }
        assertEquals("排队时切换目录不能改变新建目标", "/original", target.get())
    }

    @Test
    fun accountSwitchDiscardsOldDialogsAndAddingAccountStillOpensLogin() {
        signedIn()
        bind(fixture())
        val second = app.profiles.add(CloudProvider.CLOUD115)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("我的网盘")
            description("更多操作").click()
            await("新建文件夹").click()
            device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text =
                "旧账号目录"
            scenario.onActivity {
                ViewModelProvider(it)[CloudModel::class.java].switchProfile(second.id)
            }
            assertTrue("旧账号弹窗必须关闭", device.wait(Until.gone(By.text("新建文件夹")), 5000))
            await("设置").click()
            await("未登录").click()
            await("添加115 网盘账号").click()
            await("使用 CK 登录 115")
            await("取消").click()
        }
    }

    @Test
    fun directoryPickerRetriesAndRequiresNavigationBeforeConfirmingTypedPath() {
        signedIn()
        val requests = AtomicInteger()
        val api =
            object : CloudApi by fixture() {
                override fun list(path: String): List<Node> {
                    if (requests.incrementAndGet() == 1) throw IOException("模拟目录暂不可用")
                    return emptyList()
                }
            }
        bind(api)
        val chosen = AtomicReference<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[CloudModel::class.java]
                activity.setContent {
                    CloudTheme { DestinationDialog(model, "测试目录", {}, done = { chosen.set(it) }) }
                }
            }
            await("模拟目录暂不可用")
            await("重试加载目录").click()
            await("此目录没有子文件夹，可直接选择。")
            assertTrue(description("确认选择目录").isEnabled)
            device.findObject(By.clazz("android.widget.EditText")).text = "/pending"
            shot("directory-pending")
            assertTrue(
                "输入未访问的路径不能确认旧目录",
                device.wait(
                    Until.hasObject(
                        By.clickable(true).enabled(false).hasDescendant(By.desc("确认选择目录"))
                    ),
                    5000,
                ),
            )
            await("前往").click()
            eventually("新路径应该加载") { requests.get() >= 3 }
            assertTrue(
                device.wait(
                    Until.hasObject(
                        By.clickable(true).enabled(true).hasDescendant(By.desc("确认选择目录"))
                    ),
                    5000,
                )
            )
            description("确认选择目录").click()
            eventually("应选择输入的新目录") { chosen.get() == "/pending" }
        }
    }

    @Test
    fun formsMenusAndSelectionRenderInBothThemes() {
        signedIn()
        bind(
            fixture(
                listing = {
                    listOf(
                        Node(1, "/文档", "文档", true),
                        Node(2, "/旅行影像.mp4", "旅行影像.mp4", false, 10485760),
                    )
                }
            )
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("文档")
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                scenario.onActivity { app.setTheme(mode) }
                description("更多操作").click()
                await("新建文件夹")
                shot("${mode.name.lowercase()}-menu")
                await("新建文件夹").click()
                val field =
                    device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!
                field.text = "我的旅行文档"
                field.click()
                assertTrue(
                    "输入框点击后应显示键盘",
                    device.wait(
                        Until.hasObject(By.pkg("com.google.android.inputmethod.latin")),
                        5000,
                    ),
                )
                shot("${mode.name.lowercase()}-input-keyboard")
                device.pressBack()
                shot("${mode.name.lowercase()}-input")
                await("取消").click()
                description("更多操作").click()
                await("筛选文件类型").click()
                await("全部")
                shot("${mode.name.lowercase()}-choices")
                device.pressBack()
                description("更多操作").click()
                await("打开分享链接").click()
                await("分享链接")
                shot("${mode.name.lowercase()}-share")
                device.pressBack()
                description("文件操作 文档").click()
                await("分享").click()
                await("生成分享")
                assertTrue(device.hasObject(By.text("永久")))
                shot("${mode.name.lowercase()}-create-share")
                await("取消").click()
            }
        }
    }
}
