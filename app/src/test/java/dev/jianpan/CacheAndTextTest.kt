package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.playback.gestureSpeed
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class CacheAndTextTest {
    @Test
    fun avatarsIgnoreExpiringSignaturesButKeepAccountAndImageIdentity() {
        assertEquals(
            avatarCacheKey("115:a", "https://avatar.example/a.jpg?id=4&token=old&t=1"),
            avatarCacheKey("115:a", "https://avatar.example/a.jpg?id=4&token=new&t=2"),
        )
        assertNotEquals(
            avatarCacheKey("a", "https://avatar.example/a"),
            avatarCacheKey("b", "https://avatar.example/a"),
        )
        assertNotEquals(
            avatarCacheKey("a", "https://avatar.example/a?id=1"),
            avatarCacheKey("a", "https://avatar.example/a?id=2"),
        )
    }

    @Test
    fun recentSearchesAreAccountScopedAndInvalidationRejectsInflightResults() {
        val cache = SearchCache()
        val files = listOf(Node(1, "/a", "a", false))
        cache.write("alice", "a", files, cache.generation)
        assertEquals(files, cache.read("alice", "a"))
        assertNull(cache.read("bob", "a"))
        assertNull(cache.read("alice", "a", "/video"))
        cache.write("alice", "a", emptyList(), cache.generation, "/video")
        assertEquals(emptyList<Node>(), cache.read("alice", "a", "/video"))
        assertEquals(files, cache.read("alice", "a"))
        val old = cache.generation
        cache.invalidate()
        cache.write("alice", "a", files, old)
        assertNull(cache.read("alice", "a"))
    }

    @Test
    fun lruBudgetResizeAndClearRejectInflightWrites() {
        val folder = Files.createTempDirectory("cache").toFile()
        val cache = BoundedCache(folder, 12)
        cache.write("a", ByteArray(6) { 1 })
        Thread.sleep(10)
        cache.write("b", ByteArray(6) { 2 })
        Thread.sleep(10)
        assertNotNull(cache.read("a"))
        cache.write("c", ByteArray(6) { 3 })
        assertNull(cache.read("b"))
        assertNotNull(cache.read("a"))
        assertTrue(cache.size() <= 12)
        cache.resize(6)
        assertTrue(cache.size() <= 6)
        val epoch = cache.generation
        cache.clear()
        cache.write("inflight", byteArrayOf(1), epoch)
        assertEquals(0, cache.size())
        assertTrue(folder.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun directoryCachePreservesThumbnailsAndSeparatesAccounts() {
        val disk = BoundedCache(Files.createTempDirectory("directories").toFile(), 1024 * 1024)
        val original = Node(8, "/资料", "资料", true, thumbnail = "https://pan.baidu.com/thumb")
        DirectoryCache(disk).write("alice", "/", listOf(original), disk.generation)
        val restored = DirectoryCache(disk)
        assertEquals(original, restored.read("alice", "/")!!.files.single())
        assertNull(restored.read("bob", "/"))
        restored.invalidate("alice", listOf("/"))
        assertNull(restored.read("alice", "/"))
    }

    @Test
    fun decodeBomUtf8ChineseAndGb18030WithoutRenderingHtml() {
        assertEquals("你好\n文本", decodeText("你好\n文本".toByteArray()).content)
        assertEquals("中文内容", decodeText("中文内容".toByteArray(charset("GB18030"))).content)
        val utf16 = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + "文本".toByteArray(Charsets.UTF_16LE)
        assertEquals("文本", decodeText(utf16).content)
        assertEquals("UTF-16LE", decodeText(utf16).encoding)
        assertEquals(
            "<script>text()</script>",
            decodeText("<script>text()</script>".toByteArray()).content,
        )
        assertThrows(java.io.IOException::class.java) { decodeText(byteArrayOf(0, 1, 2, 3, 0)) }
    }

    @Test
    fun gestureIsLessSensitiveWithOneDecimalAndDeadZone() {
        assertEquals(2f, gestureSpeed(5f, 1000f, 2f), 0f)
        assertEquals(2.3f, gestureSpeed(200f, 1000f, 2f), .001f)
        assertEquals(1.7f, gestureSpeed(-200f, 1000f, 2f), .001f)
        for (dx in -2000..2000 step 7) {
            val speed = gestureSpeed(dx.toFloat(), 1000f, 2f)
            assertTrue(speed in .5f..5f)
            assertEquals((speed * 10).toInt().toFloat(), speed * 10, .001f)
        }
    }
}
