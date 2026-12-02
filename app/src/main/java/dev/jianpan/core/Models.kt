package dev.jianpan.core

import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Cloud fields stay intact so operations use fs_id/path, never a display name as identity. */
data class Node(
    val id: Long,
    val path: String,
    val name: String,
    val directory: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
    val category: Int = 0,
    val thumbnail: String = "",
    val md5: String = "",
    val provider: String = "baidu",
    val remoteId: String = id.toString(),
    val pickCode: String = "",
    val sha1: String = "",
    val shareContentUrl: String = "",
) {
    val extension
        get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val video
        get() =
            category == 1 ||
                extension in
                    setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "ts", "flv", "3gp", "m3u8")

    val audio
        get() =
            category == 2 || extension in setOf("mp3", "flac", "m4a", "aac", "ogg", "wav", "opus")

    val text
        get() =
            !directory &&
                extension in
                    setOf(
                        "txt",
                        "md",
                        "markdown",
                        "log",
                        "json",
                        "yaml",
                        "yml",
                        "xml",
                        "csv",
                        "tsv",
                        "ini",
                        "conf",
                        "cfg",
                        "properties",
                        "srt",
                        "ass",
                        "vtt",
                        "lrc",
                        "kt",
                        "java",
                        "py",
                        "js",
                        "html",
                        "css",
                        "sh",
                        "c",
                        "cpp",
                        "h",
                        "rs",
                        "toml",
                        "gradle",
                    )

    val image
        get() =
            category == 3 ||
                extension in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "avif", "bmp")

    fun json() =
        JSONObject()
            .put("fs_id", id)
            .put("path", path)
            .put("server_filename", name)
            .put("isdir", if (directory) 1 else 0)
            .put("size", size)
            .put("server_mtime", modified)
            .put("category", category)
            .put("md5", md5)
            .put("provider", provider)
            .put("remoteId", remoteId)
            .put("pickCode", pickCode)
            .put("sha1", sha1)
            .put("thumbs", JSONObject().put("url3", thumbnail))

    companion object {
        fun from(j: JSONObject) =
            Node(
                j.optLong("fs_id"),
                j.optString("path"),
                j.optString("server_filename", j.optString("path").substringAfterLast('/')),
                j.optInt("isdir") == 1,
                j.optLong("size"),
                j.optLong("server_mtime", j.optLong("local_mtime")),
                j.optInt("category"),
                j.optJSONObject("thumbs")?.let {
                    it.optString("url3", it.optString("url2", it.optString("url1")))
                } ?: "",
                j.optString("md5"),
                provider = j.optString("provider", "baidu"),
                remoteId = j.optString("remoteId", j.optLong("fs_id").toString()),
                pickCode = j.optString("pickCode"),
                sha1 = j.optString("sha1"),
            )
    }
}

data class Account(
    val name: String,
    val avatar: String,
    val vip: Int,
    val used: Long,
    val total: Long,
    val uk: String = "",
)

data class ShareListing(
    val link: ShareLink,
    val shareId: String,
    val owner: String,
    val nodes: List<Node>,
    val directory: String = "/",
    val access: String = "",
)

data class MediaSource(
    val url: String,
    val mime: String? = null,
    val userAgent: String = PanApi.NETDISK_UA,
    val referer: String = PanApi.MEDIA_REFERER,
    val fixedUserAgent: Boolean = false,
    val cookie: String = "",
    val cookieHost: String = "",
    // Non-null only after the transfer probe confirms an exact byte range. Empty = no strong tag.
    val downloadRangeEtag: String? = null,
) {
    val mediaAuth
        get() = cookie.takeIf { it.isNotBlank() }?.let { MediaRequestAuth(it, cookieHost) }
}

class PanException(val code: Int, message: String) : Exception(message)

fun checked(j: JSONObject): JSONObject {
    val code = j.optInt("errno", j.optInt("error_code", 0))
    if (code != 0)
        throw PanException(
            code,
            when (code) {
                -6,
                -7,
                111,
                110 -> "登录已失效，请重新登录百度账号"
                -9 -> "提取码错误或访问权限不足"
                -8,
                -30 -> "目标位置已有同名文件，请更换名称或目录"
                2,
                -3 -> "接口参数被拒绝（$code）"
                4 -> "没有操作权限或文件已经存在（4）"
                10 -> "空间不足"
                12 -> "部分文件操作失败，请刷新后检查结果"
                112,
                113 -> "页面已过期，请重试或重新登录"
                115,
                118,
                8001 -> "百度要求安全验证，请在官方页面完成验证后重试"
                else -> "百度网盘返回错误 $code"
            },
        )
    return j
}

