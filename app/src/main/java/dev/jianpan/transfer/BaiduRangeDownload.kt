package dev.jianpan.transfer

import dev.jianpan.core.HttpAccessException
import dev.jianpan.core.MediaSource
import dev.jianpan.core.mediaSource
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Only the caller writes the target. Its length always represents a contiguous resumable prefix.
 */
internal object BaiduRangeDownload {
    const val MIN_REMAINING = 8L * 1024 * 1024
    private const val CHUNK = 1024 * 1024
    private const val WINDOW = 3

    class Unsupported : IOException()

    private class Pending(val call: Call, val result: CompletableFuture<ByteArray>)

    fun copy(
        client: OkHttpClient,
        source: MediaSource,
        start: Long,
        total: Long,
        validator: String,
        active: () -> Unit,
        write: (ByteArray, Int) -> Unit,
        committed: (Long) -> Unit,
    ) {
        val queue = ArrayDeque<Pending>(WINDOW)
        var next = start
        var offset = start
        try {
            while (offset < total) {
                active()
                while (queue.size < WINDOW && next < total) {
                    val count = minOf(total - next, CHUNK.toLong()).toInt()
                    queue.addLast(fetch(client, source, next, count, total, validator))
                    next += count
                }
                val bytes =
                    try {
                        queue.first.result.get()
                    } catch (e: ExecutionException) {
                        throw e.cause ?: e
                    }
                queue.removeFirst()
                active()
                write(bytes, bytes.size)
                offset += bytes.size
                committed(offset)
            }
        } finally {
            queue.forEach { it.call.cancel() }
        }
    }

    private fun fetch(
        client: OkHttpClient,
        source: MediaSource,
        start: Long,
        count: Int,
        total: Long,
        validator: String,
    ): Pending {
        val end = start + (count - 1)
        val request =
            Request.Builder()
                .mediaSource(source)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
                .apply { if (validator.isNotEmpty()) header("If-Range", validator) }
                .build()
        val call = client.newCall(request)
        val result = CompletableFuture<ByteArray>()
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    result.completeExceptionally(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val bytes = response.use { r ->
                            when (r.code) {
                                206 -> Unit
                                200,
                                400,
                                405,
                                416,
                                501 -> throw Unsupported()
                                else -> throw HttpAccessException(r.code)
                            }
                            if (
                                r.header("Content-Range") != "bytes $start-$end/$total" ||
                                    !r.header("Content-Encoding", "identity")
                                        .equals("identity", true)
                            )
                                throw IOException("服务器返回的下载分段不匹配")
                            if (validator.isNotEmpty() && r.header("ETag") != validator)
                                throw IOException("文件已变化，请重新下载")
                            val body = r.body ?: throw IOException("下载分段为空")
                            if (body.contentLength() >= 0 && body.contentLength() != count.toLong())
                                throw IOException("下载分段长度不匹配")
                            ByteArray(count).also { buffer ->
                                body.source().readFully(buffer)
                                if (!body.source().exhausted()) throw IOException("下载分段长度不匹配")
                            }
                        }
                        result.complete(bytes)
                    } catch (e: Exception) {
                        result.completeExceptionally(e)
                    }
                }
            }
        )
        return Pending(call, result)
    }
}
