package dev.jianpan

import android.os.Process
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.ui.CloudModel
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderSortTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private val stores = mutableListOf<ViewModelStore>()
    private val fixtureFiles =
        listOf(
            Node(1, "/Z.txt", "Z.txt", false, 50, 20),
            Node(2, "/A.txt", "A.txt", false, 10, 30),
            Node(3, "/M.txt", "M.txt", false, 30, 10),
        )

    private fun bindFixture() {
        val api =
            object : CloudApi by PanApi(app.http) {
                override fun list(path: String) = fixtureFiles.map {
                    it.copy(path = childPath(path, it.name))
                }

                override fun listProgressive(path: String, progress: (List<Node>) -> Unit) =
                    list(path).also(progress)
            }
        app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, api)
    }

    private fun model(): CloudModel {
        lateinit var model: CloudModel
        ins.runOnMainSync {
            val store = ViewModelStore().also(stores::add)
            model =
                ViewModelProvider(
                    store,
                    ViewModelProvider.AndroidViewModelFactory.getInstance(app),
                )[CloudModel::class.java]
        }
        return model
    }

    private fun eventually(label: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < until) {
            var done = false
            ins.runOnMainSync { done = condition() }
            if (done) return
            Thread.sleep(60)
        }
        error(label)
    }

    private fun browse(model: CloudModel, path: String) {
        ins.runOnMainSync { model.browse(path) }
        eventually("目录未加载：$path") {
            model.path == cloudPath(path) && !model.listingLoading && model.files.size == 3
        }
    }

    private fun order(model: CloudModel, mode: Int, descending: Boolean, local: Boolean) {
        ins.runOnMainSync {
            assertEquals(mode, model.sort)
            assertEquals(descending, model.sortDescending)
            assertEquals(local, model.onlyCurrentFolderSort)
            assertEquals(
                sortedNodes(fixtureFiles, mode, descending).map { it.name },
                model.sortedFiles().map { it.name },
            )
        }
    }

    private fun remove(profile: AccountProfile, original: String) {
        ins.runOnMainSync {
            stores.forEach { it.clear() }
            stores.clear()
            app.activateProfile(original)
            SessionStore(app, profile.provider, profile.sessionStorage).clear()
            app.profiles.remove(profile.id)
            app.deleteSharedPreferences(profile.settingsStorage)
        }
    }

    @Test
    fun folderOverridesStayLocalAndSeparateFromDefaultsSearchAndOtherOwners() {
        val original = app.profile.id
        for (provider in CloudProvider.entries) {
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.bindAccount("sort-owner-A")
                // Existing installations already have these default keys.
                app.getSharedPreferences(profile.settingsStorage, 0)
                    .edit()
                    .putInt("sort", 1)
                    .putBoolean("sortDescending", false)
                    .commit()
                bindFixture()
            }
            try {
                val model = model()
                browse(model, "/10")
                order(model, 1, false, false)
                ins.runOnMainSync {
                    model.setOnlyCurrentFolderSort(true)
                    model.changeSort(2)
                }
                order(model, 2, true, true)
                browse(model, "/10/child")
                order(model, 1, false, false)
                browse(model, "/20")
                order(model, 1, false, false)
                ins.runOnMainSync { model.changeSort(0) }
                browse(model, "/10/")
                order(model, 2, true, true)
                ins.runOnMainSync {
                    model.beginSearch()
                    model.searchResults = fixtureFiles
                    assertEquals(0, model.sort)
                    assertFalse(model.sortDescending)
                    assertFalse(model.onlyCurrentFolderSort)
                    assertEquals(
                        listOf("A.txt", "M.txt", "Z.txt"),
                        model.sortedFiles().map { it.name },
                    )
                    model.closeSearch()
                }
                order(model, 2, true, true)
                ins.runOnMainSync {
                    app.session.bindAccount("sort-owner-B")
                    model.syncSession()
                }
                browse(model, "/10")
                order(model, 0, false, false)
                ins.runOnMainSync {
                    model.setOnlyCurrentFolderSort(true)
                    model.changeSort(1)
                }
                order(model, 1, true, true)
                ins.runOnMainSync {
                    app.session.bindAccount("sort-owner-A")
                    model.syncSession()
                }
                browse(model, "/10")
                order(model, 2, true, true)
                ins.runOnMainSync { model.setOnlyCurrentFolderSort(false) }
                order(model, 0, false, false)
                browse(model, "/")
                ins.runOnMainSync {
                    model.setOnlyCurrentFolderSort(true)
                    model.changeSort(0)
                }
                order(model, 0, true, true)
                val recreated = model()
                browse(recreated, "/")
                order(recreated, 0, true, true)
                browse(recreated, "/10")
                order(recreated, 0, false, false)
            } finally {
                remove(profile, original)
            }
        }
    }

    @Test
    fun nearestAncestorRuleIsInheritedWithoutChangingParentOrSibling() {
        val original = app.profile.id
        for (provider in CloudProvider.entries) {
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.bindAccount("sort-tree-owner")
                bindFixture()
            }
            try {
                val model = model()
                browse(model, "/parent")
                order(model, 0, false, false)
                browse(model, "/parent/child")
                ins.runOnMainSync {
                    model.setOnlyCurrentFolderSort(true)
                    model.changeSort(1)
                }
                order(model, 1, true, true)
                browse(model, "/parent")
                order(model, 0, false, false)
                browse(model, "/parent/child/deep")
                order(model, 0, false, false)
                browse(model, "/parent/child")
                ins.runOnMainSync { model.setSortIncludesChildren(true) }
                browse(model, "/parent/child/deep/leaf")
                order(model, 1, true, false)
                ins.runOnMainSync {
                    assertTrue(model.sortSourceDescription.contains("/parent/child"))
                    model.changeSort(2)
                }
                order(model, 2, true, true)
                browse(model, "/parent/child/deep")
                order(model, 1, true, false)
                ins.runOnMainSync {
                    model.changeSort(0)
                    model.setSortIncludesChildren(true)
                }
                browse(model, "/parent/child/deep/other")
                order(model, 0, false, false)
                browse(model, "/parent/child/deep/leaf")
                order(model, 2, true, true)
                ins.runOnMainSync { model.setOnlyCurrentFolderSort(false) }
                order(model, 0, false, false)
                browse(model, "/parent/child2")
                order(model, 0, false, false)
                browse(model, "/parent/child")
                ins.runOnMainSync { model.setOnlyCurrentFolderSort(false) }
                browse(model, "/parent/child/deep/other")
                order(model, 0, false, false)
                browse(model, "/parent/child/new")
                order(model, 0, false, false)
            } finally {
                remove(profile, original)
            }
        }
    }

    private fun await(text: String): UiObject2 {
        val until = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < until) {
            // API 36 can retain old menu text in its accessibility cache after a sort change.
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            device.findObject(By.text(text))?.let {
                return it
            }
            Thread.sleep(100)
        }
        val dir = File(app.getExternalFilesDir(null), "folder-sort").apply { mkdirs() }
        device.dumpWindowHierarchy(File(dir, "failure.xml"))
        device.takeScreenshot(File(dir, "failure.png"))
        error("未显示：$text")
    }

    private fun menu() {
        device.wait(Until.findObject(By.desc("更多操作")), 5000)!!.click()
        device.wait(Until.findObject(By.textStartsWith("排序方式 ")), 5000)!!.click()
        await("仅当前文件夹")
    }

    @Test
    fun folderPriorityIsAccountWideIndependentOfLocalRulesAndPersistsWithMenuToggle() {
        Configurator.getInstance().waitForIdleTimeout = 200
        val original = app.profile.id
        for (provider in CloudProvider.entries) {
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.bindAccount("folder-priority-owner")
                bindFixture()
            }
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    lateinit var model: CloudModel
                    scenario.onActivity {
                        model = ViewModelProvider(it)[CloudModel::class.java]
                        model.account = Account("文件夹优先验证", "", 0, 0, 100)
                    }
                    browse(model, "/parent")
                    val mixed = fixtureFiles + Node(4, "/parent/B", "B", true, 20, 25)
                    ins.runOnMainSync {
                        model.files = mixed
                        assertTrue(model.foldersFirst)
                        assertEquals("B", model.sortedFiles().first().name)
                    }
                    menu()
                    await("仅当前文件夹").click()
                    await("同时应用于子文件夹").click()
                    await("文件夹靠前").click()
                    eventually("文件夹优先开关未关闭") { !model.foldersFirst }
                    ins.runOnMainSync {
                        assertTrue(model.onlyCurrentFolderSort)
                        assertTrue(model.sortIncludesChildren)
                        assertEquals(
                            listOf("A.txt", "B", "M.txt", "Z.txt"),
                            model.sortedFiles().map { it.name },
                        )
                    }
                    val out =
                        File(app.getExternalFilesDir(null), "folder-priority").apply { mkdirs() }
                    device.takeScreenshot(File(out, "${provider.id}-disabled.png"))
                    device.dumpWindowHierarchy(File(out, "${provider.id}-disabled.xml"))
                    await("仅当前文件夹").click()
                    eventually("关闭目录独立排序不应重设文件夹优先") {
                        !model.onlyCurrentFolderSort && !model.foldersFirst
                    }
                    device.pressBack()
                    browse(model, "/elsewhere")
                    ins.runOnMainSync {
                        assertFalse(model.foldersFirst)
                        model.beginSearch()
                        model.searchResults = mixed
                        assertEquals(
                            listOf("A.txt", "B", "M.txt", "Z.txt"),
                            model.sortedFiles().map { it.name },
                        )
                        model.closeSearch()
                    }
                    scenario.recreate()
                    scenario.onActivity {
                        model = ViewModelProvider(it)[CloudModel::class.java]
                        assertFalse(model.foldersFirst)
                    }
                    val recreated = model()
                    assertFalse(recreated.foldersFirst)
                    menu()
                    await("文件夹靠前").click()
                    eventually("文件夹优先开关未开启") { model.foldersFirst }
                    assertFalse(model.onlyCurrentFolderSort)
                    device.pressBack()
                    ins.runOnMainSync {
                        model.files = mixed
                        assertEquals("B", model.sortedFiles().first().name)
                    }
                }
            } finally {
                remove(profile, original)
            }
        }
    }

    @Test
    fun sortingMenuPersistsScopeAndDirectionAcrossNavigationAndRecreation() {
        Configurator.getInstance().waitForIdleTimeout = 200
        val original = app.profile.id
        val theme = app.themeMode
        lateinit var profile: AccountProfile
        ins.runOnMainSync {
            profile = app.profiles.add(CloudProvider.BAIDU)
            app.activateProfile(profile.id)
            app.session.bindAccount("sort-ui-owner")
            bindFixture()
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: CloudModel
                scenario.onActivity {
                    model = ViewModelProvider(it)[CloudModel::class.java]
                    model.account = Account("文件夹排序测试", "", 0, 0, 100)
                }
                browse(model, "/10")
                for ((themeMode, mode, label) in
                    listOf(Triple(ThemeMode.LIGHT, 2, "按大小"), Triple(ThemeMode.DARK, 1, "按修改时间"))) {
                    scenario.onActivity { app.setTheme(themeMode) }
                    menu()
                    if (!model.onlyCurrentFolderSort) {
                        assertFalse(device.hasObject(By.text("同时应用于子文件夹")))
                        await("仅当前文件夹").click()
                    }
                    await("同时应用于子文件夹")
                    eventually("仅当前文件夹未开启") { model.onlyCurrentFolderSort }
                    device.wait(Until.findObject(By.desc("返回上级菜单")), 5000)!!.click()
                    await("新建文件夹")
                    device.wait(Until.findObject(By.textStartsWith("排序方式 ")), 5000)!!.click()
                    await(label).click()
                    eventually("排序未生效") { model.sort == mode && model.sortDescending }
                    await("$label ↓")
                    val dir = File(app.getExternalFilesDir(null), "folder-sort").apply { mkdirs() }
                    device.waitForIdle()
                    device.takeScreenshot(File(dir, "${themeMode.name.lowercase()}-scope.png"))
                    device.dumpWindowHierarchy(File(dir, "${themeMode.name.lowercase()}-scope.xml"))
                    device.pressBack()
                    order(model, mode, true, true)
                    browse(model, "/20")
                    order(model, 0, false, false)
                    browse(model, "/10")
                    order(model, mode, true, true)
                    scenario.recreate()
                    menu()
                    assertTrue(model.onlyCurrentFolderSort)
                    device.click(4, device.displayHeight / 2)
                    assertTrue(device.wait(Until.gone(By.text("仅当前文件夹")), 5000))
                }
                menu()
                await("仅当前文件夹").click()
                eventually("关闭应恢复默认排序") {
                    !model.onlyCurrentFolderSort && model.sort == 0 && !model.sortDescending
                }
                device.pressBack()
                order(model, 0, false, false)
            }
        } finally {
            remove(profile, original)
            ins.runOnMainSync { app.setTheme(theme) }
        }
    }

    /** Run with -e sortRestartPhase write, force-stop the process, then run with read. */
    @Test
    fun persistentFolderSortSurvivesProcessRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("sortRestartPhase")
        val marker = app.getSharedPreferences("sort_restart_verification", 0)
        if (phase != "read") {
            assertFalse("先清理未完成的重启验证", marker.contains("profile"))
            val original = app.profile.id
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.CLOUD115)
                app.activateProfile(profile.id)
                app.session.bindAccount("sort-restart-owner")
                bindFixture()
            }
            val model = model()
            browse(model, "/10")
            ins.runOnMainSync {
                model.setOnlyCurrentFolderSort(true)
                model.changeSort(2)
                model.setSortIncludesChildren(true)
            }
            browse(model, "/20")
            ins.runOnMainSync {
                model.setOnlyCurrentFolderSort(true)
                model.changeSort(1)
                model.changeSort(1)
            }
            browse(model, "/")
            ins.runOnMainSync {
                model.setOnlyCurrentFolderSort(true)
                model.changeSort(0)
                model.updateFoldersFirst(false)
            }
            // Wait for the actual preference file, not another read of the in-memory cache.
            val saved =
                File(app.applicationInfo.dataDir, "shared_prefs/${profile.settingsStorage}.xml")
            eventually("文件夹排序没有写入磁盘") {
                saved.exists() &&
                    saved.readText().let { text ->
                        listOf("/10\" value=\"5\"", "/20\" value=\"2\"", "/\" value=\"1\"")
                            .all(text::contains)
                    }
            }
            marker
                .edit()
                .putString("original", original)
                .putString("profile", profile.id)
                .putInt("pid", Process.myPid())
                .commit()
            if (phase == "write") return
        }
        val id = requireNotNull(marker.getString("profile", null))
        val profile = app.profiles.entries.first { it.id == id }
        val original = requireNotNull(marker.getString("original", null))
        try {
            if (phase == "read")
                assertNotEquals("必须在新进程中验证", marker.getInt("pid", -1), Process.myPid())
            ins.runOnMainSync {
                app.activateProfile(id)
                bindFixture()
            }
            val model = model()
            assertFalse(model.foldersFirst)
            browse(model, "/")
            order(model, 0, true, true)
            browse(model, "/10")
            order(model, 2, true, true)
            browse(model, "/20")
            order(model, 1, false, true)
            browse(model, "/10/child")
            order(model, 2, true, false)
            assertTrue(model.sortSourceDescription.contains("/10"))
        } finally {
            remove(profile, original)
            marker.edit().clear().commit()
        }
    }
}
