package dev.jianpan.core

import okhttp3.OkHttpClient

/** Provider boundaries keep file identities, uploads and playback protocols separate. */
interface CloudApi {
    fun withClient(client: OkHttpClient): CloudApi

    fun reset()

    fun account(): Account

    fun list(path: String): List<Node>

    fun listProgressive(path: String, progress: (List<Node>) -> Unit): List<Node>

    fun search(keyword: String, directory: String = "/"): List<Node>

    fun mkdir(parent: String, name: String)

    fun manage(operation: String, files: List<Node>, destination: String = "", newName: String = "")

    fun renameBatch(names: Map<Node, String>)

    fun downloadSource(file: Node): MediaSource

    fun playbackSource(file: Node, route: PlaybackRoute): MediaSource

    fun playbackProgress(file: Node): RemotePlaybackProgress? = null

    fun savePlaybackProgress(file: Node, positionSeconds: Long, completed: Boolean): Boolean = false

    fun share(files: List<Node>, password: String, days: Int): String

    fun openShare(link: ShareLink, password: String = link.password): ShareListing

    fun shareList(share: ShareListing, directory: String): ShareListing

    fun saveShare(share: ShareListing, files: List<Node>, destination: String)

    fun recycleList(offset: Int = 0): RecyclePage = throw UnsupportedOperationException("暂不支持回收站")

    fun recycleRestore(entries: List<RecycleEntry>): Unit =
        throw UnsupportedOperationException("暂不支持还原")

    fun recycleDelete(entries: List<RecycleEntry>, password: String = ""): Unit =
        throw UnsupportedOperationException("暂不支持彻底删除")

    fun recycleClear(password: String = ""): Unit = throw UnsupportedOperationException("暂不支持清空")

    fun displayPath(path: String) = path

    fun uploadNode(parent: String, name: String, size: Long) =
        Node(0, childPath(parent, name), name, false, size)
}
