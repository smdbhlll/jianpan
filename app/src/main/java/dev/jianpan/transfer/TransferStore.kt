package dev.jianpan.transfer

import android.content.Context
import android.util.AtomicFile
import dev.jianpan.core.Node
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

const val QUEUED = "等待中"
const val RUNNING = "传输中"
const val PAUSED = "已暂停"
const val DONE = "已完成"
const val ERROR = "错误"

data class Transfer(
    val id: String = UUID.randomUUID().toString(),
    val upload: Boolean,
    val node: Node,
    val local: String,
    val status: String = QUEUED,
    val done: Long = 0,
    val total: Long = node.size,
    val error: String = "",
    val uploadId: String = "",
    val parts: Int = 0,
    val etag: String = "",
    val owner: String = "",
    val worker: String = "",
    val treeUri: String = "",
    val relativePath: String = node.name,
    val linkedProfile: String = "",
) {
    fun json() =
        JSONObject()
            .put("id", id)
            .put("upload", upload)
            .put("node", node.json())
            .put("local", local)
            .put("status", status)
            .put("done", done)
            .put("total", total)
            .put("error", error)
            .put("uploadId", uploadId)
            .put("parts", parts)
            .put("etag", etag)
            .put("owner", owner)
            .put("worker", worker)
            .put("treeUri", treeUri)
            .put("relativePath", relativePath)
            .put("linkedProfile", linkedProfile)

    companion object {
        fun from(j: JSONObject) =
            Transfer(
                j.getString("id"),
                j.getBoolean("upload"),
                Node.from(j.getJSONObject("node")),
                j.getString("local"),
                j.getString("status"),
                j.optLong("done"),
                j.optLong("total"),
                j.optString("error"),
                j.optString("uploadId"),
                j.optInt("parts"),
                j.optString("etag"),
                j.optString("owner"),
                j.optString("worker"),
                j.optString("treeUri"),
                j.optString("relativePath", j.getJSONObject("node").optString("server_filename")),
                j.optString("linkedProfile"),
            )
    }
}

class TransferStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "transfers.json"))
    val state = MutableStateFlow<List<Transfer>>(emptyList())
    internal val confirmedUploads = MutableSharedFlow<Pair<String, Node>>()

    init {
        runCatching {
            val a = JSONArray(String(file.readFully(), Charsets.UTF_8))
            state.value =
                (0 until a.length())
                    .map { Transfer.from(a.getJSONObject(it)) }
                    // WorkManager reschedules interrupted work with the same id after a process
                    // restart; keep those tasks queued so the rescheduled worker can resume them.
                    .map { if (it.status == RUNNING) it.copy(status = QUEUED) else it }
            persist(state.value)
        }
    }

    @Synchronized fun get(id: String) = state.value.find { it.id == id }

    @Synchronized
    fun add(t: Transfer) {
        persist(state.value + t)
    }

    @Synchronized
    fun update(id: String, change: (Transfer) -> Transfer): Transfer? {
        val current = get(id) ?: return null
        val updated = change(current)
        if (updated == current) return current
        persist(state.value.map { if (it.id == id) updated else it })
        return updated
    }

    @Synchronized
    fun remove(id: String): Transfer? {
        val removed = get(id) ?: return null
        persist(state.value.filterNot { it.id == id })
        return removed
    }

    private fun persist(tasks: List<Transfer>) {
        val out = file.startWrite()
        try {
            out.write(JSONArray(tasks.map { it.json() }).toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        state.value = tasks
    }
}
