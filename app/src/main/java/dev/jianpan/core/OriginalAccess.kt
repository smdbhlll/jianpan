package dev.jianpan.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

class HttpAccessException(val status: Int) : IOException("原文件请求返回 HTTP $status")

/** Original files only: both downloads and playback use the same verified request profile. */
class OriginalAccess(client: OkHttpClient) {
    private val client =
        client
            .newBuilder()
            .callTimeout(15, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

    fun resolve(api: PanApi, file: Node): MediaSource {
        val errors = mutableListOf<String>()
        val routes =
            if (file.video)
                listOf(
                    PlaybackRoute.ORIGINAL,
                    PlaybackRoute.VIDEO,
                    PlaybackRoute.WEB_DOWNLOAD,
                    PlaybackRoute.PCS_ORIGINAL,
                )
            else
                listOf(
                    PlaybackRoute.ORIGINAL,
                    PlaybackRoute.WEB_DOWNLOAD,
                    PlaybackRoute.PCS_ORIGINAL,
                )
        for (route in routes) try {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            return prepare(api.playbackSource(file, route), file.size, mediaOnly = false)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            errors.add("${route.label}：${requestError(e, "无法访问")}")
        }
        throw IOException(
            "未取得可访问的原文件；不会用转码替代下载。\n${errors.joinToString("\n")}\n请重新登录并在官方客户端检查该文件的下载权限。"
        )
    }

    fun prepare(
        source: MediaSource,
        expectedSize: Long = 0,
        mediaOnly: Boolean = true,
        reuseRedirect: Boolean = false,
    ): MediaSource {
        require(source.mime != "application/x-mpegURL") { "转码播放列表不能作为原文件" }
        val profiles =
            (if (source.fixedUserAgent) listOf(source.userAgent)
                else
                    listOf(
                        source.userAgent,
                        "netdisk",
                        "pan.baidu.com",
                        PanApi.CLIENT_UA,
                        PanApi.DESKTOP_UA,
                    ))
                .distinct()
        var failure: Exception = IOException("原文件不可访问")
        for (ua in profiles) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val candidate = source.copy(userAgent = ua)
            try {
                val finalUrl = probe(candidate, expectedSize, mediaOnly)
                return if (reuseRedirect && candidate.mediaAuth == null)
                    candidate.copy(url = finalUrl)
                else candidate
            } catch (e: HttpAccessException) {
                failure = e
                if (e.status !in setOf(401, 403)) break
            } catch (e: Exception) {
                throw e
            }
        }
        throw failure
    }

    private fun probe(source: MediaSource, expectedSize: Long, mediaOnly: Boolean): String =
        client
            .newCall(Request.Builder().mediaSource(source).header("Range", "bytes=0-4095").build())
            .execute()
            .use { r ->
                if (!r.isSuccessful) throw HttpAccessException(r.code)
                inspectOriginalResponse(r, expectedSize, mediaOnly)
                r.request.url.toString()
            }
}
