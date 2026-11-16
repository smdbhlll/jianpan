package dev.jianpan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jianpan.core.*
import dev.jianpan.transfer.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CleanupRestartTest {
    @Test
    fun persistedRuleAndDeletionPlanSurviveProcessRestart() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val app = ins.targetContext.applicationContext as CloudApp
        val marker = app.getSharedPreferences("cleanup_restart_test", 0)
        when (InstrumentationRegistry.getArguments().getString("cleanupRestartPhase")) {
            "write" -> {
                val original = app.profile.id
                lateinit var profile: AccountProfile
                ins.runOnMainSync {
                    profile = app.profiles.add(CloudProvider.CLOUD115)
                    app.activateProfile(profile.id)
                }
                app.session.importCookie("UID=restart_A1; CID=fixture; SEID=fixture")
                app.session.bindAccount("115:restart-cleanup")
                val filter =
                    MagnetFileFilter(
                        enabled = true,
                        exclude = "sample",
                        types = setOf(MagnetFileType.VIDEO),
                    )
                val task =
                    app.cloudSubmissions.add(
                        CloudSubmission(
                            profile = profile.id,
                            owner = app.session.accountId(),
                            magnet = "magnet:?xt=urn:btih:" + "c".repeat(40),
                            destination = "/77",
                            label = "重启整理验证",
                            status = CLOUD_ACCEPTED,
                            filterSnapshot = filter,
                            folder = OwnedCloudFolder("/77/300", "restart-owned"),
                            cleanup = CLEANUP_RUNNING,
                            cleanupPlan =
                                CleanupPlan(
                                    "/77/300/400",
                                    listOf(
                                        Node(
                                            402,
                                            "/77/300/400/402",
                                            "sample.txt",
                                            false,
                                            10,
                                            provider = "115",
                                            remoteId = "402",
                                            sha1 = "SHA402",
                                        )
                                    ),
                                    1,
                                    1,
                                ),
                        )
                    )
                assertTrue(
                    marker
                        .edit()
                        .putString("task", task.id)
                        .putString("profile", profile.id)
                        .putInt("pid", android.os.Process.myPid())
                        .putString("original", original)
                        .commit()
                )
                ins.runOnMainSync { app.activateProfile(original) }
            }
            "read" -> {
                assertNotEquals(marker.getInt("pid", 0), android.os.Process.myPid())
                val task = app.cloudSubmissions.get(marker.getString("task", "")!!)!!
                assertEquals(CLEANUP_RUNNING, task.cleanup)
                assertEquals("sample", task.filterSnapshot!!.exclude)
                assertFalse(task.filterSnapshot.beforeDownload)
                assertEquals("/77/300", task.folder!!.path)
                assertEquals("402", task.cleanupPlan!!.pending.single().remoteId)
                assertEquals("SHA402", task.cleanupPlan.pending.single().sha1)
                assertEquals(task, CloudSubmissionStore(app).get(task.id))
                app.cloudSubmissions.change(task.id) { it.copy(cleanup = CLEANUP_FAILED) }
                app.cloudSubmissions.remove(task.id)
                val profile =
                    app.profiles.entries.single { it.id == marker.getString("profile", "") }
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                ins.runOnMainSync { app.profiles.remove(profile.id) }
                marker.edit().clear().commit()
            }
            else -> error("Set cleanupRestartPhase=write or read in separate processes")
        }
    }
}
