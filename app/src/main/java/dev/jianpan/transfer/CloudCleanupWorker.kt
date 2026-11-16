package dev.jianpan.transfer

import android.content.Context
import androidx.work.*
import dev.jianpan.CloudApp
import dev.jianpan.core.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Independent from submission: retrying cleanup must never enqueue an offline download. */
class CloudCleanupWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    private val app = context.applicationContext as CloudApp

    override suspend fun doWork(): Result = lock.withLock {
        withContext(Dispatchers.IO) {
            val taskId = inputData.getString("id") ?: return@withContext Result.failure()
            val store = app.cloudSubmissions
            var task = store.get(taskId) ?: return@withContext Result.success()
            if (
                !task.needsCleanup ||
                    task.status != CLOUD_ACCEPTED ||
                    task.cleanup !in setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED)
            )
                return@withContext Result.success()
            val session = app.session
            fun active() =
                app.profile.id == task.profile &&
                    app.session === session &&
                    session.accountId() == task.owner &&
                    session.loggedIn()
            if (!active()) {
                store.change(taskId) {
                    it.copy(cleanup = CLEANUP_BLOCKED, cleanupMessage = "切回原账号后继续整理")
                }
                return@withContext Result.success()
            }
            val client =
                app.http
                    .newBuilder()
                    .dispatcher(okhttp3.Dispatcher())
                    .addInterceptor { chain ->
                        check(active() && !isStopped) { "账号已变化，整理已停止" }
                        chain.proceed(chain.request())
                    }
                    .build()
            val api =
                app.api.withClient(client) as? Pan115Api ?: return@withContext Result.failure()
            val service = OfflineCleanup(api)
            var deleting = false
            try {
                val folder = task.folder ?: error("缺少本次任务的独立目录，未执行整理")
                var plan = task.cleanupPlan
                if (plan == null) {
                    val matches = cloudIo {
                        api.cloudTasks().filter {
                            it.hash.equals(magnetInfoHash(task.magnet), true)
                        }
                    }
                    check(matches.size <= 1) { "115 返回重复任务，未执行整理" }
                    val remote = matches.singleOrNull()
                    if (remote == null) {
                        if (runAttemptCount >= 5) error("未找到原离线任务，未执行整理")
                        store.change(taskId) {
                            it.copy(cleanup = CLEANUP_WAITING, cleanupMessage = "等待 115 确认任务")
                        }
                        return@withContext Result.retry()
                    }
                    if (remote.status == -1) error("离线任务失败，未执行整理")
                    if (remote.status != 2) {
                        store.change(taskId) {
                            it.copy(cleanup = CLEANUP_WAITING, cleanupMessage = "离线完成后自动整理")
                        }
                        return@withContext Result.retry()
                    }
                    val prepared = cloudIo {
                        service.prepare(
                            task.destination,
                            folder,
                            remote,
                            magnetInfoHash(task.magnet),
                            task.filterSnapshot!!,
                        )
                    }
                    check(active()) { "账号已变化" }
                    // Persist the complete ID plan before the first deletion. Restart never
                    // recalculates it.
                    store.change(taskId) {
                        it.copy(
                            cleanupPlan = prepared,
                            cleanup = CLEANUP_RUNNING,
                            cleanupMessage = "正在按提交时的规则整理",
                        )
                    }
                    plan = prepared
                } else {
                    store.change(taskId) {
                        it.copy(cleanup = CLEANUP_RUNNING, cleanupMessage = "继续整理原任务文件")
                    }
                }
                var currentPlan = requireNotNull(plan)
                while (currentPlan.pending.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    check(active()) { "账号已变化" }
                    val checkingPlan = currentPlan
                    val remaining = cloudIo {
                        service.remaining(task.destination, folder, checkingPlan)
                    }
                    val batch = remaining.take(200)
                    if (batch.isNotEmpty()) {
                        deleting = true
                        cloudIo { service.recycle(batch) }
                        deleting = false
                    }
                    check(active()) { "账号已变化" }
                    val stillPending = remaining.drop(batch.size)
                    currentPlan = currentPlan.copy(pending = stillPending)
                    val savedPlan = currentPlan
                    store.change(taskId) { it.copy(cleanupPlan = savedPlan) }
                }
                val completed = currentPlan
                store.change(taskId) {
                    it.copy(
                        cleanup = CLEANUP_DONE,
                        cleanupMessage = "保留 ${completed.kept} 个文件，排除 ${completed.excluded} 个文件",
                    )
                }
                app.cache.clear()
                app.directoryCache.invalidate()
                app.searchCache.invalidate()
                Result.success()
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    store.change(taskId) {
                        it.copy(
                            cleanup = if (active()) CLEANUP_FAILED else CLEANUP_BLOCKED,
                            cleanupMessage = "整理中断，继续时仅处理原计划；不会重新提交离线任务",
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                val waiting =
                    !deleting &&
                        store.get(taskId)?.cleanupPlan == null &&
                        runAttemptCount < 5 &&
                        (e is CloudFilesPending ||
                            e is java.io.IOException ||
                            e is CloudDownloadException)
                store.change(taskId) {
                    it.copy(
                        cleanup =
                            if (!active()) CLEANUP_BLOCKED
                            else if (waiting) CLEANUP_WAITING else CLEANUP_FAILED,
                        cleanupMessage =
                            requestError(e, "整理失败") + if (waiting) "，稍后重试" else "；重试只继续整理",
                    )
                }
                if (waiting && active()) Result.retry() else Result.failure()
            } finally {
                client.dispatcher.cancelAll()
            }
        }
    }

    companion object {
        private val lock = Mutex()

        private fun request(id: String) =
            OneTimeWorkRequestBuilder<CloudCleanupWorker>()
                .setInputData(workDataOf("id" to id))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

        fun schedule(app: CloudApp, id: String, immediate: Boolean = false) {
            WorkManager.getInstance(app)
                .enqueueUniqueWork(
                    "cloud-cleanup${if (immediate) "-check" else ""}:$id",
                    ExistingWorkPolicy.KEEP,
                    request(id),
                )
        }

        fun onTasksRefreshed(app: CloudApp, tasks: List<CloudTask115>) {
            app.cloudSubmissions.state.value
                .filter {
                    it.profile == app.profile.id &&
                        it.owner == app.session.accountId() &&
                        it.status == CLOUD_ACCEPTED &&
                        it.needsCleanup &&
                        it.cleanup in setOf(CLEANUP_WAITING, CLEANUP_BLOCKED)
                }
                .forEach { pending ->
                    if (
                        tasks.any {
                            it.hash.equals(magnetInfoHash(pending.magnet), true) && it.status == 2
                        }
                    ) {
                        if (pending.cleanup == CLEANUP_BLOCKED)
                            app.cloudSubmissions.change(pending.id) {
                                it.copy(cleanup = CLEANUP_WAITING)
                            }
                        schedule(app, pending.id, immediate = true)
                    }
                }
        }

        suspend fun retry(app: CloudApp, task: CloudSubmission) =
            withContext(Dispatchers.IO) {
                lock.withLock {
                    require(
                        task.profile == app.profile.id &&
                            task.owner == app.session.accountId() &&
                            app.session.loggedIn()
                    ) {
                        "请切回原账号"
                    }
                    require(
                        app.cloudSubmissions.get(task.id)?.cleanup in
                            setOf(CLEANUP_FAILED, CLEANUP_BLOCKED)
                    )
                    app.cloudSubmissions.change(task.id) {
                        it.copy(cleanup = CLEANUP_WAITING, cleanupMessage = "等待继续整理")
                    }
                    WorkManager.getInstance(app)
                        .enqueueUniqueWork(
                            "cloud-cleanup:${task.id}",
                            ExistingWorkPolicy.REPLACE,
                            request(task.id),
                        )
                        .result
                        .get()
                }
            }

        fun reconcile(app: CloudApp) {
            app.cloudSubmissions.state.value
                .filter {
                    it.status == CLOUD_ACCEPTED &&
                        it.needsCleanup &&
                        it.profile == app.profile.id &&
                        it.owner == app.session.accountId() &&
                        it.cleanup in setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED)
                }
                .forEach { task ->
                    if (task.cleanup == CLEANUP_BLOCKED)
                        app.cloudSubmissions.change(task.id) { it.copy(cleanup = CLEANUP_WAITING) }
                    schedule(app, task.id)
                }
        }
    }
}
