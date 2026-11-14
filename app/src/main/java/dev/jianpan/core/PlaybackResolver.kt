package dev.jianpan.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Each route obtains a fresh URL and validates actual media, not merely an HTTP 200. */
enum class PlaybackRoute(val label: String) {
    ORIGINAL("原画直连"),
    VIDEO("视频直连"),
    WEB_DOWNLOAD("网页直连"),
    PCS_ORIGINAL("PCS 原画"),
    WEB_HLS("流畅转码"),
    PCS_HLS("备用转码"),
    OPEN115_ORIGINAL("115 原文件"),
    OPEN115_HLS("115 流畅转码");

    val transcode
        get() = this in setOf(WEB_HLS, PCS_HLS, OPEN115_HLS)

    companion object {
        fun forFile(file: Node, compatible: Boolean = false): List<PlaybackRoute> =
            if (file.provider == "115") {
                if (!file.video) listOf(OPEN115_ORIGINAL)
                else if (compatible) listOf(OPEN115_HLS, OPEN115_ORIGINAL)
                else listOf(OPEN115_ORIGINAL, OPEN115_HLS)
            } else if (!file.video) listOf(ORIGINAL, WEB_DOWNLOAD, PCS_ORIGINAL)
            else if (compatible)
                listOf(WEB_HLS, PCS_HLS, ORIGINAL, VIDEO, WEB_DOWNLOAD, PCS_ORIGINAL)
            else listOf(ORIGINAL, VIDEO, WEB_DOWNLOAD, PCS_ORIGINAL, WEB_HLS, PCS_HLS)
    }
}

data class PlaybackChoice(val index: Int, val source: MediaSource, val failures: List<String>)

class PlaybackResolver(client: OkHttpClient) {
    private val probeClient =
        client
            .newBuilder()
            .callTimeout(18, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

    fun resolve(
        routes: List<PlaybackRoute>,
        start: Int = 0,
        source: (PlaybackRoute) -> MediaSource,
    ): PlaybackChoice {
        val failures = mutableListOf<String>()
        for (i in start until routes.size) {
            try {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val candidate = source(routes[i])
                val accepted =
                    if (candidate.mime == "application/x-mpegURL") {
                        validate(candidate)
                        candidate
                    } else
                        OriginalAccess(probeClient)
                            .prepare(
                                candidate,
                                reuseRedirect =
                                    routes[i] !in
                                        setOf(
                                            PlaybackRoute.OPEN115_ORIGINAL,
                                            PlaybackRoute.OPEN115_HLS,
                                        ),
                            )
                return PlaybackChoice(i, accepted, failures)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                failures.add("${routes[i].label}：${requestError(e, "无法获取播放地址")}")
            }
        }
        throw IOException(
            "可用播放线路均未通过验证。\n" + failures.joinToString("\n") + "\n请确认登录有效，或在网盘官方页面检查文件是否可播放。"
        )
    }

    fun validate(source: MediaSource) {
        val b = Request.Builder().mediaSource(source)
        if (source.mime != "application/x-mpegURL") b.header("Range", "bytes=0-4095")
        probeClient.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("服务器返回空内容")
            val input = body.byteStream()
            val buffer = ByteArray(4096)
            var size = 0
            while (size < buffer.size) {
                val n = input.read(buffer, size, buffer.size - size)
                if (n < 0) break
                size += n
            }
            if (size == 0) throw IOException("播放内容为空")
            val prefix =
                String(buffer, 0, size, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            val type = body.contentType()?.toString().orEmpty()
            if (prefix.startsWith('{') || prefix.startsWith('[') || type.contains("json", true)) {
                val code = runCatching {
                    val j = JSONObject(prefix)
                    checked(j)
                    j.optInt("errno", j.optInt("error_code"))
                }
                    .getOrElse { e -> if (e is PanException) throw e else -1 }
                throw IOException("服务器未返回媒体内容（$code）")
            }
            if (type.contains("html", true) || prefix.startsWith('<'))
                throw IOException("服务器返回登录或验证页面")
            if (source.mime == "application/x-mpegURL" && !prefix.startsWith("#EXTM3U"))
                throw IOException("未返回有效的 HLS 播放列表")
        }
    }
}
