package dev.jianpan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jianpan.core.SessionStore
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionProfileTest {
    @org.junit.Before
    fun selectBaiduProfile() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val cloud = context.applicationContext as CloudApp
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            cloud.ensureProvider(dev.jianpan.core.CloudProvider.BAIDU)
        }
    }

    @Test
    fun specificCookieWinsWithoutDuplicateSessionHeaders() {
        val session = SessionStore(InstrumentationRegistry.getInstrumentation().targetContext)
        session.clear()
        try {
            session.importCookie("BDUSS=domain-fixture")
            session.saveFromResponse(
                "https://pan.baidu.com/".toHttpUrl(),
                listOf(
                    Cookie.Builder()
                        .name("BDUSS")
                        .value("host-fixture")
                        .hostOnlyDomain("pan.baidu.com")
                        .secure()
                        .path("/")
                        .build()
                ),
            )
            assertEquals(
                "host-fixture",
                session
                    .loadForRequest("https://pan.baidu.com/file".toHttpUrl())
                    .single { it.name == "BDUSS" }
                    .value,
            )
            assertEquals(
                "domain-fixture",
                session
                    .loadForRequest("https://d.pcs.baidu.com/file".toHttpUrl())
                    .single { it.name == "BDUSS" }
                    .value,
            )
            assertTrue(session.loadForRequest("https://example.org/".toHttpUrl()).isEmpty())
            assertTrue(session.loadForRequest("http://pan.baidu.com/".toHttpUrl()).isEmpty())
        } finally {
            session.clear()
        }
    }
}
