package dev.jianpan

import java.security.MessageDigest

object TorrentFixture {
    fun encode(value: Any): ByteArray =
        when (value) {
            is ByteArray -> "${value.size}:".toByteArray() + value
            is String -> encode(value.toByteArray())
            is Number -> "i${value}e".toByteArray()
            is List<*> ->
                "l".toByteArray() +
                    value.fold(ByteArray(0)) { a, v -> a + encode(v!!) } +
                    "e".toByteArray()
            is Map<*, *> ->
                "d".toByteArray() +
                    value.entries
                        .sortedBy { it.key.toString() }
                        .fold(ByteArray(0)) { a, e ->
                            a + encode(e.key.toString()) + encode(e.value!!)
                        } +
                    "e".toByteArray()
            else -> error("Unsupported bencode")
        }

    val info =
        encode(
            mapOf(
                "name" to "Fixture",
                "piece length" to 16384,
                "pieces" to ByteArray(20),
                "files" to
                    listOf(
                        mapOf("length" to 1024, "path" to listOf("Episode01.MKV")),
                        mapOf("length" to 128, "path" to listOf(".pad", "128"), "attr" to "p"),
                        mapOf("length" to 256, "path" to listOf("Sample.mp4")),
                        mapOf("length" to 64, "path" to listOf("Subs", "Episode01.srt")),
                        mapOf("length" to 8, "path" to listOf("readme.txt")),
                    ),
            )
        )
    val hash =
        MessageDigest.getInstance("SHA-1").digest(info).joinToString("") { "%02x".format(it) }
    val magnet = "magnet:?xt=urn:btih:$hash"
    val torrent = "d4:info".toByteArray() + info + "e".toByteArray()
}
