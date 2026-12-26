package dev.jianpan.core

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject

/** Cookie-session adapter. No credentials, borrowed application IDs or search services. */
class Pan115Api(
    val client: OkHttpClient,
    private val endpoints: Endpoints = Endpoints(),
    private val names: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
    private val pacing: RequestPacing = RequestPacing(),
    private val cloudCipher: () -> Cipher115 = { Cipher115(ByteArray(16)) },
) : CloudApi {
    class RequestPacing {
        private var last = 0L

        @Synchronized
        fun acquire() {
            val remaining = 350_000_000L - (System.nanoTime() - last)
            if (remaining > 0) Thread.sleep(remaining / 1_000_000, (remaining % 1_000_000).toInt())
            last = System.nanoTime()
        }
    }

    data class Endpoints(
        val web: String = "https://webapi.115.com",
        val pro: String = "https://proapi.115.com",
        val main: String = "https://115.com",
        val my: String = "https://my.115.com",
        val upload: String = "https://uplb.115.com",
        val offline: String = "https://clouddownload.115.com",
    )

    override fun withClient(client: OkHttpClient) =
        Pan115Api(client, endpoints, names, pacing, cloudCipher)

    override fun reset() {
        names.clear()
    }

    override fun displayPath(path: String) =
        if (path == "/") "/"
        else path.split('/').filter { it.isNotEmpty() }.joinToString("/", "/") { names[it] ?: it }

    override fun playbackProgress(file: Node): RemotePlaybackProgress? {
        if (!file.video || file.pickCode.isBlank()) return null
        val response =
            json(
                endpoints.web + "/files/history",
                mapOf("pick_code" to file.pickCode, "fetch" to "one", "category" to "1"),
            )
        if (response.opt("state")?.toString() !in listOf("true", "1"))
            throw IOException("115 未确认播放进度读取结果")
        val data = response.optJSONObject("data") ?: return null
        if (data.optString("file_id").let { it.isNotBlank() && it != file.remoteId }) return null
        val seconds = data.optString("time").toLongOrNull() ?: return null
        if (seconds !in 0..31_536_000L) return null
        // Refuse a response for a different file, even if the server returned success.
        if (data.optString("pick_code").let { it.isNotBlank() && it != file.pickCode }) return null
        val timestamp = data.optLong("update_time", data.optLong("add_time", 0))
        return RemotePlaybackProgress(
            seconds * 1000,
            timestamp.coerceIn(0, Long.MAX_VALUE / 1000) * 1000,
            data.optInt("watch_end", 0) == 1,
        )
    }

    override fun savePlaybackProgress(
        file: Node,
        positionSeconds: Long,
        completed: Boolean,
    ): Boolean {
        if (!file.video || file.pickCode.isBlank()) return false
        require(positionSeconds in 0..31_536_000L)
        val result =
            json(
                endpoints.web + "/files/history",
                form =
                    mapOf(
                        "pick_code" to file.pickCode,
                        "op" to "update",
                        "category" to "1",
                        "time" to positionSeconds.toString(),
                        "watch_end" to if (completed) "1" else "0",
                    ),
            )
        if (result.opt("state")?.toString() !in listOf("true", "1"))
            throw IOException("115 未确认播放进度已保存")
        return true
    }

    fun json(
        url: String,
        query: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        userAgent: String = UA,
    ): JSONObject {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        pacing.acquire()
        val u =
            url.toHttpUrl()
                .newBuilder()
                .apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
        val b = Request.Builder().url(u).header("User-Agent", userAgent).header("Referer", REFERER)
        form?.let {
            b.post(FormBody.Builder().apply { it.forEach { (k, v) -> add(k, v) } }.build())
        }
        return client.newCall(b.build()).execute().use { r ->
            if (r.code == 401) throw PanException(-6, "115 CK 已失效，请重新导入")
            if (!r.isSuccessful) throw IOException("115 返回 HTTP ${r.code}")
            val body = r.body ?: throw IOException("115 返回空响应")
            if (body.contentLength() > 16 * 1024 * 1024) throw IOException("115 响应过大")
            val raw = body.string().trim()
            if (!raw.startsWith('{')) throw IOException("115 返回登录或验证页面，请检查 CK")
            checked115(JSONObject(raw))
        }
    }

    override fun account(): Account {
        val info = uploadInfo()
        val id = info.optString("user_id")
        if (!id.matches(Regex("[0-9]+"))) throw PanException(-6, "无法确认 115 账号，请检查 CK")
        val profile = runCatching {
            json(endpoints.my + "/", mapOf("ct" to "ajax", "ac" to "nav")).optJSONObject("data")
        }
            .getOrNull()
        val user = profile?.optJSONObject("user_info") ?: profile ?: info
        val space = runCatching {
            json(endpoints.pro + "/android/user/space_info").optJSONObject("data")
        }
            .getOrNull()
        fun spaceSize(key: String) = space?.optJSONObject(key)?.optLong("size") ?: 0L
        return Account(
            user.optString("user_name").ifBlank {
                user.optString("uname").ifBlank { "115 用户 $id" }
            },
            user.optString("user_face").ifBlank { user.optString("face") },
            user.optInt("is_vip", info.optInt("is_vip")),
            spaceSize("all_use"),
            spaceSize("all_total"),
            "115:$id",
        )
    }

    override fun list(path: String) = listProgressive(path) {}

    override fun listProgressive(path: String, progress: (List<Node>) -> Unit) =
        paged(path, null, progress)

    override fun search(keyword: String, directory: String) = paged(cloudPath(directory), keyword, {})

    private fun paged(
        parent: String,
        keyword: String?,
        progress: (List<Node>) -> Unit,
        strict: Boolean = false,
    ): List<Node> {
        val result = linkedMapOf<String, Node>()
        var offset = 0
        repeat(5000) {
            val q =
                mutableMapOf(
                    "cid" to directoryId(parent),
                    "limit" to "200",
                    "offset" to "$offset",
                    "show_dir" to "1",
                    "o" to "file_name",
                    "asc" to "1",
                    "custom_order" to "1",
                )
            if (keyword != null) q["search_value"] = keyword
            val j = json(endpoints.web + if (keyword == null) "/files" else "/files/search", q)
            if (strict && (!j.has("cid") || j.optString("cid") != directoryId(parent)))
                throw IOException("无法核对整理目录，已停止操作")
            if (keyword == null && j.has("cid") && j.optString("cid") != directoryId(parent))
                throw IOException("115 返回了其他目录，已停止加载，请刷新")
            j.optJSONArray("path")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { p ->
                    val id = p.optString("cid").ifBlank { p.optString("file_id") }
                    val name = p.optString("name").ifBlank { p.optString("file_name") }
                    if (id.isNotBlank() && name.isNotBlank()) names[id] = name
                }
            }
            val data = j.optJSONArray("data") ?: throw IOException("115 未返回文件列表")
            var added = 0
            for (i in 0 until data.length()) {
                val raw = data.getJSONObject(i)
                val actualParent =
                    if (keyword == null) parent
                    else
                        raw.optString("parent_id")
                            .ifBlank { raw.optString(if (raw.has("fid")) "cid" else "pid") }
                            .let { id ->
                                when {
                                    id.isBlank() || id == directoryId(parent) -> parent
                                    id == "0" -> "/"
                                    else -> "/$id"
                                }
                            }
                val n = node(raw, actualParent)
                if (strict) {
                    if (n.remoteId.all { it == '0' }) throw IOException("文件标识无效，已停止整理")
                    val parentKey =
                        if (raw.has("parent_id")) "parent_id" else if (n.directory) "pid" else "cid"
                    if (raw.has(parentKey) && raw.optString(parentKey) != directoryId(parent))
                        throw IOException("文件所属目录不一致，已停止整理")
                    if (n.name.isBlank() || !n.directory && !raw.has("s") && !raw.has("file_size"))
                        throw IOException("文件资料不完整，已停止整理")
                }
                names[n.remoteId] = n.name
                if (result.put(n.remoteId, n) == null) added++
            }
            progress(result.values.toList())
            offset += data.length()
            val count = j.optInt("count", -1)
            if (data.length() > 0 && added == 0) throw IOException("115 返回重复分页，未把不完整目录写入缓存，请刷新")
            if (count >= 0 && offset >= count && result.size < count)
                throw IOException("115 分页有遗漏，未把不完整目录写入缓存，请刷新")
            if (count >= 0 && offset >= count || count < 0 && data.length() < 200)
                return result.values.toList()
            if (data.length() == 0 || added == 0) throw IOException("115 分页中断，未把不完整目录写入缓存，请刷新")
            if (keyword != null && offset >= 10000) throw IOException("搜索结果超过 10000 条，请缩小关键词范围")
        }
        throw IOException("目录过大，请进入子目录")
    }

    override fun mkdir(parent: String, name: String) {
        json(
            endpoints.web + "/files/add",
            form = mapOf("pid" to directoryId(parent), "cname" to validName(name)),
        )
    }

    fun cleanupList(path: String): List<Node> = paged(path, null, {}, strict = true)

    /** Only a confirmed new, empty directory is eligible for automatic cleanup. */
    fun createCleanupFolder(parent: String, name: String): OwnedCloudFolder {
        val before = cleanupList(parent)
        require(before.none { it.name == name }) { "任务子目录已存在，请重新提交" }
        val noReplay =
            withClient(
                client
                    .newBuilder()
                    .retryOnConnectionFailure(false)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
            )
        val result =
            noReplay.json(
                endpoints.web + "/files/add",
                form = mapOf("pid" to directoryId(parent), "cname" to validName(name)),
            )
        check(result.opt("state")?.toString() in listOf("true", "1")) { "115 未确认新建任务目录" }
        val id = result.optString("cid").ifBlank { result.optString("file_id") }
        require(
            id.matches(Regex("[0-9]+")) && id.any { it != '0' } && before.none { it.remoteId == id }
        ) {
            "未获得新目录标识，未提交离线任务"
        }
        val created =
            cleanupList(parent).singleOrNull {
                it.remoteId == id && it.directory && it.name == name
            } ?: throw IOException("任务子目录未确认创建，未提交离线任务")
        check(cleanupList(created.path).isEmpty()) { "任务子目录不是空目录，已停止提交" }
        names[id] = name
        return OwnedCloudFolder(created.path, name)
    }

    override fun renameBatch(names: Map<Node, String>) {
        require(names.isNotEmpty() && names.keys.all { it.provider == "115" && it.remoteId.matches(Regex("[0-9]+")) })
        val form = names.entries.associate { (file, name) -> "files_new_name[${file.remoteId}]" to validName(name) }
        require(form.size == names.size) { "包含重复的文件 ID" }
        json(endpoints.web + "/files/batch_rename", form = form)
        names.forEach { (file, name) -> this.names[file.remoteId] = name }
    }

    override fun manage(
        operation: String,
        files: List<Node>,
        destination: String,
        newName: String,
    ) {
        require(files.isNotEmpty() && files.all { it.provider == "115" }) { "文件来源不一致" }
        val ids = files.map { it.remoteId }
        when (operation) {
            "rename" -> {
                require(files.size == 1)
                renameBatch(mapOf(files.single() to newName))
            }
            "delete" -> {
                require(ids.all { it.matches(Regex("[0-9]+")) }) { "文件 ID 无效，请刷新后重试" }
                val form = ids.distinct().mapIndexed { i, id -> "fid[$i]" to id }.toMap()
                val deletionApi =
                    withClient(
                        client
                            .newBuilder()
                            .retryOnConnectionFailure(false)
                            .followRedirects(false)
                            .followSslRedirects(false)
                            .build()
                    )
                val result = deletionApi.json(endpoints.web + "/rb/delete", form = form)
                if (result.opt("state")?.toString() !in listOf("true", "1"))
                    throw IOException("115 未确认删除请求，请刷新目录核对")
                // A success envelope can acknowledge the request without removing every item.
                // Read the source directories again; never automatically repeat a delete.
                val roots = files.filterNot { item ->
                    files.any { it.directory && item.path.startsWith(it.path + "/") }
                }
                val remaining =
                    roots
                        .groupBy { parentPath(it.path) }
                        .values
                        .sumOf { group ->
                            val present =
                                list(parentPath(group.first().path)).map { it.remoteId }.toSet()
                            group.count { it.remoteId in present }
                        }
                if (remaining > 0) throw IOException("删除尚未完成：仍有 $remaining 个项目在原目录中，请刷新核对后重试")
            }
            "move",
            "copy" -> {
                val form = mutableMapOf("pid" to directoryId(destination))
                ids.forEachIndexed { i, id -> form["fid[$i]"] = id }
                json(endpoints.web + "/files/$operation", form = form)
            }
            else -> error("不支持此操作")
        }
    }

    override fun uploadNode(parent: String, name: String, size: Long) =
        Node(
            0,
            childPath(parent, validName(name)),
            name,
            false,
            size,
            provider = "115",
            remoteId = "",
        )

    private fun rawDownload(file: Node): MediaSource {
        require(file.provider == "115" && file.pickCode.isNotBlank()) { "未获得 115 文件提取码，请刷新目录" }
        val cipher = Cipher115()
        val payload = JSONObject().put("pickcode", file.pickCode)
        val uid =
            client.cookieJar
                .loadForRequest((endpoints.pro + "/").toHttpUrl())
                .firstOrNull { it.name == "UID" }
                ?.value
                ?.substringBefore('_')
                .orEmpty()
        if (uid.matches(Regex("[0-9]+"))) payload.put("user_id", uid)
        val j =
            json(
                endpoints.pro + "/app/chrome/downurl",
                query = mapOf("t" to "${System.currentTimeMillis() / 1000}"),
                form = mapOf("data" to cipher.encrypt(payload.toString())),
            )
        val data =
            if (j.opt("data") is String) JSONObject(cipher.decrypt(j.getString("data")))
            else j.optJSONObject("data") ?: throw IOException("115 未返回原文件地址")
        val entry =
            data.optJSONObject(file.remoteId)
                ?: data.takeIf { it.has("url") }
                ?: throw IOException("115 未返回指定文件的地址")
        val url =
            entry.optJSONObject("url")?.optString("url").orEmpty().ifBlank {
                entry.optString("url")
            }
        val safe = mediaUrl(url)
        val cookie =
            client.cookieJar.loadForRequest((endpoints.pro + "/").toHttpUrl()).joinToString("; ") {
                "${it.name}=${it.value}"
            }
        return MediaSource(
            safe,
            userAgent = UA,
            referer = REFERER,
            fixedUserAgent = true,
            cookie = cookie,
            cookieHost = safe.toHttpUrl().host,
        )
    }

    override fun downloadSource(file: Node) =
        OriginalAccess(client).prepare(rawDownload(file), file.size, false)

    override fun playbackSource(file: Node, route: PlaybackRoute): MediaSource =
        when (route) {
            PlaybackRoute.OPEN115_ORIGINAL -> rawDownload(file)
            PlaybackRoute.OPEN115_HLS -> {
                val j =
                    try {
                        json(endpoints.web + "/files/video", mapOf("pickcode" to file.pickCode))
                    } catch (e: PanException) {
                        throw e
                    } catch (e: IOException) {
                        JSONObject()
                    }
                val data = j.optJSONObject("data") ?: j
                val array = data.optJSONArray("video_url")
                var url = ""
                var best = -1
                if (array != null)
                    for (i in 0 until array.length()) {
                        val v = array.getJSONObject(i)
                        val def = v.optInt("definition")
                        // Avoid selecting 4K entitlement/upgrade clips in automatic fallback.
                        if (def in 1..4 && def > best) {
                            url = v.optString("url")
                            best = def
                        }
                    }
                if (url.isBlank())
                    url = data.optString("video_url").takeIf { it.startsWith("https://") }.orEmpty()
                if (url.isBlank()) {
                    require(file.pickCode.matches(Regex("[A-Za-z0-9]+"))) { "115 文件提取码无效" }
                    url = endpoints.main + "/api/video/m3u8/${file.pickCode}.m3u8?definition=4"
                }
                mediaUrl(url).let { safe ->
                    val cookie =
                        client.cookieJar
                            .loadForRequest((endpoints.web + "/").toHttpUrl())
                            .joinToString("; ") { "${it.name}=${it.value}" }
                    MediaSource(
                        safe,
                        "application/x-mpegURL",
                        UA,
                        REFERER,
                        true,
                        cookie,
                        safe.toHttpUrl().host,
                    )
                }
            }
            else -> throw IOException("此线路不适用于 115")
        }

    override fun share(files: List<Node>, password: String, days: Int): String {
        require(files.isNotEmpty())
        val j =
            json(
                endpoints.web + "/share/send",
                form = mapOf("file_ids" to files.joinToString(",") { it.remoteId }),
            )
        val d = j.optJSONObject("data") ?: j
        val code = d.optString("share_code")
        if (code.isBlank()) throw IOException("115 未确认分享创建成功")
        if (password.isNotBlank() || days > 0)
            json(
                endpoints.web + "/share/updateshare",
                form =
                    mapOf(
                        "share_code" to code,
                        "receive_code" to password,
                        "share_duration" to if (days == 0) "-1" else "$days",
                    ),
            )
        return "https://115.com/s/$code?password=${password.ifBlank { d.optString("receive_code") }}"
    }

    override fun openShare(link: ShareLink, password: String): ShareListing =
        Share115Api(client, endpoints, pacing).open(link, password)

    override fun shareList(share: ShareListing, directory: String): ShareListing =
        Share115Api(client, endpoints, pacing).list(share, directory)

    override fun saveShare(share: ShareListing, files: List<Node>, destination: String) =
        Share115Api(client, endpoints, pacing).save(share, files, destination)

    fun addMagnet(text: String, destination: String) {
        addCloudDownload(MagnetLink.parse(text), destination)
    }

    fun addCloudDownload(text: String, destination: String) {
        val link = CloudDownloadLink.parse(text)
        val folder = directoryId(destination)
        val result =
            cloudRequest(
                "add_task_url",
                mapOf(
                    "url" to link.url,
                    "wp_path_id" to folder,
                ),
            )
        val data = result.optJSONObject("data")
        if (
            result.opt("state")?.toString() !in listOf("true", "1") &&
                data?.opt("state")?.toString() !in listOf("true", "1") &&
                result.optString("info_hash").isBlank() &&
                data?.optString("info_hash").isNullOrBlank()
        )
            throw CloudDownloadException("115 未明确确认接收云下载任务；请先刷新任务核对，避免重复提交")
    }

    fun addSelectedMagnet(text: String, destination: String, indices: List<Int>) {
        require(
            indices.isNotEmpty() &&
                indices.size <= 20000 &&
                indices.distinct().size == indices.size &&
                indices.all { it in 0 until 20000 }
        ) {
            "没有有效的待下载文件"
        }
        val result =
            cloudRequest(
                "add_task_bt",
                mapOf(
                    "info_hash" to magnetInfoHash(text),
                    "wanted" to indices.sorted().joinToString(","),
                    "wp_path_id" to directoryId(destination),
                ),
            )
        val data = result.optJSONObject("data")
        if (
            result.opt("state")?.toString() !in listOf("true", "1") &&
                data?.opt("state")?.toString() !in listOf("true", "1")
        )
            throw CloudDownloadException("115 未明确确认选文件任务；请先刷新任务核对，避免重复提交")
    }

    /** SSP is an RSA-wrapped app protocol. Never send a plain web form to this endpoint. */
    private fun cloudRequest(action: String, arguments: Map<String, String>): JSONObject {
        val submitting = action in setOf("add_task_url", "add_task_bt")
        val operation = if (submitting) "提交云下载" else "读取云下载任务"
        val uncertain = if (submitting) "；任务结果未确认，请先刷新任务核对，避免重复提交" else ""
        val payload = JSONObject(arguments + mapOf("ac" to action, "app_ver" to CLOUD_VERSION))
        val cipher = cloudCipher()
        val form = FormBody.Builder().add("data", cipher.encrypt(payload.toString())).build()
        val body =
            object : RequestBody() {
                override fun contentType() = form.contentType()

                override fun contentLength() = form.contentLength()

                override fun isOneShot() = true

                override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
            }
        val request =
            Request.Builder()
                .url(endpoints.offline.trimEnd('/') + "/lixianssp/")
                .header("User-Agent", CLOUD_UA)
                .header("Referer", REFERER)
                .post(body)
                .build()
        // A task-creating POST must not be silently repeated after a lost response or redirect.
        val transport =
            client
                .newBuilder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .callTimeout(30, TimeUnit.SECONDS)
                .build()
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        pacing.acquire()
        try {
            return transport.newCall(request).execute().use { response ->
                if (response.code in 300..399)
                    throw CloudDownloadException(
                        "${operation}被重定向到其他页面；请在 115 官方端确认云下载登录和验证状态$uncertain"
                    )
                if (response.code in setOf(401, 403))
                    throw CloudDownloadException(
                        "115 拒绝${operation}（HTTP ${response.code}）；播放可用不代表云下载鉴权已通过，请在官方端确认后按需更新该账号 CK"
                    )
                if (!response.isSuccessful)
                    throw CloudDownloadException("${operation}返回 HTTP ${response.code}$uncertain")
                val source =
                    response.body?.source()
                        ?: throw CloudDownloadException("${operation}返回空响应$uncertain")
                if (source.request(2 * 1024 * 1024L + 1))
                    throw CloudDownloadException("${operation}响应过大$uncertain")
                val raw = source.readUtf8().trim().trimStart('\uFEFF')
                if (!raw.startsWith('{'))
                    throw CloudDownloadException(
                        "115 云下载返回登录或验证页面；播放会话可能仍有效，请在官方端确认云下载状态$uncertain"
                    )
                val result =
                    try {
                        JSONObject(raw)
                    } catch (_: Exception) {
                        throw CloudDownloadException("${operation}响应格式无效$uncertain")
                    }
                checkCloudResult(result)
                val data = result.opt("data")
                if (data is String && data.isNotBlank()) {
                    val decoded =
                        try {
                            JSONObject(cipher.decrypt(data))
                        } catch (_: Exception) {
                            throw CloudDownloadException("${operation}返回无法解析的加密数据$uncertain")
                        }
                    checkCloudResult(decoded)
                    result.put("data", decoded)
                } else if (data is JSONObject) checkCloudResult(data)
                result
            }
        } catch (e: CloudDownloadException) {
            throw e
        } catch (e: InterruptedIOException) {
            throw CloudDownloadException("${operation}超时或连接中断$uncertain", e)
        } catch (e: IOException) {
            throw CloudDownloadException("${operation}网络连接失败$uncertain", e)
        }
    }

    private fun checkCloudResult(result: JSONObject) {
        try {
            checked115(result)
        } catch (e: PanException) {
            throw CloudDownloadException(
                if (e.code == 911) "115 要求云下载安全验证，请先在官方端完成验证，再重试；不会退出当前播放账号"
                else "115 云下载会话未通过验证；播放会话可能仍有效，请在官方端确认云下载状态后按需更新该账号 CK",
                e,
            )
        } catch (e: IOException) {
            throw CloudDownloadException("云下载未成功：${e.message}", e)
        }
    }

    fun cloudTasksPage(page: Int = 1): CloudTaskPage115 {
        require(page >= 1) { "离线任务页码无效" }
        val response = cloudRequest("task_lists", mapOf("page" to "$page", "page_size" to "30"))
        val j = response.optJSONObject("data") ?: response
        val a =
            j.optJSONArray("tasks")
                ?: j.optJSONObject("data")?.optJSONArray("tasks")
                ?: throw IOException("115 未返回云下载任务")
        val tasks =
            (0 until a.length()).map { i ->
                val t = a.getJSONObject(i)
                CloudTask115(
                    t.optString("info_hash"),
                    t.optString("name"),
                    t.optInt("status"),
                    t.optDouble("percentDone"),
                    t.optLong("size"),
                    t.optString("file_id"),
                    t.optString("wp_path_id"),
                )
            }
        val more = page < j.optInt("page_count", 1)
        if (tasks.isEmpty() && more) throw IOException("离线任务分页数据不完整，请刷新")
        return CloudTaskPage115(tasks, if (more) page + 1 else null)
    }

    /** Submission deduplication and cleanup still need a complete, fresh task list. */
    fun cloudTasks(): List<CloudTask115> {
        val all = mutableListOf<CloudTask115>()
        for (page in 1..100) {
            val result = cloudTasksPage(page)
            all.addAll(result.tasks)
            if (result.nextPage == null) return all
        }
        throw IOException("云下载任务过多，请在官方端清理历史任务")
    }

    fun uploadInfo(): JSONObject {
        val info = json(endpoints.web + "/files/uploadinfo")
        val data = info.optJSONObject("data") ?: return info
        for (field in listOf("user_id", "userkey", "upload_allowed", "upload_allowed_msg", "size_limit")) {
            if ((info.isNull(field) || info.optString(field).isBlank()) && !data.isNull(field)) {
                info.put(field, data.get(field))
            }
        }
        return info
    }

    internal fun uploadKey(): String {
        val response = json(endpoints.pro + "/android/2.0/user/upload_key", userAgent = CLOUD_UA)
        return (response.optJSONObject("data") ?: response).optString("userkey")
    }

    override fun recycleList(offset: Int): RecyclePage {
        require(offset >= 0)
        val j =
            json(
                endpoints.web + "/rb",
                mapOf(
                    "aid" to "7",
                    "cid" to "0",
                    "offset" to "$offset",
                    "limit" to "100",
                    "o" to "dtime",
                    "asc" to "0",
                ),
            )
        val list = j.optJSONArray("data") ?: throw IOException("115 未返回回收站列表")
        val entries =
            (0 until list.length()).map { index ->
                val item = list.getJSONObject(index)
                val id = item.optString("id")
                if (!id.matches(Regex("[0-9]+"))) throw IOException("115 返回无效回收站标识")
                RecycleEntry(
                    id,
                    item.optString("file_name"),
                    item.optInt("type") == 2,
                    item.optLong("file_size"),
                    item.optLong("dtime"),
                    item.optString("parent_name"),
                )
            }
        val next = offset + entries.size
        val more = if (j.has("count")) next < j.optInt("count") else entries.size == 100
        if (more && entries.isEmpty()) throw IOException("回收站分页数据不完整，请刷新")
        return RecyclePage(entries, if (more) next else null)
    }

    override fun recycleRestore(entries: List<RecycleEntry>) = recycleManage("revert", entries, "")

    override fun recycleDelete(entries: List<RecycleEntry>, password: String) =
        recycleManage("clean", entries, password)

    override fun recycleClear(password: String) = recycleManage("clean", null, password)

    private fun recycleManage(operation: String, entries: List<RecycleEntry>?, password: String) {
        val form =
            entries
                ?.let(::recycleIds)
                ?.mapIndexed { index, id -> "rid[$index]" to id }
                ?.toMap()
                .orEmpty()
                .toMutableMap()
        if (operation == "clean") {
            require(password.matches(Regex("[0-9]{6}"))) { "请输入 6 位 115 安全密钥" }
            form["password"] = password
        }
        val result = json(endpoints.web + "/rb/$operation", form = form)
        if (result.opt("state")?.toString() !in listOf("true", "1"))
            throw IOException("115 未确认回收站操作结果，请刷新检查")
    }

    fun uploadOrigin() = endpoints.upload

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/83.0.4103.61 Safari/537.36 115Browser/23.9.3.6"
        const val CLOUD_VERSION = "36.2.28"
        const val CLOUD_UA =
            "Mozilla/5.0 115disk/$CLOUD_VERSION 115Browser/$CLOUD_VERSION 115wangpan_android/$CLOUD_VERSION"
        const val REFERER = "https://115.com/"

        fun directoryId(path: String): String =
            if (path == "/") "0"
            else
                cloudPath(path).substringAfterLast('/').also {
                    require(it.matches(Regex("[0-9]+"))) { "请选择 115 目录，或输入数字目录 ID" }
                }

        fun checked115(j: JSONObject): JSONObject {
            val code = j.optInt("errno", j.optInt("errNo", j.optInt("code", j.optInt("errcode"))))
            val failed = j.has("state") && j.opt("state")?.toString() in listOf("false", "0")
            if (code != 0 || failed) {
                val message =
                    j.optString("message").ifBlank {
                        j.optString("error").ifBlank {
                            j.optString("error_msg").ifBlank { j.optString("msg", "请求未成功") }
                        }
                    }
                if (code in setOf(99, 911, 40101004, 40140116) || message.contains("登录"))
                    throw PanException(
                        if (code == 911) 911 else -6,
                        if (code == 911) "115 要求安全验证，请先在官方端完成验证" else "115 CK 已失效，请重新导入",
                    )
                throw IOException("115：$message（$code）")
            }
            return j
        }

        fun node(j: JSONObject, parent: String): Node {
            val dir =
                if (j.has("file_category")) j.optInt("file_category") == 0
                else !j.has("fid") && !j.has("file_id")
            val id = j.optString(if (dir) "cid" else "fid").ifBlank { j.optString("file_id") }
            require(id.matches(Regex("[0-9]+"))) { "115 返回无效文件 ID" }
            val name =
                j.optString("n").ifBlank { j.optString("fn").ifBlank { j.optString("file_name") } }
            val thumbnail =
                j.optString("thumb")
                    .ifBlank { j.optString("thumb_url") }
                    .takeIf { it.startsWith("https://") }
                    .orEmpty()
            return Node(
                id.toLongOrNull() ?: 0,
                childPath(parent, id),
                name,
                dir,
                j.optLong("s", j.optLong("file_size")),
                j.optLong("te", j.optLong("user_utime", j.optLong("t"))),
                thumbnail = thumbnail,
                provider = "115",
                remoteId = id,
                pickCode = j.optString("pc").ifBlank { j.optString("pick_code") },
                sha1 = j.optString("sha").ifBlank { j.optString("sha1") },
            )
        }

        fun mediaUrl(value: String): String {
            val raw = value.toHttpUrl()
            val url =
                if (!raw.isHttps && raw.scheme == "http" && raw.port == 80)
                    raw.newBuilder().scheme("https").port(443).build()
                else raw
            require(url.isHttps && url.username.isBlank() && url.password.isBlank()) {
                "115 未提供安全的 HTTPS 媒体地址"
            }
            require(
                listOf(
                        "115.com",
                        "115cdn.com",
                        "115cdn.net",
                        "115vod.com",
                        "115-vod.com",
                        "115rc.com",
                        "aliyuncs.com",
                    )
                    .any { url.host == it || url.host.endsWith(".$it") }
            ) {
                "115 返回未知媒体域名"
            }
            return url.toString()
        }
    }
}

