package dev.jianpan.core

/** Recent searches stay in memory; file mutations and account changes invalidate them. */
class SearchCache {
    private data class Key(val owner: String, val directory: String, val query: String)
    private data class Entry(val files: List<Node>, val time: Long)

    private val entries = LinkedHashMap<Key, Entry>(16, .75f, true)
    var generation: Long = 0
        private set

    @Synchronized
    fun read(owner: String, query: String, directory: String = "/"): List<Node>? =
        entries[Key(owner, directory, query)]
            ?.takeIf {
                System.currentTimeMillis() - it.time in 0 until 120_000
            }
            ?.files

    @Synchronized
    fun write(owner: String, query: String, files: List<Node>, epoch: Long, directory: String = "/") {
        if (epoch != generation || owner.isBlank()) return
        entries[Key(owner, directory, query)] = Entry(files, System.currentTimeMillis())
        while (entries.size > 16 || entries.values.sumOf { it.files.size } > 20_000) entries.remove(
            entries.keys.first()
        )
    }

    @Synchronized
    fun invalidate() {
        generation++
        entries.clear()
    }
}
