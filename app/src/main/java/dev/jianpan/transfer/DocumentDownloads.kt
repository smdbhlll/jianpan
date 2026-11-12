package dev.jianpan.transfer

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.system.Os
import android.system.OsConstants
import dev.jianpan.core.validName
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

class DocumentDownloadTarget(private val context: Context, private val uri: Uri) : DownloadTarget {
    override val writeLockKey: String
        get() = uri.toString()

    private val resolver
        get() = context.contentResolver

    override fun length(): Long =
        resolver.openFileDescriptor(uri, "r")?.use { p ->
            val size = p.statSize
            if (size < 0) throw IOException("此目录不支持断点下载，请选择设备本地目录")
            size
        } ?: throw IOException("下载文件不可访问，请重新选择目录")

    override fun inputStream() = resolver.openInputStream(uri) ?: throw IOException("无法校验下载文件")

    override fun write(
        offset: Long,
        beforeWrite: () -> Unit,
        block: (write: (ByteArray, Int) -> Unit) -> Unit,
    ) {
        resolver.openFileDescriptor(uri, "rw")?.use { p ->
            try {
                Os.lseek(p.fileDescriptor, offset, OsConstants.SEEK_SET)
            } catch (e: Exception) {
                throw IOException("此目录不支持断点写入，请选择设备本地目录", e)
            }
            FileOutputStream(p.fileDescriptor).use { out ->
                beforeWrite()
                out.channel.truncate(offset)
                out.channel.position(offset)
                block { bytes, n ->
                    val buffer = ByteBuffer.wrap(bytes, 0, n)
                    while (buffer.hasRemaining()) out.channel.write(buffer)
                }
                out.channel.force(true)
            }
        } ?: throw IOException("没有下载目录的写入权限，请重新选择")
    }

    override fun reset() {
        write(0, {}) {}
    }
}

object DocumentDownloads {
    fun initialLocation(tree: String): Uri? = runCatching {
        val uri = Uri.parse(tree)
        Docs.buildDocumentUriUsingTree(uri, Docs.getTreeDocumentId(uri))
    }
        .getOrNull()

    fun checkWritable(context: Context, tree: Uri) {
        val root = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))
        val canCreate =
            context.contentResolver
                .query(root, arrayOf(Docs.Document.COLUMN_FLAGS), null, null, null)
                ?.use { c ->
                    c.moveToFirst() && c.getInt(0) and Docs.Document.FLAG_DIR_SUPPORTS_CREATE != 0
                } ?: false
        if (!canCreate) throw IOException("下载目录不可写，请重新选择设备上的目录")
    }

    fun label(context: Context, tree: Uri): String =
        runCatching {
            val id = Docs.getTreeDocumentId(tree)
            if (tree.authority == "com.android.externalstorage.documents") {
                val volume = id.substringBefore(':')
                return@runCatching (if (volume == "primary") "内部存储" else volume) +
                    " / " +
                    id.substringAfter(':', "").replace("/", " / ")
            }
            val root = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))
            context.contentResolver
                .query(root, arrayOf(Docs.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }
            .getOrNull()
            ?: Uri.decode(tree.lastPathSegment.orEmpty()).substringAfter(':').ifBlank { "所选目录" }

    fun create(context: Context, tree: Uri, relative: String): Uri {
        val pieces = relative.split('/').filter { it.isNotBlank() }.map(::validName)
        require(pieces.isNotEmpty())
        val resolver = context.contentResolver
        val parent = createDirectory(context, tree, pieces.dropLast(1).joinToString("/"))
        val name = pieces.last()
        val type =
            android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
        return Docs.createDocument(resolver, parent, type, name) ?: throw IOException("无法在所选目录创建文件")
    }

    fun createDirectory(context: Context, tree: Uri, relative: String): Uri {
        val resolver = context.contentResolver
        var parent = Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree))
        for (name in relative.split('/').filter { it.isNotBlank() }.map(::validName)) {
            val children = Docs.buildChildDocumentsUriUsingTree(tree, Docs.getDocumentId(parent))
            var found: Uri? = null
            resolver
                .query(
                    children,
                    arrayOf(
                        Docs.Document.COLUMN_DOCUMENT_ID,
                        Docs.Document.COLUMN_DISPLAY_NAME,
                        Docs.Document.COLUMN_MIME_TYPE,
                    ),
                    null,
                    null,
                    null,
                )
                ?.use { c ->
                    while (c.moveToNext()) if (
                        c.getString(1) == name && c.getString(2) == Docs.Document.MIME_TYPE_DIR
                    ) {
                        found = Docs.buildDocumentUriUsingTree(tree, c.getString(0))
                        break
                    }
                }
            parent =
                found
                    ?: Docs.createDocument(resolver, parent, Docs.Document.MIME_TYPE_DIR, name)
                    ?: throw IOException("无法创建下载子目录")
        }
        return parent
    }
}
