package dev.jianpan.core

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack

/** A dedicated metadata-only session: no drive credentials, payload downloads or global session. */
class MagnetMetadataResolver(private val cache: File) {
    fun resolve(magnet: String): TorrentManifest {
        val hash = magnetInfoHash(magnet)
        val cached = File(cache, "$hash.torrent")
        if (cached.isFile)
            runCatching { TorrentMetadata.parse(cached.readBytes(), hash) }
                .getOrNull()
                ?.let {
                    return it
                }
        cache.mkdirs()
        val temp = File(cache, "metadata-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val session = SessionManager()
        try {
            val settings =
                SettingsPack().apply {
                    setMaxMetadataSize(4 * 1024 * 1024)
                    setEnableLsd(false)
                    setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
                    setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
                    setInteger(settings_pack.int_types.connections_limit.swigValue(), 40)
                }
            session.start(SessionParams(settings))
            val bytes =
                session.fetchMagnet(MagnetLink.parse(magnet), 45, temp)
                    ?: throw IOException("暂时无法解析磁力文件清单，请重试；未提交下载任务")
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val manifest = TorrentMetadata.parse(bytes, hash)
            // A bounded cache of verified metadata only; cleanup never touches cloud files.
            cache
                .listFiles()
                ?.filter { it.extension == "torrent" && it != cached }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(19)
                ?.forEach { it.delete() }
            runCatching { cached.writeBytes(bytes) }
            return manifest
        } finally {
            session.stop()
            temp.deleteRecursively()
        }
    }
}

fun magnetInfoHash(magnet: String): String {
    val value = MagnetLink.hash(magnet)
    if (value.length == 40) return value
    var bits = 0
    var buffer = 0
    val result = java.io.ByteArrayOutputStream()
    for (ch in value.uppercase(java.util.Locale.ROOT)) {
        val digit = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(ch)
        require(digit >= 0)
        buffer = (buffer shl 5) or digit
        bits += 5
        if (bits >= 8) {
            bits -= 8
            result.write((buffer ushr bits) and 255)
        }
    }
    return result.toByteArray().joinToString("") { "%02x".format(it) }
}

/** Read the original bencoded order, including padding positions, so wanted indices never shift. */
object TorrentMetadata {
    fun parse(data: ByteArray, expectedHash: String): TorrentManifest {
        require(data.size in 1..4 * 1024 * 1024) { "种子元数据大小异常" }
        val reader = Reader(data)
        val top = reader.value() as? Map<*, *> ?: error("种子元数据格式无效")
        require(reader.offset == data.size && reader.infoStart >= 0) { "种子元数据不完整" }
        val actual =
            MessageDigest.getInstance("SHA-1")
                .digest(data.copyOfRange(reader.infoStart, reader.infoEnd))
                .joinToString("") { "%02x".format(it) }
        require(actual.equals(expectedHash, true)) { "文件清单与磁力哈希不一致，未提交下载" }
        val info = top["info"] as? Map<*, *> ?: error("种子缺少文件信息")
        fun text(value: Any?) = (value as? ByteArray)?.toString(Charsets.UTF_8) ?: error("种子文件名无效")
        val name = text(info["name.utf-8"] ?: info["name"])
        val rawFiles = info["files"] as? List<*>
        val files =
            if (rawFiles != null) {
                require(rawFiles.size in 1..20000) { "种子文件数量超出支持范围" }
                rawFiles.mapIndexed { index, raw ->
                    val f = raw as? Map<*, *> ?: error("种子文件条目无效")
                    val parts = (f["path.utf-8"] ?: f["path"]) as? List<*> ?: error("种子路径无效")
                    require(parts.isNotEmpty())
                    val path = parts.joinToString("/") { text(it) }
                    val size = f["length"] as? Long ?: error("种子文件大小无效")
                    val attr = (f["attr"] as? ByteArray)?.toString(Charsets.UTF_8).orEmpty()
                    require(size >= 0 && path.length in 1..4096)
                    require('l' !in attr) { "暂不支持包含符号链接的种子" }
                    TorrentEntry(
                        index,
                        path,
                        size,
                        'p' in attr ||
                            path.startsWith(".pad/") ||
                            path.contains("_____padding_file_"),
                    )
                }
            } else
                listOf(
                    TorrentEntry(
                        0,
                        name,
                        (info["length"] as? Long)?.takeIf { it >= 0 } ?: error("暂不支持此种子格式"),
                    )
                )
        require(files.any { !it.padding }) { "种子中没有可下载文件" }
        files.fold(0L) { sum, f -> Math.addExact(sum, f.size) }
        return TorrentManifest(actual, name.take(512), files)
    }

    private class Reader(val data: ByteArray) {
        var offset = 0
        var infoStart = -1
        var infoEnd = -1
        private var nodes = 0

        fun value(depth: Int = 0): Any {
            require(depth <= 32 && ++nodes < 200000 && offset < data.size) { "种子结构过大或损坏" }
            return when (data[offset].toInt().toChar()) {
                'i' -> {
                    offset++
                    val end = end('e')
                    val n = String(data, offset, end - offset, Charsets.US_ASCII).toLong()
                    offset = end + 1
                    n
                }
                'l' -> {
                    offset++
                    val out = mutableListOf<Any>()
                    while (peek() != 'e') out.add(value(depth + 1))
                    offset++
                    out
                }
                'd' -> {
                    offset++
                    val out = linkedMapOf<String, Any>()
                    while (peek() != 'e') {
                        val key =
                            (value(depth + 1) as? ByteArray)?.toString(Charsets.UTF_8)
                                ?: error("种子字段无效")
                        require(!out.containsKey(key)) { "种子存在重复字段" }
                        val start = offset
                        out[key] = value(depth + 1)
                        if (depth == 0 && key == "info") {
                            infoStart = start
                            infoEnd = offset
                        }
                    }
                    offset++
                    out
                }
                in '0'..'9' -> {
                    val end = end(':')
                    val length = String(data, offset, end - offset, Charsets.US_ASCII).toInt()
                    offset = end + 1
                    require(length >= 0 && length <= data.size - offset)
                    data.copyOfRange(offset, offset + length).also { offset += length }
                }
                else -> error("种子编码无效")
            }
        }

        fun peek(): Char {
            require(offset < data.size)
            return data[offset].toInt().toChar()
        }

        fun end(char: Char): Int {
            var i = offset
            while (i < data.size && data[i].toInt().toChar() != char) i++
            require(i < data.size)
            return i
        }
    }
}
