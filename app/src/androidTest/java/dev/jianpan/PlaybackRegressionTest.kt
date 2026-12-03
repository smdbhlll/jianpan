package dev.jianpan

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jianpan.core.MediaRequestAuth
import dev.jianpan.core.MediaSource
import dev.jianpan.core.Node
import dev.jianpan.core.OriginalAccess
import dev.jianpan.core.Pan115Api
import dev.jianpan.core.PanApi
import dev.jianpan.playback.PlaybackService
import dev.jianpan.playback.PlayerActivity
import dev.jianpan.ui.CloudModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackRegressionTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app
        get() = ins.targetContext.applicationContext as CloudApp

    private fun eventually(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue("Timed out waiting for fixture", condition())
    }

    @Test
    fun leavingPlayerRemovesNotificationAndDisconnectsSession() {
        app.session.clear()
        ins.uiAutomation.grantRuntimePermission(
            app.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val notifications = app.getSystemService(android.app.NotificationManager::class.java)
        val video = File(app.cacheDir, "exit-regression.mp4")
        ins.context.assets.open("landscape.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        try {
            for (exit in listOf("back", "back-background", "system")) {
                var controller: MediaController? = null
                try {
                    ActivityScenario.launch<PlayerActivity>(
                            Intent(app, PlayerActivity::class.java)
                                .putExtra("url", video.toURI().toString())
                                .putExtra("background", exit != "back")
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
                            controller = future.get(10, TimeUnit.SECONDS)
                            eventually {
                                var playing = false
                                ins.runOnMainSync { playing = controller!!.isPlaying }
                                playing &&
                                    notifications.activeNotifications.any {
                                        it.notification.category ==
                                            android.app.Notification.CATEGORY_TRANSPORT
                                    }
                            }
                            if (exit == "system")
                                androidx.test.uiautomator.UiDevice.getInstance(ins).pressBack()
                            else
                                scenario.onActivity { a ->
                                    a.findViewById<android.view.View>(R.id.player_back)
                                        .performClick()
                                }
                            eventually {
                                var disconnected = false
                                ins.runOnMainSync { disconnected = !controller!!.isConnected }
                                disconnected &&
                                    notifications.activeNotifications.none {
                                        it.notification.category ==
                                            android.app.Notification.CATEGORY_TRANSPORT
                                    }
                            }
                        }
                } finally {
                    ins.runOnMainSync {
                        controller?.release()
                        PlaybackService.endPlayback(app)
                    }
                }
            }
        } finally {
            video.delete()
        }
    }

    @Test
    fun pictureUrlMustKeepVerifiedHeaders() = runBlocking {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val bytes =
            ByteArrayOutputStream()
                .apply {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)
                }
                .toByteArray()
        bitmap.recycle()
        val cookie = "UID=123_A1; CID=fixture-cid; SEID=fixture-seid"
        val auth = MediaRequestAuth(cookie, "cdn.115cdn.net")
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val accepted =
                        if (request.url.host == "cdn.115cdn.net")
                            request.header("User-Agent") == Pan115Api.UA &&
                                request.header("Referer") == Pan115Api.REFERER &&
                                request.header("Cookie") == null &&
                                request.tag(MediaRequestAuth::class.java) == auth
                        else
                            request.header("User-Agent") == "netdisk" &&
                                request.header("Referer") == PanApi.MEDIA_REFERER &&
                                request.tag(MediaRequestAuth::class.java) == null
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(if (accepted) 200 else 403)
                        .message(if (accepted) "OK" else "Forbidden")
                        .body(
                            (if (accepted) bytes else ByteArray(0)).toResponseBody(
                                "image/png".toMediaType()
                            )
                        )
                        .build()
                }
                .build()
        val loader = coil.ImageLoader.Builder(app).okHttpClient(http).diskCache(null).build()
        try {
            val baidu =
                OriginalAccess(http)
                    .prepare(
                        MediaSource("https://pan.baidu.com/review.png", userAgent = "netdisk"),
                        bytes.size.toLong(),
                        mediaOnly = false,
                    )
            val baiduResult =
                loader.execute(
                    app.originalImageRequest(
                        Node(3, "/review.png", "review.png", false, bytes.size.toLong()),
                        baidu,
                    )
                )
            assertTrue(
                "The profile accepted by the probe must also load in PictureDialog; got $baiduResult",
                baiduResult is coil.request.SuccessResult,
            )

            val cloud115 =
                OriginalAccess(http)
                    .prepare(
                        MediaSource(
                            "https://cdn.115cdn.net/review.png",
                            userAgent = Pan115Api.UA,
                            referer = Pan115Api.REFERER,
                            fixedUserAgent = true,
                            cookie = cookie,
                            cookieHost = "cdn.115cdn.net",
                        ),
                        bytes.size.toLong(),
                        mediaOnly = false,
                    )
            val cloud115Request =
                app.originalImageRequest(
                    Node(
                        4,
                        "/review-115.png",
                        "review-115.png",
                        false,
                        bytes.size.toLong(),
                        provider = "115",
                        remoteId = "4",
                    ),
                    cloud115,
                )
            assertNull(cloud115Request.headers["Cookie"])
            val cloud115Result = loader.execute(cloud115Request)
            assertTrue(
                "115 original image must keep MediaRequestAuth tag in Coil; got $cloud115Result",
                cloud115Result is coil.request.SuccessResult,
            )
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun invalidCookieMustFinishRestoration() {
        app.session.clear()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: CloudModel
            scenario.onActivity { a ->
                model = ViewModelProvider(a)[CloudModel::class.java]
                model.loginCookie("invalid-cookie")
            }
            eventually {
                var failed = false
                ins.runOnMainSync { failed = model.error.isNotBlank() && !model.busy }
                failed
            }
            scenario.onActivity {
                assertFalse("Rejected cookies must reset restoringSession", model.restoringSession)
            }
        }
    }

    @Test
    fun samePathInNewAccountMustReplaceOldMedia() {
        app.session.clear()
        val first = File(app.filesDir, "review-landscape.mp4")
        val second = File(app.filesDir, "review-portrait.mp4")
        ins.context.assets.open("landscape.mp4").use { input ->
            first.outputStream().use { input.copyTo(it) }
        }
        ins.context.assets.open("portrait.mp4").use { input ->
            second.outputStream().use { input.copyTo(it) }
        }
        fun intent(file: File, id: Long) =
            Intent(app, PlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("background", true)
                .putExtra(
                    "node",
                    Node(id, "/same.mp4", "same.mp4", false, file.length()).json().toString(),
                )
                .putExtra(
                    "prepared",
                    JSONObject()
                        .put("url", file.toURI().toString())
                        .put("route", "ORIGINAL")
                        .put("userAgent", "netdisk")
                        .put("referer", PanApi.MEDIA_REFERER)
                        .toString(),
                )
        var controller: MediaController? = null
        try {
            app.session.importCookie("BDUSS=review-account-a")
            app.session.bindAccount("111")
            val future =
                MediaController.Builder(
                        app,
                        SessionToken(app, ComponentName(app, PlaybackService::class.java)),
                    )
                    .buildAsync()
            controller = future.get(10, TimeUnit.SECONDS)
            ActivityScenario.launch<PlayerActivity>(intent(first, 1)).use {
                eventually {
                    var loaded = false
                    ins.runOnMainSync {
                        loaded =
                            controller!!.currentMediaItem?.localConfiguration?.uri?.toString() ==
                                first.toURI().toString()
                    }
                    loaded
                }
            }
            app.session.clear()
            app.session.importCookie("BDUSS=review-account-b")
            app.session.bindAccount("222")
            ActivityScenario.launch<PlayerActivity>(intent(second, 2)).use {
                Thread.sleep(1000)
                var actual: String? = null
                ins.runOnMainSync {
                    actual = controller!!.currentMediaItem?.localConfiguration?.uri?.toString()
                }
                assertEquals(
                    "New account must not reuse same-path media from prior account",
                    second.toURI().toString(),
                    actual,
                )
            }
        } finally {
            ins.runOnMainSync {
                controller?.stop()
                controller?.release()
            }
            app.stopService(Intent(app, PlaybackService::class.java))
            app.session.clear()
            first.delete()
            second.delete()
        }
    }
}
