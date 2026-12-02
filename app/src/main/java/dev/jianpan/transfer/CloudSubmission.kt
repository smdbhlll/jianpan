package dev.jianpan.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.*
import dev.jianpan.CloudApp
import dev.jianpan.R
import dev.jianpan.core.*
import dev.jianpan.ui.CloudDownloadActivity
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

const val CLOUD_QUEUED = "等待提交"
const val CLOUD_SENDING = "正在提交"
const val CLOUD_ACCEPTED = "115 已接收"
const val CLOUD_REVIEW = "需核对后重试"
const val CLOUD_BLOCKED = "等待原账号"
const val CLEANUP_WAITING = "待整理"
const val CLEANUP_RUNNING = "整理中"
const val CLEANUP_DONE = "已整理"
const val CLEANUP_FAILED = "整理失败"
const val CLEANUP_BLOCKED = "等待原账号整理"

data class CloudSubmission(
    val id: String = UUID.randomUUID().toString(),
    val profile: String,
    val owner: String,
    val magnet: String,
    val destination: String,
    val label: String,
    val indices: List<Int>? = null,
    val status: String = CLOUD_QUEUED,
    val message: String = "",
    val created: Long = System.currentTimeMillis(),
    val filterSnapshot: MagnetFileFilter? = null,
    val folder: OwnedCloudFolder? = null,
    val cleanup: String = "",
    val cleanupMessage: String = "",
    val cleanupPlan: CleanupPlan? = null,
) {
    val needsCleanup: Boolean
        get() = filterSnapshot?.let { it.enabled && !it.beforeDownload } == true

    fun json() =
        JSONObject()
            .put("id", id)
            .put("profile", profile)
            .put("owner", owner)
            .put("magnet", magnet)
            .put("destination", destination)
            .put("label", label)
            .put("indices", indices?.let { JSONArray(it) } ?: JSONObject.NULL)
            .put("status", status)
            .put("message", message)
            .put("created", created)
            .put("filterSnapshot", filterSnapshot?.json() ?: JSONObject.NULL)
            .put("folder", folder?.json() ?: JSONObject.NULL)
            .put("cleanup", cleanup)
            .put("cleanupMessage", cleanupMessage)
            .put("cleanupPlan", cleanupPlan?.json() ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject): CloudSubmission {
            val a = j.optJSONArray("indices")
            return CloudSubmission(
                j.getString("id"),
                j.getString("profile"),
                j.getString("owner"),
                j.getString("magnet"),
                j.getString("destination"),
                j.getString("label"),
                a?.let { (0 until a.length()).map(a::getInt) },
                j.getString("status"),
                j.optString("message"),
                j.getLong("created"),
                j.optJSONObject("filterSnapshot")?.let(MagnetFileFilter::from),
                j.optJSONObject("folder")?.let(OwnedCloudFolder::from),
                j.optString("cleanup"),
                j.optString("cleanupMessage"),
                j.optJSONObject("cleanupPlan")?.let(CleanupPlan::from),
            )
        }
    }
}

/**
 * Commit before enqueue/exit; RUNNING is never retried automatically after an ambiguous response.
 */
class CloudSubmissionStore(context: Context) {
    private val prefs = context.getSharedPreferences("cloud_submissions", 0)
    val state =
        MutableStateFlow(
            runCatching {
                    val a = JSONArray(prefs.getString("tasks", "[]"))
                    (0 until a.length()).map { CloudSubmission.from(a.getJSONObject(it)) }
                }
                .getOrDefault(emptyList())
        )

    @Synchronized fun get(id: String) = state.value.firstOrNull { it.id == id }

