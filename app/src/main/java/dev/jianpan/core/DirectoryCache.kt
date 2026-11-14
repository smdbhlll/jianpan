package dev.jianpan.core

import org.json.JSONArray
import org.json.JSONObject

class DirectoryCache(private val disk: BoundedCache) {
    data class Listing(val files: List<Node>, val time: Long) {
        val fresh
            get() = System.currentTimeMillis() - time in 0 until 5 * 60_000
    }

    private val memory = LinkedHashMap<String, Listing>(16, .75f, true)

    private fun key(owner: String, path: String) = "$owner:directory:$path"

    @Synchronized fun peek(owner: String, path: String) = memory[key(owner, path)]

    @Synchronized
    fun read(owner: String, path: String): Listing? {
        val k = key(owner, path)
        return memory[k]
            ?: runCatching {
                val j = JSONObject(String(disk.read(k) ?: return null, Charsets.UTF_8))
                Listing(nodes(j), j.getLong("time")).also { remember(k, it) }
            }
                .getOrNull()
    }

    @Synchronized
    fun write(owner: String, path: String, files: List<Node>, epoch: Long) {
        if (epoch != disk.generation) return
        val entry = Listing(files, System.currentTimeMillis())
        val k = key(owner, path)
        disk.write(
            k,
            JSONObject()
                .put("time", entry.time)
                .put("list", JSONArray(files.map { it.json() }))
                .toString()
                .toByteArray(),
            epoch,
        )
        remember(k, entry)
    }

    private fun remember(key: String, listing: Listing) {
        memory[key] = listing
        while (
            memory.size > 32 || memory.values.sumOf { it.files.size } > 30_000 && memory.size > 1
        ) memory.remove(memory.keys.first())
    }

    @Synchronized
    fun invalidate(owner: String, paths: Collection<String>) {
        paths.forEach {
            val k = key(owner, it)
            memory.remove(k)
            disk.remove(k)
        }
    }

    @Synchronized
    fun invalidate() {
        memory.clear()
    }
}
