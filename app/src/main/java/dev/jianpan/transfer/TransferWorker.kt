package dev.jianpan.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.DocumentsContract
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
import java.util.UUID
import java.util.zip.CRC32
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val profileId = app.profile.id
    private val linked = store.get(taskId)?.takeIf { !it.upload && it.linkedProfile.isNotBlank() }?.let { task ->
        app.profiles.entries.firstOrNull { it.id == task.linkedProfile && it.provider.id == task.node.provider }
            ?.let(app::linkedDrive)?.takeIf { it.owner == task.owner }
    }

    private fun authorized(task: Transfer?): Boolean {
        if (task == null || task.owner.isBlank()) return false
        if (task.linkedProfile.isNotBlank()) return linked != null && linked.valid() &&
            task.owner == linked.owner && task.linkedProfile == linked.profile.id && task.node.provider == linked.profile.provider.id
        return app.profile.id == profileId && app.session.loggedIn() && task.owner == app.session.accountId()
    }
    // Each worker owns its calls, so cancelling one transfer cannot cancel another.
    private val http =
        (linked?.client ?: app.http)
            .newBuilder()
            .dispatcher(okhttp3.Dispatcher())
            .addInterceptor { chain ->
                // OkHttp delivers IOExceptions to async callbacks; an unchecked interceptor failure
                // would also escape the dispatcher thread when a user switches accounts mid-probe.
                try {
                    active()
                } catch (e: PanException) {
                    throw java.io.IOException(e.message, e)
                }
                chain.proceed(chain.request())
            }
            .build()
    private val api = (linked?.api ?: app.api).withClient(http)

    private fun active() {
        if (
            isStopped ||
                store.get(taskId)?.status != RUNNING ||
                store.get(taskId)?.worker != id.toString()
        )
            throw InterruptedIOException("传输已暂停")
        if (!authorized(store.get(taskId)))
            throw PanException(-6, "账号已退出，请重新登录")
    }

    private fun updateRunning(change: (Transfer) -> Transfer) =
        store.update(taskId) {
            if (it.worker == id.toString() && it.status == RUNNING) change(it) else it
        }

    override suspend fun doWork(): Result = coroutineScope {
        val cancellation =
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    http.dispatcher.cancelAll()
                }
            }
        try {
            // A replacement must wait until the old writer has closed its document.
            taskLocks[(taskId.hashCode() and Int.MAX_VALUE) % taskLocks.size].withLock {
                performWork()
            }
        } finally {
            cancellation.cancel()
        }
    }

    private suspend fun performWork(): Result =
        withContext(Dispatchers.IO) {
            val task = store.get(taskId) ?: return@withContext Result.success()
            if (task.worker != id.toString()) return@withContext Result.success()
            if (task.status != QUEUED) return@withContext Result.success()
            try {
                check(authorized(task)) {
                    "请登录创建此任务的网盘账号后继续"
                }
                setForeground(foreground(task.node.name))
                if (
                    isStopped ||
                        store.get(taskId)?.worker != id.toString() ||
                        store.get(taskId)?.status != QUEUED
                )
                    return@withContext Result.success()
                store.update(taskId) {
                    if (!isStopped && it.worker == id.toString() && it.status == QUEUED)
                        it.copy(status = RUNNING, error = "")
                    else it
                }
                active()
                val uploaded = if (task.upload) upload(task) else {
                    download(task)
                    null
                }
                active()
                val finished = updateRunning { it.copy(status = DONE, done = it.total, error = "") }
                if (task.upload && finished?.status == DONE) {
                    app.directoryCache.invalidate(task.owner, listOf(parentPath(task.node.path)))
                    app.searchCache.invalidate()
                    File(task.local).delete()
                    if (uploaded != null) store.confirmedUploads.emit(task.owner to uploaded)
                }
                Result.success()
            } catch (e: Exception) {
                store.update(taskId) {
                    if (it.worker == id.toString() && it.status in setOf(RUNNING, QUEUED))
                        it.copy(
                            status = if (isStopped) PAUSED else ERROR,
                            error = if (isStopped) "传输已暂停" else requestError(e, "传输失败"),
                        )
                    else it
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
                            // Save the created URI even when pause arrived during provider I/O.
                            // Replacement workers cannot enter until this worker releases its lock.
                            if (store.update(taskId) { it.copy(local = created.toString()) } == null) {
                                DocumentsContract.deleteDocument(app.contentResolver, created)
                                throw InterruptedIOException("传输已移除")
                            }
                        }
                }
            target = DocumentDownloadTarget(app, uri)
        }
        var last = 0L
        DownloadEngine(http).downloadResolved(
            { if (api is PanApi) api.transferSource(t.node) else api.downloadSource(t.node) },
            target,
            t.total,
            t.node.md5,
            t.etag,
            ::active,
        ) { done, total, etag ->
            val now = System.currentTimeMillis()
            if (now - last > 500 || done == total) {
                active()
                updateRunning { it.copy(done = done, total = total, etag = etag) }
                last = now
            }
        }
        if (t.node.sha1.matches(Regex("[0-9a-fA-F]{40}"))) {
            val digest = MessageDigest.getInstance("SHA-1")
            target.inputStream().use { input ->
                val bytes = ByteArray(128 * 1024)
                while (true) {
                    active()
                    val n = input.read(bytes)
                    if (n < 0) break
                    digest.update(bytes, 0, n)
                }
            }
            if (!hex(digest.digest()).equals(t.node.sha1, true)) {
                target.reset()
                throw java.io.IOException("SHA1 校验失败，已清除损坏的断点，请重试")
            }
        }
        active()
        if (legacy) check(File(t.local + ".part").renameTo(File(t.local))) { "无法保存下载文件" }
        val size = if (legacy) File(t.local).length() else target.length()
        updateRunning { it.copy(total = size, done = size) }
    }

    private fun upload(t: Transfer): Node? {
        if (api is Pan115Api) {
            return Upload115(api).upload(t, ::active) { checkpoint, done ->
                active()
                updateRunning {
                    it.copy(uploadId = checkpoint, done = done, total = File(t.local).length())
                }
            }
        }
        uploadBaidu(t, api as PanApi)
        return null
    }

    private fun uploadBaidu(t: Transfer, api: PanApi) {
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
                api.precreate(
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
                        api.list(parentPath(t.node.path)).any {
                            it.path == t.node.path && it.size == size
                        }
                ) {
                    "服务器尚未确认文件上传完成"
                }
                return
            }
            uploadId = pre.optString("uploadid")
            check(uploadId.isNotBlank()) { "百度未返回分片上传标识" }
            updateRunning { it.copy(uploadId = uploadId, total = size, parts = 0, done = 0) }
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
            val r = api.uploadPart(t.node.path, uploadId, index, body)
            check(r.optString("md5").equals(hashes[index], true)) { "分片校验失败，请重试" }
            active()
            updateRunning {
                it.copy(parts = index + 1, done = offset + length, total = size)
            }
        }
        active()
        val result = api.commitUpload(t.node.path, size, uploadId, hashes)
        check(result.optLong("fs_id") > 0 || result.optString("path") == t.node.path) {
            "服务器未确认上传完成"
        }
    }

    private fun md5(b: ByteArray, n: Int) =
        hex(MessageDigest.getInstance("MD5").apply { update(b, 0, n) }.digest())

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    companion object {
        private val taskLocks = Array(64) { Mutex() }

        @Synchronized
        fun enqueue(context: Context, store: TransferStore, id: String, retry: Boolean = false) {
            val request =
                OneTimeWorkRequestBuilder<TransferWorker>()
                    .setInputData(workDataOf("id" to id))
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .addTag("jianpan-transfer")
                    .build()
            val workerId = request.id.toString()
            val queued = store.update(id) {
                if (it.status == DONE || it.status == RUNNING || (it.status == QUEUED && it.worker.isNotEmpty()))
                    it
                else if (retry && it.status == ERROR)
                    it.copy(
                        status = QUEUED,
                        error = "",
                        uploadId = if (it.node.provider == "115") it.uploadId else "",
                        parts = if (it.node.provider == "115") it.parts else 0,
                        done = if (it.upload && it.node.provider != "115") 0 else it.done,
                        worker = workerId,
                    )
                else it.copy(status = QUEUED, error = "", worker = workerId)
            }
            if (queued?.worker != workerId) return
            WorkManager.getInstance(context)
                .enqueueUniqueWork("transfer-$id", ExistingWorkPolicy.REPLACE, request)
        }

        /** Queued tasks whose work no longer exists would wait forever; pause them instead. */
        fun reconcile(context: Context, store: TransferStore) {
            // Snapshot before any new enqueue, so a request not yet stored is never paused.
            val queued = store.state.value.filter { it.status == QUEUED }
            if (queued.isEmpty()) return
            Thread {
                runCatching {
                    val manager = WorkManager.getInstance(context)
                    queued.forEach { task ->
                        val info = runCatching {
                            manager.getWorkInfoById(UUID.fromString(task.worker)).get()
                        }
                            .getOrNull()
                        if (info == null || info.state.isFinished)
                            store.update(task.id) {
                                if (it.status == QUEUED && it.worker == task.worker)
                                    it.copy(status = PAUSED)
                                else it
                            }
                    }
                }
            }
                .start()
        }

        fun pause(context: Context, store: TransferStore, id: String) {
            val task = store.update(id) {
                if (it.status == QUEUED || it.status == RUNNING) it.copy(status = PAUSED) else it
            }
            if (task?.status == PAUSED) cancelWorker(context, task)
        }

        fun remove(context: Context, store: TransferStore, id: String) {
            val task = store.remove(id) ?: return
            if (task.status == DONE) return
            cancelWorker(context, task)
            when {
                task.local.isBlank() -> Unit
                task.upload -> File(task.local).delete()
                task.local.startsWith("content://") -> runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(task.local))
                }
                else -> File(task.local + ".part").delete()
            }
        }

        private fun cancelWorker(context: Context, task: Transfer) {
            val worker = runCatching { UUID.fromString(task.worker) }.getOrNull() ?: return
            WorkManager.getInstance(context).cancelWorkById(worker)
        }
    }
}
