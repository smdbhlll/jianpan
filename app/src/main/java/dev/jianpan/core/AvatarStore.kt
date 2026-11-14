package dev.jianpan.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer

/** Avatars belong to an account, not to an expiring CDN URL or the disposable thumbnail cache. */
class AvatarStore(directory: File) {
    private val disk = BoundedCache(directory, 8 * 1024 * 1024)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class Loading(val url: String, val ticket: Any, val job: Job)

    private val jobs = mutableMapOf<String, Loading>()
    private val checked = mutableMapOf<String, Long>()
    private val mutableImages = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val images = mutableImages.asStateFlow()

    @Synchronized
    fun load(
        owner: String,
        url: String,
        http: OkHttpClient,
        provider: CloudProvider,
        force: Boolean = false,
        legacy: (() -> ByteArray?)? = null,
    ): Job? {
        if (owner.isBlank()) return null
        val running = jobs[owner]
        if (running?.job?.isActive == true && !force && (url.isBlank() || running.url.isNotBlank()))
            return running.job
        if (
            !force &&
                owner in images.value &&
                System.currentTimeMillis() - (checked[owner] ?: 0) in 0 until 60_000
        )
            return null
        running?.job?.cancel()
        val epoch = disk.generation
        val ticket = Any()
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    var cached = disk.read(owner)?.let(::decodeEntry)
                    if (cached == null)
                        legacy?.invoke()?.let { bytes ->
                            decodeBitmap(bytes)?.let { bitmap ->
                                cached = Entry(bitmap, System.currentTimeMillis())
                                publish(owner, bitmap, epoch, ticket, encode(cached!!))
                            }
                        }
                    cached?.let { publish(owner, it.bitmap, epoch, ticket) }
                    if (
                        url.isBlank() ||
                            !force &&
                                cached != null &&
                                System.currentTimeMillis() - cached!!.time in
                                    0 until 24 * 60 * 60_000L
                    )
                        return@launch
                    val bytes = cloudIo {
                        val request =
                            Request.Builder()
                                .url(url)
                                .header(
                                    "Referer",
                                    if (provider == CloudProvider.CLOUD115) Pan115Api.REFERER
                                    else PanApi.MEDIA_REFERER,
                                )
                                .header(
                                    "User-Agent",
                                    if (provider == CloudProvider.CLOUD115) Pan115Api.UA
                                    else PanApi.DESKTOP_UA,
                                )
                                .build()
                        http.newCall(request).execute().use { response ->
                            if (!response.isSuccessful)
                                throw IOException("头像 HTTP ${response.code}")
                            val body = response.body ?: throw IOException("头像为空")
                            val cap = 8 * 1024 * 1024L
                            if (body.contentLength() > cap) throw IOException("头像过大")
                            val buffer = Buffer()
                            while (buffer.size <= cap) {
                                if (
                                    body
                                        .source()
                                        .read(buffer, minOf(32 * 1024L, cap + 1 - buffer.size)) < 0
                                )
                                    break
                            }
                            if (buffer.size > cap) throw IOException("头像过大")
                            buffer.readByteArray()
                        }
                    }
                    val bitmap = decodeBitmap(bytes) ?: throw IOException("头像格式无效")
                    ensureActive()
                    publish(
                        owner,
                        bitmap,
                        epoch,
                        ticket,
                        encode(Entry(bitmap, System.currentTimeMillis())),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep the last good avatar visible during offline startup and refresh
                    // failures.
                    currentCoroutineContext().ensureActive()
                } finally {
                    synchronized(this@AvatarStore) {
                        if (jobs[owner]?.ticket === ticket) {
                            if (isActive && url.isNotBlank())
                                checked[owner] = System.currentTimeMillis()
                            jobs.remove(owner)
                        }
                    }
                }
            }
        jobs[owner] = Loading(url, ticket, job)
        job.start()
        return job
    }

    private data class Entry(val bitmap: Bitmap, val time: Long)

    private fun decodeEntry(bytes: ByteArray): Entry? = runCatching {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val time = input.readLong()
            decodeBitmap(input.readBytes())?.let { Entry(it, time) }
        }
    }
        .getOrNull()

    private fun decodeBitmap(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options =
            BitmapFactory.Options().apply {
                inSampleSize = 1
                while (
                    maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 384
                ) inSampleSize *= 2
            }
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val longest = maxOf(image.width, image.height)
        if (longest <= 192) return image
        return image
            .scale(
                (image.width * 192f / longest).toInt().coerceAtLeast(1),
                (image.height * 192f / longest).toInt().coerceAtLeast(1),
                true,
            )
            .also {
                if (it !== image) image.recycle()
            }
    }

    private fun encode(entry: Entry): ByteArray =
        ByteArrayOutputStream().use { output ->
            DataOutputStream(output).writeLong(entry.time)
            check(entry.bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }

    @Synchronized
    private fun publish(
        owner: String,
        bitmap: Bitmap,
        epoch: Long,
        ticket: Any,
        bytes: ByteArray? = null,
    ) {
        val loading = jobs[owner]
        if (epoch != disk.generation || loading?.ticket !== ticket || !loading.job.isActive) return
        bytes?.let { disk.write(owner, it, epoch) }
        mutableImages.update { (it - owner).toList().takeLast(7).toMap() + (owner to bitmap) }
    }

    @Synchronized
    fun clear() {
        jobs.values.forEach { it.job.cancel() }
        jobs.clear()
        checked.clear()
        disk.clear()
        mutableImages.value = emptyMap()
    }

    fun size() = disk.size()

    fun close() {
        scope.cancel()
    }
}
