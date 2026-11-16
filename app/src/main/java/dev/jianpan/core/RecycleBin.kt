package dev.jianpan.core

/** Recycle IDs are provider supplied and are distinct from live file IDs and paths. */
data class RecycleEntry(
    val id: String,
    val name: String,
    val directory: Boolean,
    val size: Long,
    val deletedAt: Long,
    val originalLocation: String,
)

data class RecyclePage(val entries: List<RecycleEntry>, val nextOffset: Int?)

internal fun recycleIds(entries: List<RecycleEntry>): List<String> {
    require(entries.isNotEmpty()) { "请先选择回收站项目" }
    return entries
        .map { it.id }
        .distinct()
        .onEach {
            require(it.matches(Regex("[0-9]+")) && it.any { c -> c != '0' }) { "回收站项目标识无效，请刷新" }
        }
}
