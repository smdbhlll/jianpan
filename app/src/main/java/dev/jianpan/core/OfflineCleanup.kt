package dev.jianpan.core

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

data class OwnedCloudFolder(val path: String, val name: String) {
    fun json() = JSONObject().put("path", path).put("name", name)

    companion object {
        fun from(j: JSONObject) = OwnedCloudFolder(j.getString("path"), j.getString("name"))
    }
}

data class CleanupPlan(
    val scope: String,
    val pending: List<Node>,
    val kept: Int,
    val excluded: Int,
) {
    fun json() =
        JSONObject()
            .put("scope", scope)
            .put("pending", JSONArray(pending.map { it.json() }))
            .put("kept", kept)
            .put("excluded", excluded)

    companion object {
        fun from(j: JSONObject): CleanupPlan {
            val a = j.getJSONArray("pending")
            return CleanupPlan(
                j.getString("scope"),
                (0 until a.length()).map { Node.from(a.getJSONObject(it)) },
                j.getInt("kept"),
                j.getInt("excluded"),
            )
        }
    }
}

class CloudFilesPending(message: String) : IOException(message)

/** Never infer task ownership from a human-readable filename or the user's destination alone. */
class OfflineCleanup(private val api: Pan115Api) {
    fun verifyFolder(destination: String, folder: OwnedCloudFolder) {
        require(
            cloudPath(folder.path) != "/" && parentPath(folder.path) == cloudPath(destination)
        ) {
            "整理目录不属于本次任务"
        }
        val id = Pan115Api.directoryId(folder.path)
        val found = api.cleanupList(destination).singleOrNull { it.remoteId == id }
        check(found?.directory == true && found.name == folder.name && found.path == folder.path) {
            "任务子目录已移动、改名或删除，已停止自动整理"
        }
    }

    fun prepare(
        destination: String,
        folder: OwnedCloudFolder,
        remote: CloudTask115,
        expectedHash: String,
        filter: MagnetFileFilter,
    ): CleanupPlan {
        require(filter.enabled && !filter.beforeDownload)
        filter.validate()
        require(remote.hash.equals(expectedHash, true) && remote.status == 2) { "离线任务尚未完成" }
        verifyFolder(destination, folder)
        val rootId = Pan115Api.directoryId(folder.path)
        if (remote.directoryId.isNotBlank())
            check(remote.directoryId == rootId) { "115 任务保存目录与本次子目录不一致，未执行整理" }
        if (!remote.fileId.matches(Regex("[0-9]+")) || remote.fileId.all { it == '0' })
            throw CloudFilesPending("115 尚未返回可核对的任务文件标识")
        val scope =
            if (remote.fileId == rootId) {
                check(remote.directoryId == rootId) { "无法核对离线任务目录" }
                folder.path
            } else {
                val result =
                    api.cleanupList(folder.path).singleOrNull { it.remoteId == remote.fileId }
                        ?: throw CloudFilesPending("任务文件尚未在独立目录中确认落盘")
                result.path
            }
        val files = scan(folder, scope)
        if (files.isEmpty()) throw CloudFilesPending("任务文件清单尚未就绪")
        val entries = files.mapIndexed { i, n -> TorrentEntry(i, n.name, n.size) }
        val keep = filter.select(entries).map { it.index }.toSet()
        val remove = files.filterIndexed { i, _ -> i !in keep }
        return CleanupPlan(scope, remove, keep.size, remove.size)
    }

    fun scan(folder: OwnedCloudFolder, scope: String): List<Node> {
        require(scope == folder.path || scope.startsWith(folder.path + "/")) { "整理范围超出本次目录" }
        // Resolve every component through its actual parent; a moved result is not followed by ID.
        var path = folder.path
        var node: Node? = null
        for (id in scope.removePrefix(folder.path).split('/').filter { it.isNotBlank() }) {
            node =
                api.cleanupList(path).singleOrNull { it.remoteId == id }
                    ?: throw IOException("任务文件位置已变化，未继续整理")
            path = node.path
        }
        if (node != null && !node.directory) return listOf(node)
        val all = mutableListOf<Node>()
        val queue = ArrayDeque<Pair<String, Int>>()
        val visited = mutableSetOf<String>()
        queue.add(scope to 0)
        while (queue.isNotEmpty()) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val (directory, depth) = queue.removeFirst()
            check(
                depth <= 64 && visited.add(Pan115Api.directoryId(directory)) && visited.size <= 5000
            ) {
                "任务目录层级异常，已停止整理"
            }
            for (child in api.cleanupList(directory)) {
                if (child.directory) queue.add(child.path to depth + 1) else all.add(child)
                check(all.size + queue.size <= 100000) { "任务文件过多，请手动整理" }
            }
        }
        check(all.map { it.remoteId }.distinct().size == all.size) { "任务清单存在重复文件，已停止整理" }
        return all
    }

    /** A persisted plan is replayed only against unchanged IDs still inside the owned scope. */
    fun remaining(destination: String, folder: OwnedCloudFolder, plan: CleanupPlan): List<Node> {
        verifyFolder(destination, folder)
        require(plan.scope == folder.path || plan.scope.startsWith(folder.path + "/")) {
            "整理范围超出任务目录"
        }
        val present = scan(folder, folder.path).associateBy { it.remoteId }
        return plan.pending.mapNotNull { old ->
            require(
                old.provider == "115" &&
                    !old.directory &&
                    old.path.startsWith(folder.path + "/") &&
                    (old.path == plan.scope || old.path.startsWith(plan.scope + "/"))
            ) {
                "整理计划超出任务范围"
            }
            val now = present[old.remoteId] ?: return@mapNotNull null
            check(
                now.path == old.path &&
                    now.name == old.name &&
                    now.size == old.size &&
                    (old.sha1.isBlank() || now.sha1 == old.sha1)
            ) {
                "任务文件已发生变化，未删除该文件"
            }
            now
        }
    }

    fun recycle(files: List<Node>) {
        if (files.isNotEmpty()) api.manage("delete", files)
    }
}
