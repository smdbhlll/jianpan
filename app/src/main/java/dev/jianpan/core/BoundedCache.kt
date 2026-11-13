package dev.jianpan.core

import java.io.File
import java.security.MessageDigest

/** A single disk budget shared by thumbnails, directory snapshots and small text files. */
class BoundedCache(private val directory: File, limit: Long) {
    @Volatile
    var generation: Long = 0
        private set

    @Volatile
    var maxBytes: Long = limit
        private set

    private var usedBytes = 0L

    init {
        directory.mkdirs()
        usedBytes = directory.listFiles()?.sumOf { it.length() } ?: 0
        trim()
    }

    private fun file(key: String) =
        File(
            directory,
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") {
                "%02x".format(it)
            },
        )

    @Synchronized
    fun read(key: String): ByteArray? {
        val f = file(key)
        return runCatching {
            if (!f.isFile) null
            else f.readBytes().also { f.setLastModified(System.currentTimeMillis()) }
        }
            .getOrNull()
    }

    @Synchronized
    fun write(key: String, data: ByteArray, epoch: Long = generation) {
        if (epoch != generation || data.size > maxBytes || maxBytes <= 0) return
        directory.mkdirs()
        val f = file(key)
        val temp = File(directory, f.name + ".tmp")
        val oldSize = if (f.isFile) f.length() else 0
        try {
            temp.outputStream().use { it.write(data) }
            if (!temp.renameTo(f)) {
                f.delete()
                check(temp.renameTo(f))
            }
            f.setLastModified(System.currentTimeMillis())
            usedBytes += data.size - oldSize
            trim()
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun resize(limit: Long) {
        require(limit >= 0)
        maxBytes = limit
        trim()
    }

    @Synchronized
    fun remove(key: String) {
        val f = file(key)
        val n = f.length()
        if (f.delete()) usedBytes -= n
    }

    @Synchronized
    fun size(): Long {
        usedBytes = directory.listFiles()?.sumOf { it.length() } ?: 0
        return usedBytes
    }

    @Synchronized
    fun clear() {
        generation++
        directory.listFiles()?.forEach { it.delete() }
        usedBytes = 0
    }

    @Synchronized
    private fun trim() {
        if (usedBytes <= maxBytes) return
        val files =
            directory.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            val n = f.length()
            if (f.delete()) total -= n
        }
        usedBytes = total
    }
}

fun fileCacheKey(owner: String, kind: String, node: Node) =
    "$owner:$kind:${node.provider}:${node.remoteId}:${node.path}:${node.modified}:${node.size}:${node.md5}:${node.sha1}"
