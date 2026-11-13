package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.jianpan.core.*
import dev.jianpan.playback.*
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackHistoryTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private val device
        get() = UiDevice.getInstance(ins)

    private class FakeApi(delegate: CloudApi) : CloudApi by delegate {
        @Volatile var remote: RemotePlaybackProgress? = null
        @Volatile var readGate: CountDownLatch? = null
        @Volatile var writeGate: CountDownLatch? = null
        @Volatile var failWrite = false
        val writes = CopyOnWriteArrayList<Pair<Long, Boolean>>()
        val reads = java.util.concurrent.atomic.AtomicInteger()

        override fun withClient(client: OkHttpClient): CloudApi = this

        override fun playbackProgress(file: Node): RemotePlaybackProgress? {
            reads.incrementAndGet()
            readGate?.await(15, TimeUnit.SECONDS)
            return remote
        }

        override fun savePlaybackProgress(
            file: Node,
            positionSeconds: Long,
            completed: Boolean,
        ): Boolean {
            writes.add(positionSeconds to completed)
            writeGate?.await(15, TimeUnit.SECONDS)
            if (failWrite) throw IOException("fixture offline")
            return true
        }
    }

    private inner class Fixture(provider: CloudProvider = CloudProvider.CLOUD115) : AutoCloseable {
        val previous = app.profile.id
        lateinit var profile: AccountProfile
        lateinit var api: FakeApi
        lateinit var owner: String
        val media = File(app.cacheDir, "history-${System.nanoTime()}.mp4")
        val node: Node
        val syncBefore = app.playbackHistory.sync115

        init {
            Configurator.getInstance().waitForIdleTimeout = 200
            ins.context.assets.open("landscape.mp4").use { input ->
                media.outputStream().use { input.copyTo(it) }
            }
            ins.runOnMainSync {
                profile = app.profiles.add(provider)
                app.activateProfile(profile.id)
                app.session.importCookie(
                    if (provider == CloudProvider.CLOUD115)
                        "UID=123_test; CID=fixture; SEID=fixture"
                    else "BDUSS=fixture-only"
                )
                app.session.bindAccount(profile.id)
                owner = app.session.accountId()
                api = FakeApi(app.api)
                app.javaClass.getDeclaredField("api").apply { isAccessible = true }.set(app, api)
                app.playbackHistory.updateSync115(true)
            }
            node =
                Node(
                    75001,
                    "/75001",
                    "progress.mp4",
                    false,
                    media.length(),
                    provider = provider.id,
                    pickCode = "fixture-pick",
                )
        }

        fun launch(): ActivityScenario<PlayerActivity> =
            ActivityScenario.launch(
                Intent(app, PlayerActivity::class.java)
                    .putExtra("node", node.json().toString())
                    .putExtra("owner", owner)
                    .putExtra(
                        "prepared",
                        JSONObject()
                            .put("url", media.toURI().toString())
                            .put(
                                "route",
                                if (node.provider == "115") "OPEN115_ORIGINAL" else "ORIGINAL",
                            )
                            .put("userAgent", "fixture")
                            .put("referer", "https://115.com/")
                            .toString(),
                    )
            )

        override fun close() {
            api.readGate?.countDown()
            api.writeGate?.countDown()
            ins.runOnMainSync {
                PlaybackService.endPlayback(app)
                app.playbackHistory.updateSync115(syncBefore)
                app.activateProfile(previous)
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(profile.id)
            }
            app.getSharedPreferences("playback_progress", 0)
                .edit()
                .remove(playbackProgressKey(owner, node))
                .commit()
            media.delete()
        }
    }

    private fun connect(): MediaController {
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        ins.runOnMainSync {
            future =
                MediaController.Builder(
                        app,
                        SessionToken(app, ComponentName(app, PlaybackService::class.java)),
                    )
                    .buildAsync()
        }
        return future.get(15, TimeUnit.SECONDS)
    }

    private fun eventually(label: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < end) {
            var ok = false
            ins.runOnMainSync { ok = condition() }
            if (ok) return
            Thread.sleep(80)
        }
        fail(label)
    }

    @Test
    fun baiduDecoderResumesAndPersistsPauseSeekAndExit() {
        Fixture(CloudProvider.BAIDU).use { f ->
            val session = app.playbackHistory.open(f.owner, f.node)!!
            runBlocking { session.restore() }
            session.finishRestore()
            session.record(6000, 25000, false, true)
            f.launch().use { scenario ->
                val c = connect()
                try {
                    eventually("Decoder must resume local position") {
                        c.isPlaying && c.videoSize.width > 0 && c.currentPosition in 6000..14000
                    }
                    ins.runOnMainSync {
                        c.pause()
                        c.seekTo(12000)
                    }
                    eventually("Seek and pause must persist") {
                        session.local?.positionMs == 12000L
                    }
                    scenario.recreate()
                    eventually("Recreation must keep the service position") {
                        c.currentPosition == 12000L
                    }
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_back).performClick()
                    }
                    eventually("Exit must preserve position") {
                        PlaybackHistory(app).read(f.owner, f.node)?.positionMs == 12000L
                    }
                    assertTrue(f.api.writes.isEmpty())
                } finally {
                    ins.runOnMainSync { c.release() }
                }
            }
        }
    }

    @Test
    fun late115ProgressWaitsForChoiceSurvivesRecreationAndSavesSeeks() {
        Fixture().use { f ->
            f.api.remote = RemotePlaybackProgress(18000, System.currentTimeMillis())
            f.api.readGate = CountDownLatch(1)
            f.launch().use { scenario ->
                val c = connect()
                try {
                    eventually("Decoder must not wait for cloud history") {
                        c.isPlaying && c.videoSize.width > 0
                    }
                    ins.runOnMainSync {
                        c.pause()
                        c.seekTo(2000)
                    }
                    f.api.readGate!!.countDown()
                    assertTrue(device.wait(Until.hasObject(By.textStartsWith("继续上次播放")), 8000))
                    ins.runOnMainSync { assertEquals(2000, c.currentPosition.toInt()) }
                    assertTrue(
                        "No near-zero progress may overwrite cloud while choice is pending",
                        f.api.writes.isEmpty(),
                    )
                    scenario.recreate()
                    assertTrue(device.wait(Until.hasObject(By.textStartsWith("继续上次播放")), 8000))
                    assertTrue(f.api.writes.isEmpty())
                    device.executeShellCommand(
                        "screencap -p /data/local/tmp/jianpan-history-choice.png"
                    )
                    device.findObject(By.textStartsWith("继续上次播放")).click()
                    eventually("Continue must seek and upload the chosen position") {
                        c.currentPosition == 18000L && f.api.writes.lastOrNull()?.first == 18L
                    }
                    ins.runOnMainSync { c.seekTo(8000) }
                    eventually(
                        "Backward seeking must upload, not retain the largest watched time"
                    ) {
                        f.api.writes.lastOrNull()?.first == 8L
                    }
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_back).performClick()
                    }
                    eventually("Exit must retain backward seek") {
                        app.playbackHistory.read(f.owner, f.node)?.positionMs == 8000L
                    }
                } finally {
                    ins.runOnMainSync { c.release() }
                }
            }
        }
    }

    @Test
    fun writesCoalesceRetryPreserveLocalAndRespectAccountAndSyncSwitch() {
        Fixture().use { f ->
            val session = app.playbackHistory.open(f.owner, f.node)!!
            runBlocking { session.restore() }
            session.finishRestore()
            f.api.writeGate = CountDownLatch(1)
            session.record(10000, 100000, false, true)
            eventually("First request must start") { f.api.writes.size == 1 }
            session.record(20000, 100000, false, true)
            session.record(30000, 100000, false, true)
            f.api.writeGate!!.countDown()
            eventually("Latest pending position must win") {
                f.api.writes.lastOrNull()?.first == 30L && session.local?.pendingSync == false
            }
            assertEquals(listOf(10L, 30L), f.api.writes.map { it.first })
            f.api.failWrite = true
            session.record(40000, 100000, false, true)
            eventually("Failure must preserve unsynced local progress") {
                session.status.contains("失败") && session.local?.pendingSync == true
            }
            assertEquals(40000L, PlaybackHistory(app).read(f.owner, f.node)!!.positionMs)
            f.api.failWrite = false
            session.record(41000, 100000, false, true)
            eventually("Next save must retry") { session.local?.pendingSync == false }
            ins.runOnMainSync { app.playbackHistory.updateSync115(false) }
            val count = f.api.writes.size
            session.record(50000, 100000, false, true)
            assertEquals(50000L, session.local!!.positionMs)
            Thread.sleep(300)
            assertEquals(count, f.api.writes.size)
            ins.runOnMainSync { app.activateProfile(f.previous) }
            session.record(60000, 100000, false, true)
            assertEquals(50000L, session.local!!.positionMs)
            assertNull(app.playbackHistory.open(f.owner, f.node))
            assertEquals(count, f.api.writes.size)
        }
    }

    @Test
    fun audioOnlyBackgroundPlaybackRecordsOnServiceHeartbeat() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                val c = connect()
                try {
                    eventually("Video must decode") { c.isPlaying && c.videoSize.width > 0 }
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_audio).performClick()
                    }
                    device.pressHome()
                    eventually("Background service must record and sync progress") {
                        (app.playbackHistory.read(f.owner, f.node)?.positionMs ?: 0) >= 5000 &&
                            f.api.writes.any { it.first >= 5 }
                    }
                    ins.runOnMainSync { assertTrue(c.isPlaying) }
                } finally {
                    ins.runOnMainSync {
                        PlaybackService.endPlayback(app)
                        c.release()
                    }
                }
            }
        }
    }

    /** Run with -e historyRestartPhase write, force-stop, then run with read. */
    @Test
    fun progressAndSyncPreferenceSurviveProcessRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("historyRestartPhase")
        val marker = app.getSharedPreferences("history_restart_verification", 0)
        val node = Node(75002, "/75002", "restart.mp4", false, 12345)
        if (phase != "read") {
            assertFalse(
                "Clean up incomplete restart verification first",
                marker.contains("profile"),
            )
            val original = app.profile.id
            val syncBefore = app.playbackHistory.sync115
            lateinit var profile: AccountProfile
            ins.runOnMainSync {
                profile = app.profiles.add(CloudProvider.BAIDU)
                app.activateProfile(profile.id)
                app.session.bindAccount("history-restart-fixture")
                app.playbackHistory.updateSync115(false)
            }
            val owner = app.session.accountId()
            val session = app.playbackHistory.open(owner, node)!!
            runBlocking { session.restore() }
            session.finishRestore()
            session.record(13000, 100000, false, true)
            val saved = File(app.applicationInfo.dataDir, "shared_prefs/playback_progress.xml")
            eventually("Progress must reach disk before force-stop") {
                saved.exists() && saved.readText().contains(playbackProgressKey(owner, node))
            }
            marker
                .edit()
                .putString("original", original)
                .putString("profile", profile.id)
                .putString("owner", owner)
                .putBoolean("syncBefore", syncBefore)
                .putInt("pid", android.os.Process.myPid())
                .commit()
            if (phase == "write") return
        }
        val owner = marker.getString("owner", null)!!
        val id = marker.getString("profile", null)!!
        val profile = app.profiles.entries.first { it.id == id }
        try {
            if (phase == "read")
                assertNotEquals(marker.getInt("pid", -1), android.os.Process.myPid())
            val progress = app.playbackHistory.read(owner, node)!!
            assertEquals(13000L, progress.resumePosition())
            assertEquals(100000L, progress.durationMs)
            assertFalse(app.playbackHistory.sync115)
            assertEquals(owner, app.session.accountId())
        } finally {
            ins.runOnMainSync {
                app.playbackHistory.updateSync115(marker.getBoolean("syncBefore", true))
                app.activateProfile(marker.getString("original", null)!!)
                SessionStore(app, profile.provider, profile.sessionStorage).clear()
                app.profiles.remove(id)
            }
            app.getSharedPreferences("playback_progress", 0)
                .edit()
                .remove(playbackProgressKey(owner, node))
                .commit()
            marker.edit().clear().commit()
        }
    }

    @Test
    fun naturalCompletionSyncsWatchEndAndNextPlaybackRestarts() {
        Fixture().use { f ->
            f.launch().use { scenario ->
                val c = connect()
                try {
                    eventually("Video must decode") { c.isPlaying && c.videoSize.width > 0 }
                    ins.runOnMainSync { c.seekTo(24500) }
                    eventually("Natural completion must sync watch_end") {
                        app.playbackHistory.read(f.owner, f.node)?.completed == true &&
                            f.api.writes.any { it.second }
                    }
                    assertEquals(0L, app.playbackHistory.read(f.owner, f.node)!!.resumePosition())
                    scenario.onActivity {
                        it.findViewById<android.view.View>(R.id.player_back).performClick()
                    }
                } finally {
                    ins.runOnMainSync { c.release() }
                }
            }
        }
    }

    @Test
    fun queuedHistoryReadIsDiscardedAfterAccountSwitch() {
        Fixture().use { f ->
            val session = app.playbackHistory.open(f.owner, f.node)!!
            runBlocking { session.restore() }
            session.finishRestore()
            f.api.writeGate = CountDownLatch(1)
            session.record(10000, 100000, false, true)
            eventually("Write must hold the file lock") { f.api.writes.size == 1 }
            session.beginRestore()
            runBlocking {
                val pendingRead =
                    async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        session.restore()
                    }
                ins.runOnMainSync { app.activateProfile(f.previous) }
                f.api.writeGate!!.countDown()
                pendingRead.await()
            }
            assertEquals("No queued read may start under an inactive profile", 1, f.api.reads.get())
        }
    }
}
