package dev.jianpan.core

import android.content.SharedPreferences

data class FileSortOrder(val mode: Int = 0, val descending: Boolean = false) {
    init {
        require(mode in 0..2)
    }

    fun select(value: Int) = FileSortOrder(value, if (mode == value) !descending else value != 0)
}

data class ResolvedFolderSort(
    val order: FileSortOrder,
    val source: String? = null,
    val descendants: Boolean = false,
)

/**
 * Exact rules retain their old keys. Only explicitly recursive ancestors participate in
 * inheritance.
 */
class FolderSortPreferences(private val prefs: SharedPreferences) {
    var foldersFirst: Boolean
        get() = prefs.getBoolean("foldersFirst", true)
        set(value) {
            prefs.edit().putBoolean("foldersFirst", value).apply()
        }

    fun defaultOrder(): FileSortOrder {
        val mode = prefs.getInt("sort", 0).takeIf { it in 0..2 } ?: 0
        return FileSortOrder(mode, prefs.getBoolean("sortDescending", mode != 0))
    }

    fun folderOrder(owner: String, path: String): FileSortOrder? {
        if (owner.isBlank()) return null
        val encoded = prefs.getInt(key(owner, path), -1)
        return encoded.takeIf { it in 0..5 }?.let { FileSortOrder(it / 2, it % 2 == 1) }
    }

    fun appliesToChildren(owner: String, path: String) =
        folderOrder(owner, path) != null && prefs.getBoolean(childrenKey(owner, path), false)

    fun resolve(owner: String, path: String): ResolvedFolderSort {
        val current = cloudPath(path)
        folderOrder(owner, current)?.let {
            return ResolvedFolderSort(it, current, appliesToChildren(owner, current))
        }
        var ancestor = current
        while (ancestor != "/") {
            ancestor = ancestor.substringBeforeLast('/').ifBlank { "/" }
            if (appliesToChildren(owner, ancestor))
                return ResolvedFolderSort(folderOrder(owner, ancestor)!!, ancestor, true)
        }
        return ResolvedFolderSort(defaultOrder())
    }

    fun setDefault(order: FileSortOrder) {
        prefs
            .edit()
            .putInt("sort", order.mode)
            .putBoolean("sortDescending", order.descending)
            .apply()
    }

    fun setFolder(owner: String, path: String, order: FileSortOrder) {
        require(owner.isNotBlank())
        prefs
            .edit()
            .putInt(key(owner, path), order.mode * 2 + if (order.descending) 1 else 0)
            .apply()
    }

    fun setChildren(owner: String, path: String, enabled: Boolean) {
        require(folderOrder(owner, path) != null) { "请先开启仅当前文件夹" }
        prefs.edit().putBoolean(childrenKey(owner, path), enabled).apply()
    }

    fun clearFolder(owner: String, path: String) {
        if (owner.isNotBlank())
            prefs.edit().remove(key(owner, path)).remove(childrenKey(owner, path)).apply()
    }

    private fun key(owner: String, path: String) = "folderSort:$owner:${cloudPath(path)}"

    private fun childrenKey(owner: String, path: String) =
        "folderSortChildren:$owner:${cloudPath(path)}"
}
