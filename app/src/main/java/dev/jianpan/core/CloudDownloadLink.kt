package dev.jianpan.core

import java.net.URLDecoder
import java.util.Locale

/** A 115 URL task. BT-only operations must continue to use MagnetLink. */
@ConsistentCopyVisibility
data class CloudDownloadLink
private constructor(
    val url: String,
    val hash: String,
    val isEd2k: Boolean,
    val name: String? = null,
    val size: Long? = null,
) {
    val identity: String
        get() = if (isEd2k) "ed2k:$hash:$size" else "btih:$hash"

    val label: String
        get() = name ?: "磁力任务 ${hash.take(10)}"

    companion object {
        private val ed2k =
            Regex(
                "ed2k://\\|file\\|([^|\\r\\n]+)\\|([0-9]+)\\|([0-9a-f]{32})\\|" +
                    "(?:[^|\\s]+\\|)*/(?:\\|sources,[^|\\s]+\\|/)?",
                RegexOption.IGNORE_CASE,
            )
        private val inText =
            Regex(
                "magnet:\\?[^\\s<>\"'，。；）]+|" +
                    "ed2k://\\|[^\\r\\n<>]*?\\|/(?:\\|sources,[^|\\s<>]+\\|/)?",
                RegexOption.IGNORE_CASE,
            )
        private val scheme = Regex("magnet:|ed2k:", RegexOption.IGNORE_CASE)

        fun looksLikeLink(text: String) =
            text.contains("ed2k:", true) || MagnetLink.looksLikeMagnet(text)

        fun parse(text: String): CloudDownloadLink {
            val value = text.trim()
            if (!value.startsWith("ed2k:", true)) {
                val magnet = MagnetLink.parse(value)
                return CloudDownloadLink(magnet, magnetInfoHash(magnet), false)
            }
            require(value.length <= 16384 && value.none { it.code < 32 || it.code == 127 }) {
                "ed2k 链接过长或包含无效字符"
            }
            val match = ed2k.matchEntire(value)
            require(match != null) { "请粘贴单条完整 ed2k 文件链接（文件名、大小及 32 位哈希）" }
            val size = match.groupValues[2].toLongOrNull()
            require(size != null && size >= 0) { "ed2k 文件大小无效" }
            // A plus is a literal filename character, not form-encoded whitespace.
            val name = URLDecoder.decode(match.groupValues[1].replace("+", "%2B"), "UTF-8")
            require(name.isNotBlank() && name.none { it.code < 32 || it.code == 127 }) {
                "ed2k 文件名无效"
            }
            return CloudDownloadLink(
                value,
                match.groupValues[3].lowercase(Locale.ROOT),
                true,
                name,
                size,
            )
        }

        fun fromText(text: String): CloudDownloadLink {
            val value = text.trim()
            require(value.length <= 32768) { "传入的链接文字过长" }
            if (!scheme.containsMatchIn(value)) return parse(MagnetLink.fromText(value))
            val links = inText.findAll(value).map { it.value }.toList()
            require(links.size == scheme.findAll(value).count()) { "传入的下载链接不完整或无效" }
            val unique = links.distinct()
            require(unique.size == 1) { "请一次导入一条 magnet 或 ed2k 下载链接" }
            return parse(unique.single())
        }
    }
}
