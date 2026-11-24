package dev.jianpan.core

import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class SharePreviewSource(val url: HttpUrl, val thumbnail: Boolean)

private fun CloudProvider.acceptsPreview(url: HttpUrl): Boolean {
    val domains = when (this) {
        CloudProvider.BAIDU -> listOf("baidu.com", "baidupcs.com", "bdstatic.com")
        CloudProvider.CLOUD115 -> listOf("115.com", "115cdn.com", "115cdn.net", "115vod.com", "115-vod.com")
    }
    return url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        domains.any { url.host == it || url.host.endsWith(".$it") }
}

fun sharePreviewSource(link: ShareLink, node: Node): SharePreviewSource? {
    if (node.directory || node.provider != link.provider.id) return null
    fun source(raw: String, thumbnail: Boolean) = raw.toHttpUrlOrNull()
        ?.takeIf(link.provider::acceptsPreview)?.let { SharePreviewSource(it, thumbnail) }
    if (node.text && node.size <= TEXT_PREVIEW_LIMIT) source(node.shareContentUrl, false)?.let { return it }
    return source(node.thumbnail, true) ?: if (node.image || node.text) source(node.shareContentUrl, false) else null
}

fun readSharePreview(http: OkHttpClient, link: ShareLink, node: Node, source: SharePreviewSource): ByteArray {
    val text = node.text && !source.thumbnail
    val limit = if (text) TEXT_PREVIEW_LIMIT else 8L * 1024 * 1024
    require(source.thumbnail || node.size <= limit) { "文件超过预览大小限制，请在官方分享页查看" }
    val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    var url = source.url
    repeat(5) {
        require(link.provider.acceptsPreview(url)) { "不是该网盘的预览地址" }
        val request = Request.Builder().url(url).header("Referer", link.url.substringBefore('?', link.url))
            .header("User-Agent", if (link.provider == CloudProvider.CLOUD115) Pan115Api.UA else PanApi.DESKTOP_UA).build()
        client.newCall(request).execute().use { response ->
            if (response.isRedirect) {
                url = response.header("Location")?.let(url::resolve) ?: throw IOException("无效的预览跳转")
            } else {
                if (!response.isSuccessful) throw IOException("分享预览返回 HTTP ${response.code}")
                if (!source.thumbnail) inspectOriginalResponse(response, node.size, mediaOnly = false)
                val body = response.body ?: throw IOException("没有返回预览内容")
                if (body.contentLength() > limit || body.source().request(limit + 1)) throw IOException("文件超过预览大小限制")
                val data = body.bytes()
                if (!source.thumbnail && node.size > 0 && node.size != data.size.toLong()) throw IOException("文件内容不完整")
                return data
            }
        }
    }
    throw IOException("预览跳转过多")
}
