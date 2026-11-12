package dev.jianpan.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.*
import dev.jianpan.CloudApp
import dev.jianpan.MainActivity
import dev.jianpan.R
import dev.jianpan.core.*
import java.io.File
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink

class TransferWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    private val app = context.applicationContext as CloudApp
    private val store
        get() = app.transfers

    private val taskId = inputData.getString("id").orEmpty()

    private fun active() {
        if (
            isStopped ||
                store.get(taskId)?.status != RUNNING ||
                store.get(taskId)?.worker != id.toString()
        )
            throw InterruptedIOException("传输已暂停")
        if (!app.session.loggedIn() || store.get(taskId)?.owner != app.session.accountId())
            throw PanException(-6, "账号已退出，请重新登录")
    }

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val task = store.get(taskId) ?: return@withContext Result.success()
            if (task.worker != id.toString()) return@withContext Result.success()
            if (task.status != QUEUED) return@withContext Result.success()
            try {
                check(task.owner.isNotBlank() && task.owner == app.session.accountId()) {
                    "请登录创建此任务的百度账号后继续"
                }
                setForeground(foreground(task.node.name))
                store.update(taskId) { it.copy(status = RUNNING, error = "") }
                if (task.upload) upload(task) else download(task)
                active()
                store.update(taskId) { it.copy(status = DONE, done = it.total, error = "") }
                if (task.upload) File(task.local).delete()
                Result.success()
            } catch (e: Exception) {
                if (
                    store.get(taskId)?.worker == id.toString() &&
                        store.get(taskId)?.status in setOf(RUNNING, QUEUED)
                )
                    store.update(taskId) {
                        it.copy(
                            status = if (isStopped) PAUSED else ERROR,
                            error = e.message ?: "传输失败",
                        )
                    }
                Result.failure()
            }
        }

    override suspend fun getForegroundInfo() = foreground(store.get(taskId)?.node?.name ?: "文件传输")

    private fun foreground(name: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("transfers", "文件传输", NotificationManager.IMPORTANCE_LOW)
        )
        val intent =
            PendingIntent.getActivity(
                applicationContext,
                0,
                Intent(applicationContext, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            NotificationCompat.Builder(applicationContext, "transfers")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("简盘 · 正在传输")
                .setContentText(name)
                .setContentIntent(intent)
                .setOngoing(true)
                .setProgress(0, 0, true)
                .addAction(
                    0,
                    "暂停",
                    PendingIntent.getBroadcast(
                        applicationContext,
                        taskId.hashCode(),
                        Intent(applicationContext, PauseReceiver::class.java)
                            .putExtra("id", taskId),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
                .build()
        return ForegroundInfo(
            taskId.hashCode() and 0x7fffffff,
            n,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun download(t: Transfer) {
        val target: DownloadTarget
        val legacy = t.treeUri.isBlank()
        if (legacy) {
            File(t.local).parentFile?.mkdirs()
            target = FileDownloadTarget(File(t.local + ".part"))
        } else {
            active()
            val uri =
                if (t.local.startsWith("content://")) android.net.Uri.parse(t.local)
                else {
                    DocumentDownloads.create(app, android.net.Uri.parse(t.treeUri), t.relativePath)
                        .also { created ->
                            store.update(taskId) { it.copy(local = created.toString()) }
                        }
                }
            target = DocumentDownloadTarget(app, uri)
        }
        var last = 0L
        DownloadEngine(app.http).downloadResolved(
            { app.api.downloadSource(t.node) },
            target,
            t.total,
            t.node.md5,
            t.etag,
            ::active,
        ) { done, total, etag ->
            val now = System.currentTimeMillis()
            if (now - last > 500 || done == total) {
                active()
                store.update(taskId) { it.copy(done = done, total = total, etag = etag) }
                last = now
            }
        }
        active()
        if (legacy) check(File(t.local + ".part").renameTo(File(t.local))) { "无法保存下载文件" }
        val size = if (legacy) File(t.local).length() else target.length()
        store.update(taskId) { it.copy(total = size, done = size) }
    }

    private fun upload(t: Transfer) {
        val f = File(t.local)
        require(f.exists()) { "本地待上传文件已不存在，请重新选择" }
        val size = f.length()
        val block = 4 * 1024 * 1024
        val hashes = mutableListOf<String>()
        val whole = MessageDigest.getInstance("MD5")
        val slice = MessageDigest.getInstance("MD5")
        val crc = CRC32()
        f.inputStream().use { input ->
            val data = ByteArray(block)
            var total = 0L
            do {
                active()
                var count = 0
                while (count < block) {
                    val n = input.read(data, count, block - count)
                    if (n < 0) break
                    count += n
                }
                if (count == 0 && total > 0) break
                hashes.add(md5(data, count))
                whole.update(data, 0, count)
                crc.update(data, 0, count)
                if (total < 256 * 1024)
                    slice.update(data, 0, minOf(count, 256 * 1024 - total.toInt()))
                total += count
                if (count < block) break
            } while (true)
        }
        active()
        var uploadId = t.uploadId
        if (uploadId.isBlank()) {
            val pre =
                app.api.precreate(
                    t.node.path,
                    size,
                    hashes,
                    hex(whole.digest()),
                    hex(slice.digest()),
                    crc.value.toString(),
                )
            if (pre.optInt("return_type") == 2) {
                check(
                    pre.optLong("fs_id") > 0 ||
                        app.api.list(parentPath(t.node.path)).any {
                            it.path == t.node.path && it.size == size
                        }
                ) {
                    "服务器尚未确认文件上传完成"
                }
                return
            }
            uploadId = pre.optString("uploadid")
            check(uploadId.isNotBlank()) { "百度未返回分片上传标识" }
            store.update(taskId) { it.copy(uploadId = uploadId, total = size, parts = 0, done = 0) }
        }
        for (index in (store.get(taskId)?.parts ?: 0) until hashes.size) {
            active()
            val offset = index.toLong() * block
            val length = minOf(block.toLong(), size - offset).coerceAtLeast(0)
            val part =
                object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()

                    override fun contentLength() = length

                    override fun writeTo(sink: BufferedSink) {
                        RandomAccessFile(f, "r").use { input ->
                            input.seek(offset)
                            var remaining = length
                            val b = ByteArray(128 * 1024)
                            while (remaining > 0) {
                                active()
                                val n = input.read(b, 0, minOf(remaining, b.size.toLong()).toInt())
                                check(n > 0) { "本地文件读取中断" }
                                sink.write(b, 0, n)
                                remaining -= n
                            }
                        }
                    }
                }
            val body =
                MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", "chunk", part)
                    .build()
            val r = app.api.uploadPart(t.node.path, uploadId, index, body)
            check(r.optString("md5").equals(hashes[index], true)) { "分片校验失败，请重试" }
            active()
            store.update(taskId) {
                it.copy(parts = index + 1, done = offset + length, total = size)
            }
        }
        active()
        val result = app.api.commitUpload(t.node.path, size, uploadId, hashes)
        check(result.optLong("fs_id") > 0 || result.optString("path") == t.node.path) {
            "服务器未确认上传完成"
        }
    }

    private fun md5(b: ByteArray, n: Int) =
        hex(MessageDigest.getInstance("MD5").apply { update(b, 0, n) }.digest())

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    companion object {
        fun enqueue(context: Context, store: TransferStore, id: String, retry: Boolean = false) {
            val request =
                OneTimeWorkRequestBuilder<TransferWorker>()
                    .setInputData(workDataOf("id" to id))
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .addTag("jianpan-transfer")
                    .build()
            store.update(id) {
                if (retry)
                    it.copy(
                        status = QUEUED,
                        error = "",
                        uploadId = "",
                        parts = 0,
                        done = if (it.upload) 0 else it.done,
                        worker = request.id.toString(),
                    )
                else it.copy(status = QUEUED, error = "", worker = request.id.toString())
            }
            WorkManager.getInstance(context)
                .enqueueUniqueWork("transfer-$id", ExistingWorkPolicy.REPLACE, request)
        }

        fun pause(context: Context, store: TransferStore, id: String) {
            store.update(id) { it.copy(status = PAUSED) }
            WorkManager.getInstance(context).cancelUniqueWork("transfer-$id")
        }
    }
}