class CloudDownloadException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

data class CloudTaskPage115(val tasks: List<CloudTask115>, val nextPage: Int?)

data class CloudTask115(
    val hash: String,
    val name: String,
    val status: Int,
    val percent: Double,
    val size: Long,
    val fileId: String = "",
    val directoryId: String = "",
) {
    val progressPercent: Double
        get() =
            if (status == 2) 100.0
            else if (percent.isFinite()) percent.coerceIn(0.0, 100.0) else 0.0

    val statusLabel: String
        get() =
            when (status) {
                -1 -> "失败"
                0 -> "等待分配"
                1 -> "下载中"
                2 -> "已完成"
                else -> "状态 $status"
            }
}

object MagnetLink {
    private val bareHash = Regex("(?:[a-fA-F0-9]{40}|[a-zA-Z2-7]{32})")
    private val inText = Regex("magnet:\\?[^\\s<>\"'，。；）]+", RegexOption.IGNORE_CASE)

    fun looksLikeMagnet(text: String) =
        text.contains("magnet:?", true) || bareHash.matches(text.trim())

    fun fromText(text: String): String {
        val value = text.trim()
        require(value.length <= 32768) { "传入的链接文字过长" }
        if (bareHash.matches(value)) return parse("magnet:?xt=urn:btih:$value")
        val links = inText.findAll(value).map { it.value }.distinct().toList()
        require(links.size == 1) { if (links.isEmpty()) "未找到有效磁力链接或 BTIH 哈希" else "请一次导入一条磁力链接" }
        return parse(links.single())
    }

