package dev.jianpan.transfer

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/** Allows a verified range to write directly to either a local file or a system document. */
interface DownloadTarget {
    val writeLockKey: String

    fun length(): Long

    fun inputStream(): InputStream

    fun write(
        offset: Long,
        beforeWrite: () -> Unit = {},
        block: (write: (ByteArray, Int) -> Unit) -> Unit,
    )

    fun reset()
}

class FileDownloadTarget(private val file: File) : DownloadTarget {
    override val writeLockKey: String
        get() = file.absoluteFile.normalize().path

    override fun length() = if (file.exists()) file.length() else 0L

    override fun inputStream() = file.inputStream()

    override fun write(
        offset: Long,
        beforeWrite: () -> Unit,
        block: (write: (ByteArray, Int) -> Unit) -> Unit,
    ) {
        RandomAccessFile(file, "rw").use { out ->
            beforeWrite()
            out.setLength(offset)
            out.seek(offset)
            block { bytes, n -> out.write(bytes, 0, n) }
            out.fd.sync()
        }
    }

    override fun reset() {
        file.delete()
    }
}
