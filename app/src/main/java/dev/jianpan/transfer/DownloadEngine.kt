package dev.jianpan.transfer

import dev.jianpan.core.HttpAccessException
import dev.jianpan.core.MediaSource
import dev.jianpan.core.inspectOriginalResponse
import dev.jianpan.core.mediaSource
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request

/** Resumes only a server-confirmed matching range. An ignored Range starts from byte zero. */
class DownloadEngine(private val client: OkHttpClient) {
    fun download(
        source: MediaSource,
        file: File,
        expectedSize: Long,
        expectedMd5: String = "",
        etag: String = "",
        active: () -> Unit = {},
        progress: (Long, Long, String) -> Unit,
    ) =
        download(
            source,
            FileDownloadTarget(file),
            expectedSize,
            expectedMd5,
            etag,
            active,
            progress,
        )

    fun download(
        source: MediaSource,
        target: DownloadTarget,
        expectedSize: Long,
        expectedMd5: String = "",
        etag: String = "",
        active: () -> Unit = {},
        progress: (Long, Long, String) -> Unit,
    ) {
        var start = target.length()
        val initial = start
        val validator = source.downloadRangeEtag
        val checksum = expectedMd5.matches(MD5_PATTERN)
        var resumeEtag = etag
        val matchingPrefix =
            initial == 0L ||
                (etag.isNotEmpty() && etag == validator) ||
                (etag.isEmpty() && checksum)
        if (
            validator != null &&
                expectedSize - initial >= BaiduRangeDownload.MIN_REMAINING &&
                (checksum || validator.isNotEmpty()) &&
                matchingPrefix
        ) {
            synchronized(writeLock(target.writeLockKey)) {
                active()
                check(target.length() == initial) { "下载断点已变化，请重试" }
                try {
                    target.write(initial, active) { write ->
                        BaiduRangeDownload.copy(
                            client,
                            source,
                            initial,
                            expectedSize,
                            validator,
                            active,
                            write,
                        ) { offset ->
                            resumeEtag = validator
                            progress(offset, expectedSize, validator)
                        }
                    }
                    active()
                    if (target.length() != expectedSize) throw IOException("下载文件大小不匹配")
                    verify(target, expectedMd5, active)
                    active()
                    return
                } catch (_: BaiduRangeDownload.Unsupported) {
                    // The CDN stopped serving bounded ranges. Resume only bytes already on disk.
                    start = target.length()
                }
            }
        }
        val b = Request.Builder().mediaSource(source).header("Accept-Encoding", "identity")
        if (start > 0) {
            b.header("Range", "bytes=$start-")
            if (resumeEtag.isNotBlank()) b.header("If-Range", resumeEtag)
        }
        active()
        client.newCall(b.build()).execute().use { r ->
            active()
            if (r.code == 416) {
                val total =
                    Regex("bytes \\*/(\\d+)")
                        .matchEntire(r.header("Content-Range").orEmpty())
                        ?.groupValues
                        ?.get(1)
                        ?.toLongOrNull()
                if (
                    total != null && total == start && (expectedSize <= 0 || total == expectedSize)
                ) {
                    synchronized(writeLock(target.writeLockKey)) {
                        verify(target, expectedMd5, active)
                    }
                    progress(start, start, resumeEtag)
                    return
                }
                throw IOException("断点已失效，请移除任务后重新下载")
            }
            if (!r.isSuccessful) throw HttpAccessException(r.code)
            val body = r.body ?: throw IOException("下载响应为空")
            var offset = 0L
            var total = expectedSize
            if (r.code == 206) {
                val m =
                    Regex("bytes (\\d+)-(\\d+)/(\\d+|\\*)")
                        .matchEntire(r.header("Content-Range").orEmpty())
                        ?: throw IOException("服务器返回了无效断点")
                offset = m.groupValues[1].toLong()
                require(offset == start) { "断点位置不匹配，请重新下载" }
                if (m.groupValues[3] != "*") total = m.groupValues[3].toLong()
                if (
                    resumeEtag.isNotBlank() &&
                        r.header("ETag") != null &&
                        resumeEtag != r.header("ETag")
                )
                    throw IOException("文件已变化，请移除旧任务重新下载")
            } else if (body.contentLength() >= 0) total = body.contentLength()
            if (expectedSize > 0 && total > 0 && expectedSize != total)
                throw IOException("下载大小与网盘文件不一致")
            inspectOriginalResponse(r, expectedSize, mediaOnly = false)
            val currentEtag = r.header("ETag").orEmpty()
            synchronized(writeLock(target.writeLockKey)) {
                target.write(
                    offset,
                    beforeWrite = active,
                ) { write ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            active()
                            val n = input.read(buffer)
                            if (n < 0) break
                            active()
                            write(buffer, n)
                            offset += n
                            progress(offset, total, currentEtag)
                        }
                    }
                }
            }
            synchronized(writeLock(target.writeLockKey)) {
                active()
                if (total > 0 && target.length() != total) throw IOException("文件尚未完整下载，可继续重试")
                verify(target, expectedMd5, active)
                active()
                progress(target.length(), target.length(), currentEtag)
            }
        }
    }

    /** A CDN URL may expire between probe and GET. Refresh once, preserving the partial file. */
    fun downloadResolved(
        resolve: () -> MediaSource,
        file: File,
        expectedSize: Long,
        expectedMd5: String = "",
        etag: String = "",
        active: () -> Unit = {},
        progress: (Long, Long, String) -> Unit,
    ) {
        downloadResolved(
            resolve,
            FileDownloadTarget(file),
            expectedSize,
            expectedMd5,
            etag,
            active,
            progress,
        )
    }

    fun downloadResolved(
        resolve: () -> MediaSource,
        target: DownloadTarget,
        expectedSize: Long,
        expectedMd5: String = "",
        etag: String = "",
        active: () -> Unit = {},
        progress: (Long, Long, String) -> Unit,
    ) {
        var currentEtag = etag
        for (attempt in 0..1) {
            active()
            val source = resolve()
            try {
                download(source, target, expectedSize, expectedMd5, currentEtag, active) {
                    done,
                    total,
                    tag ->
                    currentEtag = tag
                    progress(done, total, tag)
                }
                return
            } catch (e: HttpAccessException) {
                if (attempt == 1 || e.status !in setOf(401, 403)) throw e
            }
        }
    }

    private fun verify(target: DownloadTarget, md5: String, active: () -> Unit) {
        active()
        if (!md5.matches(MD5_PATTERN)) return
        val digest = MessageDigest.getInstance("MD5")
        target.inputStream().use { stream ->
            val b = ByteArray(128 * 1024)
            while (true) {
                active()
                val n = stream.read(b)
                if (n < 0) break
                digest.update(b, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(md5, true)) {
            active()
            target.reset()
            throw IOException("文件 MD5 校验失败，已清除损坏的断点，请重试")
        }
    }

    private fun writeLock(key: String) =
        targetLocks[(key.hashCode() and Int.MAX_VALUE) % targetLocks.size]

    companion object {
        private val MD5_PATTERN = Regex("[0-9a-fA-F]{32}")
        private val targetLocks = Array(64) { Any() }
    }
}