    fun hash(link: String): String =
        parse(link)
            .substringAfter('?')
            .split('&')
            .mapNotNull { part ->
                val p = part.split('=', limit = 2)
                if (p.size == 2 && p[0].equals("xt", true))
                    java.net.URLDecoder.decode(p[1], "UTF-8")
                else null
            }
            .first {
                Regex("urn:btih:(?:[a-fA-F0-9]{40}|[a-zA-Z2-7]{32})", RegexOption.IGNORE_CASE)
                    .matches(it)
            }
            .substringAfterLast(':')
            .lowercase(java.util.Locale.ROOT)

    fun parse(text: String): String {
        val link = text.trim()
        require(
            link.length <= 16384 &&
                !link.any { it == '\n' || it == '\r' } &&
                link.startsWith("magnet:?", true)
        ) {
            "请粘贴单条完整 magnet 磁力链接"
        }
        val parts = link.substringAfter('?').split('&')
        val xt = parts.mapNotNull { part ->
            val p = part.split('=', limit = 2)
            if (p.size == 2 && p[0].equals("xt", true)) java.net.URLDecoder.decode(p[1], "UTF-8")
            else null
        }
        require(
            xt.any {
                Regex("urn:btih:(?:[a-fA-F0-9]{40}|[a-zA-Z2-7]{32})", RegexOption.IGNORE_CASE)
                    .matches(it)
            }
        ) {
            "磁力链接缺少有效的 BTIH 哈希"
        }
        return link
    }
}
