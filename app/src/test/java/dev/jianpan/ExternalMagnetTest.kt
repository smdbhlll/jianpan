package dev.jianpan

import dev.jianpan.core.MagnetLink
import org.junit.Assert.*
import org.junit.Test

class ExternalMagnetTest {
    private val hex = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun sharedTextAndSelectedHashesBecomeSingleMagnetLinks() {
        val magnet =
            "magnet:?xt=urn:btih:$hex&dn=Ubuntu%20Linux&tr=https%3A%2F%2Fexample.org%2Fannounce"
        assertEquals(magnet, MagnetLink.fromText("分享文件：\n$magnet\n请保存到自己的目录"))
        assertEquals("magnet:?xt=urn:btih:$hex", MagnetLink.fromText("  $hex  "))
        val base32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        assertEquals(base32.lowercase(), MagnetLink.hash(MagnetLink.fromText(base32)))
        assertTrue(MagnetLink.looksLikeMagnet("分享：$magnet"))
        assertFalse(MagnetLink.looksLikeMagnet("https://115.com/s/example"))
    }

    @Test
    fun multipleLinksInvalidHashAndOversizeTextAreNotSilentlySubmitted() {
        val one = "magnet:?xt=urn:btih:$hex"
        val two = "magnet:?xt=urn:btih:" + "a".repeat(40)
        for (value in
            listOf(
                "$one\n$two",
                "magnet:?xt=urn:btih:invalid",
                "ordinary selected text",
                "x".repeat(32769),
            )) assertThrows(IllegalArgumentException::class.java) { MagnetLink.fromText(value) }
        assertEquals(one, MagnetLink.fromText("$one\n$one"))
    }
}
