package dev.jianpan.playback

import android.net.Uri
import android.util.Xml
import dev.jianpan.CloudApp
import dev.jianpan.LinkedDrive
import dev.jianpan.core.HttpAccessException
import dev.jianpan.core.Node
import dev.jianpan.core.fileCacheKey
import dev.jianpan.core.inspectOriginalResponse
import dev.jianpan.core.mediaSource
import dev.jianpan.core.parentPath
import java.io.InputStream
import kotlin.math.roundToLong
import okhttp3.Request
import okio.buffer
import okio.source
import org.xmlpull.v1.XmlPullParser

internal data class Danmaku(
    val timeMs: Long,
    val mode: Int,
    val size: Int,
    val color: Int,
    val user: String,
    val text: String,
)

internal fun matchingDanmaku(video: Node, files: List<Node>): Node? {
    val parent = parentPath(video.path)
    val stem = video.name.substringBeforeLast('.')
    val candidates = files.filter {
        !it.directory && it.provider == video.provider && parentPath(it.path) == parent && it.extension == "xml"
    }
    // Prefer recording.xml to recording.mp4.xml. Keep case distinctions in the stem.
    return candidates.firstOrNull { it.name.substringBeforeLast('.') == stem }
        ?: candidates.firstOrNull { it.name.substringBeforeLast('.') == video.name }
}

private const val MAX_XML_BYTES = 12L * 1024 * 1024
private const val MAX_COMMENTS = 100_000

private fun parseComment(fields: String, user: String, text: String): Danmaku? {
    val parts = fields.split(',', limit = 5)
    val seconds = parts.first().toDoubleOrNull() ?: return null
    if (!seconds.isFinite() || seconds < 0 || seconds > Long.MAX_VALUE / 1000) return null
    val mode = parts.getOrNull(1)?.toIntOrNull() ?: return null
    if (mode !in 1..5 || text.isBlank()) return null
    val size = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(12, 50) ?: 25
    val color = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it in 0..0xffffff } ?: 0xffffff
    return Danmaku(
        (seconds * 1000).roundToLong(), mode, size, color or 0xff000000.toInt(),
        user.take(80).trim(), text.take(512).trim().replace('\n', ' ').replace('\r', ' '),
    )
}

internal fun parseDanmaku(bytes: ByteArray): List<Danmaku> {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(bytes.inputStream(), null)
    val comments = ArrayList<Danmaku>()
    while (true) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        when (parser.nextToken()) {
            XmlPullParser.DOCDECL -> error("不支持带有文档类型声明的弹幕")
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.START_TAG -> if (parser.name == "d") {
                val fields = parser.getAttributeValue(null, "p") ?: continue
                val user = parser.getAttributeValue(null, "user").orEmpty()
                val comment = parseComment(fields, user, parser.nextText()) ?: continue
                check(comments.size < MAX_COMMENTS) { "弹幕超过 10 万条" }
                comments.add(comment)
            }
        }
    }
    check(comments.isNotEmpty()) { "没有可显示的弹幕" }
    comments.sortBy { it.timeMs }
    return comments
}

private fun readXml(stream: InputStream): ByteArray = stream.source().buffer().use { source ->
    check(!source.request(MAX_XML_BYTES + 1)) { "弹幕文件超过 12 MB" }
    source.readByteArray()
}

internal fun CloudApp.localDanmaku(uri: Uri): List<Danmaku> {
    require(uri.scheme == "content")
    val stream = contentResolver.openInputStream(uri) ?: error("无法读取弹幕文件")
    return parseDanmaku(readXml(stream))
}

internal fun CloudApp.cloudDanmaku(drive: LinkedDrive, video: Node, refresh: Boolean): List<Danmaku> {
    val parent = parentPath(video.path)
    val owner = drive.owner
    val epoch = cache.generation
    val cached = directoryCache.read(owner, parent)
    val files = if (!refresh && cached?.fresh == true) cached.files else {
        val listing = drive.api.list(parent)
        check(drive.valid())
        directoryCache.write(owner, parent, listing, epoch)
        listing
    }
    val xml = matchingDanmaku(video, files) ?: return emptyList()
    check(xml.size <= MAX_XML_BYTES) { "弹幕文件超过 12 MB" }
    val key = fileCacheKey(owner, "danmaku", xml)
    if (!refresh) cache.read(key)?.let { return parseDanmaku(it) }
    check(drive.valid())
    val request = Request.Builder().mediaSource(drive.api.downloadSource(xml)).build()
    val bytes = drive.client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw HttpAccessException(response.code)
        inspectOriginalResponse(response, xml.size, mediaOnly = false)
        val body = response.body ?: error("弹幕文件为空")
        readXml(body.byteStream())
    }
    check(xml.size <= 0 || bytes.size.toLong() == xml.size) { "弹幕文件读取不完整" }
    val comments = parseDanmaku(bytes)
    if (drive.valid()) cache.write(key, bytes, epoch)
    return comments
}
