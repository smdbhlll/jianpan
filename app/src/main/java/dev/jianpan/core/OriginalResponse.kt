package dev.jianpan.core

import java.io.IOException
import okhttp3.Response
import org.json.JSONObject

/** Inspect without consuming the stream or truncating an existing partial download. */
fun inspectOriginalResponse(r: Response, expectedSize: Long, mediaOnly: Boolean) {
    val body = r.body ?: throw IOException("原文件内容为空")
    val total =
        if (r.code == 206)
            r.header("Content-Range").orEmpty().substringAfterLast('/').toLongOrNull() ?: -1
        else body.contentLength()
    if (expectedSize > 0 && total >= 0 && total != expectedSize)
        throw IOException("原文件大小不匹配，已拒绝错误响应")
    val sample = r.peekBody(4096)
    if (sample.contentLength() == 0L && expectedSize > 0) throw IOException("原文件内容为空")
    val prefix = sample.string().trimStart('\uFEFF', ' ', '\n', '\r', '\t')
    val type = body.contentType()?.toString().orEmpty()
    val knownFile = expectedSize > 0 && total == expectedSize
    val attachment = r.header("Content-Disposition").orEmpty().contains("attachment", true)
    if (prefix.startsWith("#EXTM3U") && (mediaOnly || !knownFile))
        throw IOException("返回了转码列表，不能作为原文件")
    if (mediaOnly || (!knownFile && !attachment)) {
        if (prefix.startsWith('{') || type.contains("json", true)) {
            runCatching { JSONObject(prefix) }.getOrNull()?.let { checked(it) }
            throw IOException("服务器返回接口数据，未返回原文件")
        }
        if (type.contains("html", true) || prefix.startsWith('<')) throw IOException("服务器返回登录或验证页面")
    }
}
