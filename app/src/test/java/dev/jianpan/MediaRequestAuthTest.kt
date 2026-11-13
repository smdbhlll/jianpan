package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.playback.HdrMode
import dev.jianpan.playback.HdrPolicy
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class MediaRequestAuthTest {
    private val cookie = "UID=123_A1; CID=fixture-cid; SEID=fixture-seid"

    @Test
    fun playbackGrantCanAuthorizeItsCdnWhileTheDefaultCookieJarCannot() {
        val auth = MediaRequestAuth(cookie, "cdn.115cdn.net")
        assertTrue(auth.permits("https://cdn.115cdn.net/video?token=fixture".toHttpUrl(), cookie))
        assertTrue(
            auth.permits(
                "https://cdn.115cdn.net/video".toHttpUrl(),
                "SEID=fixture-seid; UID=123_A1; CID=fixture-cid; other=ignored",
            )
        )
    }

    @Test
    fun logoutRotationCrossHostAndCleartextRevokePlaybackGrant() {
        val auth = MediaRequestAuth(cookie, "cdn.115cdn.net")
        assertFalse(auth.permits("https://cdn.115cdn.net/video".toHttpUrl(), ""))
        assertFalse(
            auth.permits(
                "https://cdn.115cdn.net/video".toHttpUrl(),
                cookie.replace("fixture-seid", "new-session"),
            )
        )
        for (url in
            listOf(
                "http://cdn.115cdn.net/video",
                "https://other.115cdn.net/video",
                "https://cdn.115cdn.net.evil.org/video",
                "https://example.org/video",
            )) assertFalse(auth.permits(url.toHttpUrl(), cookie))
        assertFalse(
            MediaRequestAuth(cookie, "example.aliyuncs.com")
                .permits("https://example.aliyuncs.com/video".toHttpUrl(), cookie)
        )
    }

    @Test
    fun playbackRegistryUsesOpaqueIdentifiersAndCanBeCleared() {
        val registry = MediaAuthRegistry()
        val auth = MediaRequestAuth(cookie, "cdn.115cdn.com")
        val id = registry.put(auth)
        assertFalse(id.contains("fixture"))
        assertEquals(auth, registry.get(id))
        registry.clear()
        assertNull(registry.get(id))
    }

    @Test
    fun hdrPolicyPreservesNativeWhenScreenSupportsHdrAndSkipsSdrContent() {
        assertFalse(HdrPolicy.requestSdr(HdrMode.AUTO, 37, true, true))
        assertFalse(HdrPolicy.requestSdr(HdrMode.SDR, 37, false, false))
        assertFalse(HdrPolicy.requestSdr(HdrMode.NATIVE, 37, true, false))
        assertFalse(HdrPolicy.requestSdr(HdrMode.SDR, 30, true, false))
        assertTrue(HdrPolicy.requestSdr(HdrMode.AUTO, 37, true, false))
        assertTrue(HdrPolicy.requestSdr(HdrMode.SDR, 37, true, true))
    }
}
