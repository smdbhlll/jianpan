package dev.jianpan.playback

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jianpan.CloudApp
import dev.jianpan.core.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Local progress is durable; cloud work never owns the player or blocks media preparation. */
class PlaybackHistory(private val app: CloudApp) {
    private val prefs = app.getSharedPreferences("playback_progress", 0)
    private val settings = app.getSharedPreferences("settings", 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<String, Session>()
    private val activeKeys = mutableMapOf<String, String>()
    private val locks = mutableMapOf<String, Mutex>()
    var sync115 by mutableStateOf(settings.getBoolean("sync115Progress", true))
        private set

    fun updateSync115(enabled: Boolean) {
        sync115 = enabled
        settings.edit().putBoolean("sync115Progress", enabled).apply()
    }

    @Synchronized fun get(id: String?) = sessions[id]

    @Synchronized
    fun open(owner: String, node: Node): Session? {
        if (owner.isBlank() || owner != app.session.accountId()) return null
        val key = playbackProgressKey(owner, node)
        sessions[activeKeys[key]]
            ?.takeIf { it.belongsToCurrentProfile() && it.node == node }
            ?.let {
                return it
            }
        val id = UUID.randomUUID().toString()
        while (sessions.size >= 32) {
            val removed = sessions.remove(sessions.keys.first()) ?: continue
            val removedKey = playbackProgressKey(removed.owner, removed.node)
            if (activeKeys[removedKey] == removed.id) activeKeys.remove(removedKey)
        }
        locks.entries.removeAll { it.key !in activeKeys && !it.value.isLocked }
        activeKeys[key] = id
        return Session(id, owner, node, locks.getOrPut(key) { Mutex() }).also { sessions[id] = it }
    }

    @Synchronized
    fun read(owner: String, node: Node): PlaybackProgress? = read(playbackProgressKey(owner, node))

    fun observeWatchedFraction(owner: String, node: Node): Flow<Float> {
        val key = playbackProgressKey(owner, node)
        return callbackFlow {
                fun publish() { trySend(read(key)?.watchedFraction ?: 0f) }
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
                    if (changed == key || changed == null) publish()
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                publish()
                awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            .conflate()
            .distinctUntilChanged()
    }

    private fun read(key: String): PlaybackProgress? = runCatching {
        val j = JSONObject(prefs.getString(key, null) ?: return null)
        PlaybackProgress(
            j.getLong("position"),
            j.getLong("duration"),
            j.getLong("updated"),
            j.optBoolean("completed"),
            j.optBoolean("pending"),
        )
    }
        .getOrNull()

    @Synchronized
    private fun store(key: String, progress: PlaybackProgress) {
        val edit =
            prefs
                .edit()
                .putString(
                    key,
                    JSONObject()
                        .put("position", progress.positionMs)
                        .put("duration", progress.durationMs)
                        .put("updated", progress.updatedAt)
                        .put("completed", progress.completed)
                        .put("pending", progress.pendingSync)
                        .toString(),
                )
        // Bound private history independently of the disposable media cache.
        if (prefs.all.size >= 500)
            prefs.all.keys
                .filter { it != key }
                .sortedBy { read(it)?.updatedAt ?: 0 }
                .take(prefs.all.size - 499)
                .forEach(edit::remove)
        edit.apply()
    }

    inner class Session
    internal constructor(
        val id: String,
        val owner: String,
        val node: Node,
        private val mutex: Mutex,
    ) {
        private val key = playbackProgressKey(owner, node)
        private val profileId = app.profile.id
        private val boundSession = app.session
        private val api =
            app.api.withClient(
                app.http
                    .newBuilder()
                    .callTimeout(2, TimeUnit.SECONDS)
                    .connectTimeout(2, TimeUnit.SECONDS)
                    .readTimeout(2, TimeUnit.SECONDS)
                    .build()
            )
        private var sending = false
        private var requested = false
        @Volatile private var lastSentAt = 0L
        @Volatile private var restored = false
        @Volatile private var awaitingResumeChoice = false
        @Volatile
        var pendingResume: PlaybackProgress? = null
            private set

        var status by mutableStateOf("本机保存")
            private set

        val local
            get() = synchronized(this@PlaybackHistory) { read(key) }

        private fun current() =
            app.profile.id == profileId &&
                app.session === boundSession &&
                boundSession.accountId() == owner &&
                synchronized(this@PlaybackHistory) { activeKeys[key] == id }

        fun belongsToCurrentProfile() = current()

        fun beginRestore() {
            awaitingResumeChoice = true
        }

        fun offerResume(progress: PlaybackProgress) {
            pendingResume = progress
            awaitingResumeChoice = true
        }

        fun finishRestore() {
            pendingResume = null
            awaitingResumeChoice = false
        }

        private fun cloudEnabled() =
            node.provider == "115" &&
                node.video &&
                node.pickCode.isNotBlank() &&
                sync115 &&
                boundSession.loggedIn() &&
                current()

        private fun status(text: String) {
            main.post { status = text }
        }

        suspend fun restore(): PlaybackProgress? {
            pendingResume?.let {
                return it
            }
            val initial = local
            if (!cloudEnabled()) {
                restored = true
                return initial
            }
            status("正在读取 115 播放进度")
            return try {
                val remote = mutex.withLock {
                    if (!cloudEnabled()) null else runInterruptible { api.playbackProgress(node) }
                }
                if (!current()) return initial
                val merged = mergePlaybackProgress(initial, remote, System.currentTimeMillis())
                synchronized(this@PlaybackHistory) {
                    if (local == initial && merged != null) store(key, merged)
                }
                status(if (remote != null) "已读取 115 播放进度" else "本机保存")
                merged
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status("115 暂未同步，本机记录保留")
                initial
            } finally {
                restored = true
            }
        }

        /** Called on the player's main thread, including pause, seek, completion and exit. */
        fun record(position: Long, duration: Long, completed: Boolean, force: Boolean = false) {
            if (duration <= 0 || position < 0 || !current() || awaitingResumeChoice) return
            val value =
                PlaybackProgress(
                    position.coerceAtMost(duration),
                    duration,
                    System.currentTimeMillis(),
                    completed,
                    node.provider == "115" && node.video,
                )
            synchronized(this@PlaybackHistory) { store(key, value) }
            if (!cloudEnabled() || !restored) return
            val now = android.os.SystemClock.elapsedRealtime()
            if (!force && now - lastSentAt < 15_000) return
            requestUpload()
        }

        private fun requestUpload() {
            synchronized(this) {
                requested = true
                if (sending) return
                sending = true
            }
            scope.launch {
                try {
                    while (true) {
                        synchronized(this@Session) {
                            if (!requested) return@launch
                            requested = false
                        }
                        if (!cloudEnabled() || awaitingResumeChoice) return@launch
                        val value = local ?: return@launch
                        if (!value.pendingSync) continue
                        try {
                            val sent = mutex.withLock {
                                if (!cloudEnabled() || awaitingResumeChoice) false
                                else
                                    runInterruptible {
                                        api.savePlaybackProgress(
                                            node,
                                            value.positionMs / 1000,
                                            value.completed,
                                        )
                                    }
                            }
                            if (sent) {
                                synchronized(this@PlaybackHistory) {
                                    if (local == value) store(key, value.copy(pendingSync = false))
                                }
                                status("已同步至 115")
                            } else status("本机保存，115 暂未同步")
                        } catch (_: Exception) {
                            status("115 同步失败，本机记录保留")
                        }
                        lastSentAt = android.os.SystemClock.elapsedRealtime()
                    }
                } finally {
                    synchronized(this@Session) {
                        sending = false
                        if (requested) requestUpload()
                    }
                }
            }
        }
    }
}