    @Synchronized
    fun add(task: CloudSubmission): CloudSubmission {
        state.value
            .firstOrNull {
                it.profile == task.profile &&
                    it.owner == task.owner &&
                    it.destination == task.destination &&
                    CloudDownloadLink.parse(it.magnet).identity ==
                        CloudDownloadLink.parse(task.magnet).identity &&
                    it.indices == task.indices &&
                    it.filterSnapshot == task.filterSnapshot &&
                    (it.status in setOf(CLOUD_QUEUED, CLOUD_SENDING) ||
                        it.status == CLOUD_ACCEPTED &&
                            (it.cleanup in
                                setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED) ||
                                System.currentTimeMillis() - it.created < 60_000))
            }
            ?.let {
                return it
            }
        save(
            (state.value.filter {
                    it.status in setOf(CLOUD_QUEUED, CLOUD_SENDING) ||
                        it.cleanup in
                            setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED, CLEANUP_FAILED)
                } +
                    state.value
                        .filterNot {
                            it.status in setOf(CLOUD_QUEUED, CLOUD_SENDING) ||
                                it.cleanup in
                                    setOf(
                                        CLEANUP_WAITING,
                                        CLEANUP_RUNNING,
                                        CLEANUP_BLOCKED,
                                        CLEANUP_FAILED,
                                    )
                        }
                        .takeLast(99) +
                    task)
                .distinctBy { it.id }
        )
        return task
    }

    @Synchronized
    fun update(id: String, status: String, message: String = "") {
        save(
            state.value.map { if (it.id == id) it.copy(status = status, message = message) else it }
        )
    }

    @Synchronized
    fun change(id: String, transform: (CloudSubmission) -> CloudSubmission) {
        save(state.value.map { if (it.id == id) transform(it) else it })
    }

    @Synchronized
    fun remove(id: String) {
        require(get(id)?.status !in setOf(CLOUD_QUEUED, CLOUD_SENDING))
        require(get(id)?.cleanup !in setOf(CLEANUP_WAITING, CLEANUP_RUNNING, CLEANUP_BLOCKED))
        save(state.value.filterNot { it.id == id })
    }

    @Synchronized
    fun forgetProfile(profile: String): List<String> {
        val removed = state.value.filter { it.profile == profile }
        if (removed.isNotEmpty()) save(state.value.filterNot { it.profile == profile })
        return removed.map { it.id }
    }

    private fun save(tasks: List<CloudSubmission>) {
        check(
            prefs.edit().putString("tasks", JSONArray(tasks.map { it.json() }).toString()).commit()
        ) {
            "任务无法保存，请重试"
        }
        state.value = tasks
    }
}

class CloudSubmissionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    private val app = context.applicationContext as CloudApp

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val id = inputData.getString("id") ?: return@withContext Result.failure()
            val task = app.cloudSubmissions.get(id) ?: return@withContext Result.success()
            if (task.status == CLOUD_SENDING) {
                app.cloudSubmissions.update(id, CLOUD_REVIEW, "上次提交被中断，结果尚未确认；请先刷新 115 任务核对")
                notify(task, "提交结果需核对")
                return@withContext Result.success()
            }
            if (task.status != CLOUD_QUEUED) return@withContext Result.success()
            val session = app.session
            fun active() =
                app.profile.id == task.profile &&
                    app.session === session &&
                    session.accountId() == task.owner &&
                    session.loggedIn()
            if (!active()) {
                app.cloudSubmissions.update(id, CLOUD_BLOCKED, "请切回创建任务的 115 账号，再点击重试")
                notify(task, "请切回原账号提交")
                return@withContext Result.success()
            }
            val client =
                app.http
                    .newBuilder()
                    .dispatcher(okhttp3.Dispatcher())
                    .addInterceptor { chain ->
                        check(active() && !isStopped) { "账号已切换或任务已停止" }
                        chain.proceed(chain.request())
                    }
                    .build()
            val api =
                app.api.withClient(client) as? Pan115Api ?: return@withContext Result.failure()
            try {
                app.cloudSubmissions.update(id, CLOUD_SENDING)
                cloudIo {
                    check(active()) { "账号已变化" }
                    if (task.needsCleanup) {
                        val hash = magnetInfoHash(task.magnet)
                        val existing = api.cloudTasks().filter { it.hash.equals(hash, true) }
                        if (existing.isNotEmpty()) {
                            val folder = task.folder
                            check(
                                existing.size == 1 &&
                                    folder != null &&
                                    existing.single().directoryId ==
                                        Pan115Api.directoryId(folder.path)
                            ) {
                                "115 已存在该磁力任务，请在离线任务列表核对，未重复提交"
                            }
                            OfflineCleanup(api).verifyFolder(task.destination, folder)
                        } else {
                            val folder =
                                task.folder
                                    ?: api.createCleanupFolder(
                                            task.destination,
                                            "离线-${UUID.randomUUID()}",
                                        )
                                        .also { created ->
                                            app.cloudSubmissions.change(id) {
                                                it.copy(folder = created)
                                            }
                                        }
                            OfflineCleanup(api).verifyFolder(task.destination, folder)
                            check(api.cleanupList(folder.path).isEmpty()) { "任务子目录已有内容，未重复提交离线任务" }
                            api.addCloudDownload(task.magnet, folder.path)
                        }
                    } else if (task.indices == null)
                        api.addCloudDownload(task.magnet, task.destination)
                    else api.addSelectedMagnet(task.magnet, task.destination, task.indices)
                }
                app.cloudSubmissions.change(id) {
                    it.copy(
                        status = CLOUD_ACCEPTED,
                        message = "任务由 115 执行，可在离线任务列表查看",
                        cleanup = if (task.needsCleanup) CLEANUP_WAITING else "",
                    )
                }
                if (task.needsCleanup) CloudCleanupWorker.schedule(app, id)
                notify(task, "115 已接收下载任务")
                Result.success()
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    app.cloudSubmissions.update(
                        id,
                        CLOUD_REVIEW,
                        (if (e is CancellationException) "提交已中断，结果尚未确认"
                        else requestError(e, "提交失败")) + "；重试前请核对 115 任务，避免重复提交",
                    )
                    notify(task, "云下载提交未确认")
                }
                if (e is CancellationException) throw e
                Result.failure()
            } finally {
                client.dispatcher.cancelAll()
            }
        }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                "cloud-submissions",
                "云下载提交结果",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        val n =
            NotificationCompat.Builder(app, "cloud-submissions")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("正在提交 115 云下载任务")
                .setOngoing(true)
                .build()
        return ForegroundInfo(
            id.hashCode() and Int.MAX_VALUE,
            n,
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun notify(task: CloudSubmission, text: String) {
        runCatching {
            val manager = app.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    "cloud-submissions",
                    "云下载提交结果",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
            val open =
                PendingIntent.getActivity(
                    app,
                    task.id.hashCode(),
                    Intent(app, CloudDownloadActivity::class.java).putExtra("showTasks", true),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            manager.notify(
                task.id.hashCode(),
                NotificationCompat.Builder(app, "cloud-submissions")
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(text)
                    .setContentText(task.label)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    companion object {
        private fun work(id: String) =
            OneTimeWorkRequestBuilder<CloudSubmissionWorker>()
                .setInputData(workDataOf("id" to id))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

        suspend fun enqueue(app: CloudApp, task: CloudSubmission): CloudSubmission =
            withContext(Dispatchers.IO) {
                require(
                    task.owner.isNotBlank() &&
                        task.owner == app.session.accountId() &&
                        task.profile == app.profile.id &&
                        app.is115 &&
                        app.session.loggedIn()
                ) {
                    "账号已变化，请重新打开云下载"
                }
                val link = CloudDownloadLink.parse(task.magnet)
                require(!link.isEd2k || task.indices == null && task.filterSnapshot == null) {
                    "ed2k 单文件任务不支持磁力文件过滤"
                }
                task.filterSnapshot?.takeIf { it.enabled }?.validate()
                require(!task.needsCleanup || task.indices == null) { "完成后整理不能同时指定下载前文件序号" }
                val saved = app.cloudSubmissions.add(task)
                if (saved.status == CLOUD_QUEUED) schedule(app, saved.id)
                saved
            }

        private fun schedule(app: CloudApp, id: String) {
            WorkManager.getInstance(app)
                .enqueueUniqueWork("cloud-submit:$id", ExistingWorkPolicy.KEEP, work(id))
                .result
                .get()
        }

        suspend fun retry(app: CloudApp, task: CloudSubmission) =
            withContext(Dispatchers.IO) {
                require(
                    task.profile == app.profile.id &&
                        task.owner == app.session.accountId() &&
                        app.session.loggedIn()
                ) {
                    "请切回原账号"
                }
                require(
                    app.cloudSubmissions.get(task.id)?.status in setOf(CLOUD_REVIEW, CLOUD_BLOCKED)
                )
                app.cloudSubmissions.update(task.id, CLOUD_QUEUED)
                WorkManager.getInstance(app)
                    .enqueueUniqueWork(
                        "cloud-submit:${task.id}",
                        ExistingWorkPolicy.REPLACE,
                        work(task.id),
                    )
                    .result
                    .get()
            }

        fun reconcile(app: CloudApp) {
            CloudCleanupWorker.reconcile(app)
            // Re-enqueue only unsent work (e.g. process killed between commit and WorkManager
            // enqueue).
            app.cloudSubmissions.state.value
                .filter { it.status == CLOUD_QUEUED }
                .forEach { task ->
                    WorkManager.getInstance(app)
                        .enqueueUniqueWork(
                            "cloud-submit:${task.id}",
                            ExistingWorkPolicy.KEEP,
                            work(task.id),
                        )
                }
        }
    }
}