fun nodes(j: JSONObject, key: String = "list"): List<Node> {
    val a = j.optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Node::from) }
}

fun validName(name: String): String {
    val n = name.trim()
    require(
        n.isNotEmpty() &&
            n != "." &&
            n != ".." &&
            n.length <= 255 &&
            n.none { it in "/\\:*?\"<>|\u0000\n\r" }
    ) {
        "名称不能为空，且不能包含 / \\ : * ? 等字符"
    }
    return n
}

fun cloudPath(path: String): String {
    require(
        path.startsWith('/') &&
            path.none { it == '\u0000' || it == '\n' || it == '\r' || it == '\\' }
    ) {
        "请输入以 / 开头的网盘目录"
    }
    require(path.split('/').none { it == ".." || it == "." }) { "目录不能包含 . 或 .." }
    return path.trimEnd('/').ifEmpty { "/" }
}

fun childPath(parent: String, name: String) = cloudPath(parent).trimEnd('/') + "/" + validName(name)

fun parentPath(path: String) = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }

fun bytes(n: Long): String {
    if (n < 1024) return "$n B"
    var v = n.toDouble()
    var i = 0
    val units = arrayOf("KB", "MB", "GB", "TB")
    do {
        v /= 1024
        i++
    } while (v >= 1024 && i < 4)
    return String.format(Locale.ROOT, if (v < 10) "%.1f %s" else "%.0f %s", v, units[i - 1])
}

fun date(n: Long) =
    if (n <= 0) "" else SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.CHINA).format(Date(n * 1000))

fun JSONArray.strings() = (0 until length()).map { getString(it) }

/** Canonicalize supported share hosts before selecting an account or making requests. */
data class ShareLink(val url: String, val shortId: String, val password: String) {
    val provider: CloudProvider
        get() = if (URI(url).host == "115.com") CloudProvider.CLOUD115 else CloudProvider.BAIDU

    companion object {
        private val links =
            Regex(
                "https?://(?:(?:www\\.)?(?:115\\.com|115cdn\\.com|115share\\.com|anxia\\.com)/s/[A-Za-z0-9]+|(?:pan|yun)\\.baidu\\.com/(?:s/[A-Za-z0-9_-]+|(?:share|wap)/(?:init|link)))(?:[?&#][^\\s<>\\\"'，。；（）]*)?",
                RegexOption.IGNORE_CASE,
            )

        private val labeledCode = Regex("(?:提取[码碼]|访问码|訪問碼|接收[码碼]|密[码碼])\\s*[:：]?\\s*([A-Za-z0-9]{4})(?![A-Za-z0-9])")
        fun codeIn(text: String) = labeledCode.find(text)?.groupValues?.get(1).orEmpty()

        fun parse(text: String): ShareLink {
            val matches =
                links
                    .findAll(text)
                    .map { it.value.trimEnd('.', ',', ')', ';', ']', '】') }
                    .distinct()
                    .toList()
            require(matches.size == 1) {
                if (matches.isEmpty()) "未找到 115 或百度网盘分享链接" else "请一次打开一条分享链接"
            }
            val u = URI(matches.single())
            val query =
                (u.rawQuery.orEmpty() + "&" + u.rawFragment.orEmpty())
                    .replace("&amp;", "&")
                    .split('&')
                    .mapNotNull {
                        val pair = it.split('=', limit = 2)
                        if (pair.size == 2)
                            pair[0].lowercase() to URLDecoder.decode(pair[1], "UTF-8")
                        else null
                    }
                    .toMap()
            val password =
                listOf("password", "pwd", "receive_code").firstNotNullOfOrNull { query[it]?.takeIf(String::isNotBlank) }
                    ?: codeIn(text)
            if (u.host.lowercase() !in setOf("pan.baidu.com", "yun.baidu.com"))
                return ShareLink(
                    "https://115.com/s/${u.path.substringAfterLast('/')}",
                    u.path.substringAfterLast('/'),
                    password,
                )
            val id =
                if (u.path.startsWith("/s/", true))
                    u.path.substringAfterLast('/').let { if (it.startsWith('1')) it else "1$it" }
                else
                    query["surl"]?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }?.let { "1$it" }.orEmpty()
            val canonical =
                if (id.isNotBlank()) "https://pan.baidu.com/s/$id"
                else "https://pan.baidu.com${u.rawPath}" + (u.rawQuery?.let { "?$it" } ?: "")
            return ShareLink(canonical, id, password)
        }
    }
}
