package dev.jianpan.core

import java.util.PriorityQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class SpaceEntry(val path: String, val name: String, val size: Long)
internal data class SpaceUsage(val files: Int = 0, val size: Long = 0L)
internal data class ScanProgress(val folders: Int, val usage: SpaceUsage, val skipped: Int)
internal data class SpaceReport(
    val progress: ScanProgress,
    val categories: Map<String, SpaceUsage>,
    val largest: List<SpaceEntry>,
    val duplicates: List<List<SpaceEntry>>,
    val unchecked: Int,
    val emptyFolders: List<SpaceEntry>,
)

private val archives = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "zst", "iso")
private val documents = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "epub", "mobi", "wps")

private fun Node.spaceCategory() = when {
    video -> "视频"
    audio -> "音频"
    image -> "图片"
    extension in archives -> "压缩包与镜像"
    category == 4 || text || extension in documents -> "文档与文本"
    else -> "其他"
}

private fun String.validDigest(length: Int) = this.length == length && any { it != '0' } &&
    all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

private fun Node.duplicateKey(): String? {
    if (size <= 0) return null
    val digest = when {
        sha1.validDigest(40) -> sha1
        md5.validDigest(32) -> md5
        else -> return null
    }
    return "${digest.lowercase()}:$size"
}

/** Walk one directory at a time. Keep compact results instead of retaining whole directory listings. */
internal suspend fun analyzeSpace(
    root: String,
    progress: (ScanProgress) -> Unit,
    list: suspend (String) -> List<Node>,
): SpaceReport {
    val pending = ArrayDeque<SpaceEntry>()
    pending.add(SpaceEntry(root, "", 0))
    val seen = hashSetOf(root)
    val categories = mutableMapOf<String, SpaceUsage>()
    val largest = PriorityQueue(compareBy<SpaceEntry> { it.size })
    val first = hashMapOf<String, SpaceEntry>()
    val duplicates = mutableMapOf<String, MutableList<SpaceEntry>>()
    val empty = mutableListOf<SpaceEntry>()
    var usage = SpaceUsage()
    var folders = 0
    var skipped = 0
    var unchecked = 0
    var indexed = 0
    var consecutiveErrors = 0
    var lastUpdate = 0L
    val context = currentCoroutineContext()
    while (pending.isNotEmpty()) {
        context.ensureActive()
        val folder = pending.removeLast()
        val children = try {
            list(folder.path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            context.ensureActive()
            if (folder.path == root || e is IllegalStateException ||
                e is PanException && e.code in listOf(-6, -7, 110, 111, 112, 113, 115, 118, 8001)) throw e
            skipped++
            if (++consecutiveErrors >= 3) {
                skipped += pending.size
                break
            }
            continue
        }
        consecutiveErrors = 0
        folders++
        if (children.isEmpty() && folder.path != root) empty.add(folder)
        for (node in children) {
            context.ensureActive()
            val entry = SpaceEntry(node.path, node.name, node.size.coerceAtLeast(0))
            if (node.directory) {
                val id = node.remoteId.takeUnless { it.isBlank() || it == "0" } ?: node.path
                if (node.path != root && seen.add(id)) pending.add(entry)
                continue
            }
            val type = node.spaceCategory()
            val previous = categories[type] ?: SpaceUsage()
            categories[type] = SpaceUsage(previous.files + 1, previous.size + entry.size)
            usage = SpaceUsage(usage.files + 1, usage.size + entry.size)
            if (entry.size == 0L) continue
            if (largest.size < 100 || entry.size > largest.element().size) {
                largest.add(entry)
                if (largest.size > 100) largest.poll()
            }
            // Bound the in-memory index on large drives and report how many files were excluded.
            val key = node.duplicateKey()
            if (key == null || indexed >= 100_000) {
                unchecked++
                continue
            }
            indexed++
            val original = first.putIfAbsent(key, entry)
            if (original != null) duplicates.getOrPut(key) { mutableListOf(original) }.add(entry)
        }
        val now = System.nanoTime()
        if (now - lastUpdate > 150_000_000 || folders == 1) {
            progress(ScanProgress(folders, usage, skipped))
            lastUpdate = now
        }
    }
    return SpaceReport(
        ScanProgress(folders, usage, skipped), categories, largest.sortedByDescending { it.size },
        duplicates.values.sortedByDescending { it.first().size * (it.size - 1) }, unchecked, empty,
    )
}
