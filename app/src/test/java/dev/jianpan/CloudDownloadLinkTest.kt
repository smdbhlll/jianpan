package dev.jianpan

import dev.jianpan.core.*
import org.junit.Assert.*
import org.junit.Test

class CloudDownloadLinkTest {
    private val md4 = "0123456789ABCDEF0123456789ABCDEF"
    private val ed2k = "ed2k://|file|Ubuntu%20Linux+镜像.iso|5368709120|$md4|/"
    private val magnet = "magnet:?xt=urn:btih:" + "a".repeat(40)

    @Test
    fun fileLinksKeepOriginalUrlAndDecodeFilenameWithoutLosingPlus() {
        val link = CloudDownloadLink.parse("  $ed2k  ")
        assertTrue(link.isEd2k)
        assertEquals(ed2k, link.url)
        assertEquals("Ubuntu Linux+镜像.iso", link.name)
        assertEquals(5368709120L, link.size)
        assertEquals(md4.lowercase(), link.hash)
        assertEquals("ed2k:${md4.lowercase()}:5368709120", link.identity)
        assertEquals(link.name, link.label)
    }

    @Test
    fun aichPartHashesSourcesAndUppercaseSchemeRemainIntact() {
        val variants =
            listOf(
                ed2k.replace("ed2k:", "ED2K:"),
                ed2k.replace("|/", "|h=${"A".repeat(32)}|/"),
                ed2k.replace("|/", "|p=$md4:$md4|/"),
                "$ed2k|sources,192.0.2.1:4662|/",
            )
        for (url in variants) {
            assertEquals(url, CloudDownloadLink.parse(url).url)
            assertEquals(url, CloudDownloadLink.fromText("下载：$url\n请保存").url)
        }
        assertEquals(
            "ed2k://|file|文件 name.iso|0|$md4|/",
            CloudDownloadLink.parse("ed2k://|file|文件 name.iso|0|$md4|/").url,
        )
    }

    @Test
    fun sharedTextAcceptsOneLinkAndDuplicateCopies() {
        assertTrue(CloudDownloadLink.looksLikeLink("下载：$ed2k"))
        assertFalse(CloudDownloadLink.looksLikeLink("https://115.com/s/example"))
        assertEquals(ed2k, CloudDownloadLink.fromText("文件：\n$ed2k\n下载地址").url)
        assertEquals(ed2k, CloudDownloadLink.fromText("$ed2k\n$ed2k").url)
    }

    @Test
    fun malformedFileLinksCannotBeSubmitted() {
        for (url in
            listOf(
                ed2k.dropLast(2),
                ed2k.replace(md4, "not-a-hash"),
                ed2k.replace("5368709120", "-1"),
                ed2k.replace("5368709120", "9223372036854775808"),
                ed2k.replace("Ubuntu%20Linux+镜像.iso", ""),
                ed2k.replace("Ubuntu%20Linux+镜像.iso", "%00name"),
                ed2k.replace("Ubuntu%20Linux+镜像.iso", "%ZZname"),
                ed2k.replace("|file|", "|server|"),
                "$ed2k\n$ed2k",
                "$ed2k trailing text",
                ed2k.replace("Ubuntu", "x".repeat(16385)),
            )) assertThrows(url.take(120), IllegalArgumentException::class.java) {
            CloudDownloadLink.parse(url)
        }
    }

    @Test
    fun mixedOrMultipleDifferentLinksAndTruncatedLinksAreRejected() {
        for (text in
            listOf(
                "$ed2k\n$magnet",
                "$ed2k\n${ed2k.replace(md4, "a".repeat(32))}",
                "$magnet\ned2k://|file|incomplete",
                "ed2k://|file|incomplete",
                "x".repeat(32769),
            )) assertThrows(IllegalArgumentException::class.java) {
            CloudDownloadLink.fromText(text)
        }
    }

    @Test
    fun magnetAndBareHashBehaviorAndBase32IdentityArePreserved() {
        assertEquals(magnet, CloudDownloadLink.parse(magnet).url)
        assertFalse(CloudDownloadLink.parse(magnet).isEd2k)
        assertEquals(magnet, CloudDownloadLink.fromText("a".repeat(40)).url)
        val base32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val link = CloudDownloadLink.fromText(base32)
        assertEquals("btih:${magnetInfoHash(link.url)}", link.identity)
        assertEquals(40, link.hash.length)
        assertThrows(IllegalArgumentException::class.java) { MagnetLink.parse(ed2k) }
    }
}
