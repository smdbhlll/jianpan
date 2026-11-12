package dev.jianpan.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import okhttp3.OkHttpClient
import okhttp3.Request

const val TEXT_PREVIEW_LIMIT = 1024 * 1024L

data class TextDocument(val content: String, val encoding: String)

fun decodeText(bytes: ByteArray): TextDocument {
    fun decode(name: String, offset: Int = 0) =
        Charset.forName(name)
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
            .toString()
    val names =
        when {
            bytes.take(3) == listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) ->
                listOf("UTF-8" to 3)
            bytes.take(2) == listOf(0xFF.toByte(), 0xFE.toByte()) -> listOf("UTF-16LE" to 2)
            bytes.take(2) == listOf(0xFE.toByte(), 0xFF.toByte()) -> listOf("UTF-16BE" to 2)
            else -> listOf("UTF-8" to 0, "GB18030" to 0)
        }
    for ((name, offset) in names) {
        val text = runCatching { decode(name, offset) }.getOrNull() ?: continue
        if (
            text.any { it == '\u0000' } ||
                text.count { it.code < 32 && it !in "\n\r\t\u000C" } > maxOf(2, text.length / 100)
        )
            throw IOException("该文件包含二进制内容，无法作为文本预览")
        return TextDocument(text, name)
    }
    throw IOException("无法识别文本编码，支持 UTF-8、UTF-16 和 GB18030")
}

class TextPreview(
    private val http: OkHttpClient,
    private val api: PanApi,
    private val cache: BoundedCache,
) {
    fun read(owner: String, node: Node): TextDocument {
        require(node.text) { "暂不支持此类型的文本预览" }
        require(node.size <= TEXT_PREVIEW_LIMIT) { "文本预览限 1 MB，请下载后查看此文件" }
        val key = fileCacheKey(owner, "text", node)
        cache.read(key)?.let {
            return decodeText(it)
        }
        val epoch = cache.generation
        val source = api.downloadSource(node)
        val data =
            http
                .newCall(
                    Request.Builder()
                        .url(source.url)
                        .header("User-Agent", source.userAgent)
                        .header("Referer", source.referer)
                        .build()
                )
                .execute()
                .use { r ->
                    if (!r.isSuccessful) throw HttpAccessException(r.code)
                    inspectOriginalResponse(r, node.size, mediaOnly = false)
                    val body = r.body ?: throw IOException("文件内容为空")
                    if (body.contentLength() > TEXT_PREVIEW_LIMIT) throw IOException("文本预览限 1 MB")
                    val output = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val b = ByteArray(16 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val n =
                                input.read(
                                    b,
                                    0,
                                    minOf(b.size, TEXT_PREVIEW_LIMIT.toInt() + 1 - output.size()),
                                )
                            if (n < 0) break
                            output.write(b, 0, n)
                            if (output.size() > TEXT_PREVIEW_LIMIT) throw IOException("文本预览限 1 MB")
                        }
                    }
                    output.toByteArray()
                }
        if (node.size > 0 && data.size.toLong() != node.size) throw IOException("文本未完整读取，请重试")
        val document = decodeText(data)
        cache.write(key, data, epoch)
        return document
    }
}
