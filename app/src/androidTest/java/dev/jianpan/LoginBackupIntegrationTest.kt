package dev.jianpan

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.ui.LoginBackupActivity
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginBackupIntegrationTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private val password = "fixture-backup-123"

    private fun account(provider: CloudProvider): SavedLoginAccount {
        val marker = "fixture-${System.nanoTime()}"
        val domain = if (provider == CloudProvider.BAIDU) "baidu.com" else "115.com"
        val names =
            if (provider == CloudProvider.BAIDU) listOf("BDUSS") else listOf("UID", "CID", "SEID")
        return SavedLoginAccount(
            provider,
            "备份验证-$marker",
            MessageDigest.getInstance("SHA-256").digest(marker.toByteArray()).joinToString("") {
                "%02x".format(it)
            },
            names.map {
                SavedLoginCookie(
                    domain,
                    Cookie.Builder()
                        .name(it)
                        .value("$marker-$it")
                        .domain(domain)
                        .path("/")
                        .secure()
                        .httpOnly()
                        .expiresAt(System.currentTimeMillis() + 86400_000)
                        .build()
                        .toString(),
                )
            },
        )
    }

    @After
    fun cleanup() {
        ins.runOnMainSync {
            app.profiles.entries
                .filter { it.name.startsWith("备份验证-") && it.id != app.profile.id }
                .forEach {
                    app.storedSession(it).clear()
                    app.profiles.remove(it.id)
                    app.deleteSharedPreferences(it.sessionStorage)
                }
        }
    }

    @Test
    fun portableBackupRestoresBothProvidersAndReencryptsLocallyWithoutOverwritingAccounts() =
        runBlocking {
            val active = app.profile.id
            val fixtures = listOf(account(CloudProvider.BAIDU), account(CloudProvider.CLOUD115))
            val encoded = LoginBackupCodec.encrypt(fixtures, password.toCharArray())
            val restored =
                app.loginBackups.restore(LoginBackupCodec.decrypt(encoded, password.toCharArray()))
            assertEquals(2, restored.added)
            val imported =
                app.profiles.entries.filter { profile -> fixtures.any { it.name == profile.name } }
            assertEquals(2, imported.size)
            val beforeHeaders = imported.associate { profile ->
                val session = SessionStore(app, profile.provider, profile.sessionStorage)
                val expected = fixtures.single { it.name == profile.name }
                assertTrue(session.loggedIn())
                assertEquals(expected.accountId, session.accountId())
                assertEquals(
                    expected.validatedCookies(),
                    session.exportLogin(profile.name).validatedCookies(),
                )
                val prefs = app.getSharedPreferences(profile.sessionStorage, 0)
                val stored = prefs.getString("encrypted", "").orEmpty()
                expected.validatedCookies().forEach { assertFalse(stored.contains(it.value)) }
                profile.id to
                    session.header(
                        if (profile.provider == CloudProvider.BAIDU) "pan.baidu.com" else "115.com"
                    )
            }
            val duplicate = app.loginBackups.restore(fixtures)
            assertEquals(0, duplicate.added)
            assertEquals(2, duplicate.skipped)
            assertEquals(active, app.profile.id)
            beforeHeaders.forEach { (id, header) ->
                val profile = app.profiles.entries.single { it.id == id }
                assertEquals(
                    header,
                    app.storedSession(profile)
                        .header(
                            if (profile.provider == CloudProvider.BAIDU) "pan.baidu.com"
                            else "115.com"
                        ),
                )
            }
            val exported =
                app.loginBackups.snapshot().filter { value ->
                    fixtures.any { value.name == it.name }
                }
            assertEquals(fixtures.toSet(), exported.toSet())
        }

    @Test
    fun invalidAccountInAMultiAccountImportMakesNoPersistentAccountChanges() = runBlocking {
        val originalIds = app.profiles.entries.map { it.id }
        val valid = account(CloudProvider.BAIDU)
        val invalid =
            account(CloudProvider.CLOUD115)
                .copy(cookies = listOf(SavedLoginCookie("evil.example", "UID=fixture")))
        val failure = runCatching {
            app.loginBackups.restore(listOf(valid, invalid))
        }
            .exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(originalIds, app.profiles.entries.map { it.id })
        val encoded = LoginBackupCodec.encrypt(listOf(valid), password.toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.decrypt(encoded, "wrong-password".toCharArray())
        }
        assertEquals(originalIds, app.profiles.entries.map { it.id })
    }

    private fun await(selector: BySelector): UiObject2 =
        device.wait(Until.findObject(selector), 20_000)
            ?: run {
                device.dumpWindowHierarchy(
                    File(app.getExternalFilesDir(null), "backup-failure.xml")
                )
                device.takeScreenshot(File(app.getExternalFilesDir(null), "backup-failure.png"))
                error("Missing backup UI element: $selector")
            }

    private fun enter(label: String, value: String) {
        val root = await(By.desc(label))
        var edit = root
        while (edit.className != "android.widget.EditText" && edit.parent != null) edit =
            edit.parent
        check(edit.className == "android.widget.EditText") { "Password editor not found" }
        edit.text = value
    }

    private fun tapText(text: String) {
        if (!device.hasObject(By.text(text)))
            UiScrollable(UiSelector().scrollable(true)).scrollTextIntoView(text)
        await(By.text(text)).click()
    }

    private fun downloads() {
        await(By.pkg("com.google.android.documentsui"))
        device.waitForIdle(1000)
        val roots =
            if (device.hasObject(By.desc("Show roots"))) By.desc("Show roots") else By.desc("显示根目录")
        if (device.hasObject(roots)) {
            clickFresh(roots)
            clickFresh(By.text("Downloads"))
        }
    }

    private fun clickFresh(selector: BySelector) {
        repeat(10) {
            try {
                await(selector).click()
                return
            } catch (_: StaleObjectException) {
                Thread.sleep(200)
            }
        }
        error("System document picker did not settle")
    }

    @Test
    fun systemDocumentPickersExportAndImportAndWrongPasswordPreservesExistingAccounts() {
        Configurator.getInstance().waitForIdleTimeout = 200
        val fixture = account(CloudProvider.BAIDU)
        runBlocking { app.loginBackups.restore(listOf(fixture)) }
        val active = app.profile.id
        val filename = "jianpan-login-fixture-${System.nanoTime()}.jplogin"
        try {
            ActivityScenario.launch<LoginBackupActivity>(
                    Intent(app, LoginBackupActivity::class.java)
                )
                .use {
                    enter("导出密码", password)
                    enter("确认导出密码", "different-password")
                    tapText("选择位置并加密导出")
                    await(By.text("两次输入的导出密码不一致"))
                    enter("确认导出密码", password)
                    tapText("选择位置并加密导出")
                    downloads()
                    await(By.clazz("android.widget.EditText")).text = filename
                    await(By.text(java.util.regex.Pattern.compile("(?i)save|保存"))).click()
                    await(By.textStartsWith("已加密导出"))
                    ins.runOnMainSync {
                        app.profiles.entries
                            .single { it.name == fixture.name }
                            .let { profile ->
                                app.storedSession(profile).clear()
                                app.profiles.remove(profile.id)
                                app.deleteSharedPreferences(profile.sessionStorage)
                            }
                    }
                    val before = app.profiles.entries.map { profile -> profile.id }
                    UiScrollable(UiSelector().scrollable(true)).scrollTextIntoView("导入密码")
                    enter("导入密码", "wrong-password")
                    tapText("选择备份并导入")
                    downloads()
                    await(By.text(filename)).click()
                    await(By.text("密码错误或备份文件已损坏"))
                    assertEquals(before, app.profiles.entries.map { profile -> profile.id })
                    enter("导入密码", password)
                    tapText("选择备份并导入")
                    downloads()
                    await(By.text(filename)).click()
                    await(By.textStartsWith("已导入"))
                    assertEquals(active, app.profile.id)
                    val profile =
                        app.profiles.entries.single { profile -> profile.name == fixture.name }
                    assertTrue(app.storedSession(profile).loggedIn())
                    assertEquals(fixture.accountId, app.storedSession(profile).accountId())
                    device.takeScreenshot(
                        File(app.getExternalFilesDir(null), "login-backup-import.png")
                    )
                }
        } finally {
            device.executeShellCommand("rm -f /sdcard/Download/$filename")
        }
    }
}
