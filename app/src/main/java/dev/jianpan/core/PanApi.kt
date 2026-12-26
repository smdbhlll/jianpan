package dev.jianpan.core

import java.io.IOException
import java.util.Base64
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/** Web API adapter. Every response is checked; an HTTP 200 HTML login page is never success. */
class PanApi(
    val client: OkHttpClient,
    private val origin: String = "https://pan.baidu.com",
    private val pcsOrigin: String = "https://d.pcs.baidu.com",
) : CloudApi {
    @Volatile private var token = ""

    override fun withClient(client: OkHttpClient) = PanApi(client, origin, pcsOrigin)

    override fun reset() {
        token = ""
    }

    fun url(path: String, params: Map<String, String> = emptyMap()): String {
        val b = (origin.trimEnd('/') + path).toHttpUrl().newBuilder()
        mapOf("web" to "1", "clienttype" to "0", "channel" to "chunlei", "app_id" to "250528")
            .plus(params)
            .forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build().toString()
    }

    fun json(
        path: String,
        params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        referer: String = "https://pan.baidu.com/disk/main",
    ): JSONObject {
        val b =
            Request.Builder()
                .url(url(path, params))
                .header("User-Agent", WEB_UA)
                .header("Referer", referer)
        if (form != null)
            b.post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
        return requestJson(b.build())
    }

    fun requestJson(request: Request): JSONObject = client.newCall(request).execute().use(::readJson)

    private fun readJson(response: Response): JSONObject {
        if (!response.isSuccessful) throw HttpAccessException(response.code, "服务返回 HTTP ${response.code}")
        val raw = response.body?.string().orEmpty()
        if (!raw.trimStart().startsWith('{')) throw IOException("百度未返回接口数据，可能需要在登录页完成安全验证")
        return checked(JSONObject(raw))
    }

    private fun template(fields: List<String>) =
        json("/api/gettemplatevariable", mapOf("fields" to JSONArray(fields).toString()))
            .optJSONObject("result") ?: throw IOException("无法获取账号信息")

    fun token(): String {
        if (token.isBlank()) token = template(listOf("bdstoken")).optString("bdstoken")
        if (token.isBlank()) throw PanException(-6, "无法获取登录令牌，请重新登录")
        return token
    }

    override fun account(): Account {
        val t = template(listOf("bdstoken", "username", "photo", "vip_type", "uk"))
        token = t.optString("bdstoken")
        if (token.isBlank()) throw PanException(-6, "登录未完成，请在百度页面完成验证")
        val quota = json("/api/quota", mapOf("checkfree" to "1", "checkexpire" to "1"))
        return Account(
            t.optString("username").ifBlank { "百度网盘用户" },
            t.optString("photo"),
            t.optInt("vip_type"),
            quota.optLong("used"),
            quota.optLong("total"),
            t.optString("uk"),
        )
    }

    override fun list(path: String): List<Node> = paged { page ->
        json(
            "/api/list",
            mapOf(
                "dir" to cloudPath(path),
                "order" to "name",
                "desc" to "0",
                "num" to "1000",
                "page" to "$page",
                "showempty" to "0",
            ),
        )
    }

    override fun listProgressive(path: String, progress: (List<Node>) -> Unit): List<Node> =
        paged(200, progress) { page ->
            json(
                "/api/list",
                mapOf(
                    "dir" to cloudPath(path),
                    "order" to "name",
                    "desc" to "0",
                    "num" to "200",
                    "page" to "$page",
                    "showempty" to "0",
                ),
            )
        }

    override fun search(keyword: String, directory: String): List<Node> = paged { page ->
        json(
            "/api/search",
            mapOf(
                "key" to keyword,
                "dir" to cloudPath(directory),
                "recursion" to "1",
                "num" to "1000",
                "page" to "$page",
            ),
        )
    }

    private fun paged(
        pageSize: Int = 1000,
        progress: (List<Node>) -> Unit = {},
        parse: (JSONObject) -> List<Node> = { nodes(it) },
        fetch: (Int) -> JSONObject,
    ): List<Node> {
        val all = linkedMapOf<String, Node>()
        for (page in 1..1000) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val j = fetch(page)
            val batch = parse(j)
            var added = 0
            batch.forEach { if (all.put(it.path, it) == null) added++ }
            progress(all.values.toList())
            if (batch.size < pageSize || j.has("has_more") && j.optInt("has_more") == 0)
                return all.values.toList()
            if (added == 0) throw IOException("百度接口未返回下一页，为避免遗漏已中止，请重试")
        }
        throw IOException("目录过大，请进入子目录操作")
    }

    override fun mkdir(parent: String, name: String) {
        json(
            "/api/create",
            mapOf("a" to "commit", "bdstoken" to token()),
            mapOf(
                "path" to childPath(parent, name),
                "isdir" to "1",
                "block_list" to "[]",
                "rtype" to "0",
            ),
        )
    }

    override fun manage(
        operation: String,
        files: List<Node>,
        destination: String,
        newName: String,
    ) {
        require(operation in setOf("rename", "delete", "copy", "move") && files.isNotEmpty())
        if (operation == "rename") return renameBatch(files.associateWith { newName })
        val a = JSONArray()
        files.forEach { f ->
            when (operation) {
                "delete" -> a.put(f.path)
                else -> {
                    val dest = cloudPath(destination)
                    require(
                        !f.directory ||
                            dest != f.path && !dest.startsWith(f.path.trimEnd('/') + "/")
                    ) {
                        "不能将文件夹放入自身或其子目录"
                    }
                    a.put(
                        JSONObject()
                            .put("path", f.path)
                            .put("dest", dest)
                            .put("newname", f.name)
                            .put("ondup", "fail")
                    )
                }
            }
        }
        submitManagement(operation, a)
    }

    override fun renameBatch(names: Map<Node, String>) {
        require(names.isNotEmpty() && names.keys.all { it.provider == "baidu" })
        val entries = JSONArray()
        names.forEach { (file, name) ->
            entries.put(JSONObject().put("path", file.path).put("newname", validName(name)))
        }
        submitManagement("rename", entries)
    }

    private fun submitManagement(operation: String, entries: JSONArray) {
        val r =
            json(
                "/api/filemanager",
                mapOf("opera" to operation, "async" to "2", "bdstoken" to token()),
                mapOf("filelist" to entries.toString(), "ondup" to "fail"),
            )
        checkItems(r)
        val id = r.optString("taskid")
        if (id.isNotBlank()) waitTask(id)
    }

    private fun checkItems(j: JSONObject) {
        val info = j.optJSONArray("info") ?: return
        for (i in 0 until info.length()) info.optJSONObject(i)?.let { checked(it) }
    }

    override fun recycleList(offset: Int): RecyclePage {
        require(offset >= 0 && offset % 100 == 0)
        val j =
            json(
                "/api/recycle/list",
                mapOf(
                    "page" to "${offset / 100 + 1}",
                    "num" to "100",
                    "dir" to "/",
                    "order" to "time",
                    "desc" to "1",
                    "bdstoken" to token(),
                ),
            )
        val list = j.optJSONArray("list") ?: throw IOException("百度未返回回收站列表")
        val entries =
            (0 until list.length()).map { index ->
                val item = list.getJSONObject(index)
                val id = item.optString("fs_id")
                if (!id.matches(Regex("[0-9]+"))) throw IOException("百度返回无效回收站标识")
                RecycleEntry(
                    id,
                    item.optString("server_filename"),
                    item.optInt("isdir") == 1,
                    item.optLong("size"),
                    item.optLong("delete_time", item.optLong("dtime")),
                    item.optString("path"),
                )
            }
        val more = if (j.has("has_more")) j.optInt("has_more") == 1 else list.length() == 100
        if (more && entries.isEmpty()) throw IOException("回收站分页数据不完整，请刷新")
        return RecyclePage(entries, if (more) offset + 100 else null)
    }

    override fun recycleRestore(entries: List<RecycleEntry>) = recycleManage("restore", entries)

    override fun recycleDelete(entries: List<RecycleEntry>, password: String) =
        recycleManage("delete", entries)

    override fun recycleClear(password: String) = recycleManage("clear", null)

    private fun recycleManage(operation: String, entries: List<RecycleEntry>?) {
        val ids = entries?.let(::recycleIds)
        val j =
            json(
                "/api/recycle/$operation",
                mapOf("bdstoken" to token(), "async" to "2"),
                if (ids == null) emptyMap() else mapOf("fidlist" to JSONArray(ids).toString()),
            )
        if (!j.has("errno") && !j.has("error_code")) throw IOException("百度未确认回收站操作结果，请刷新检查")
        checkItems(j)
        j.optString("taskid").takeIf { it.isNotBlank() }?.let(::waitTask)
    }

    fun waitTask(id: String) {
        for (i in 0 until 60) {
            val j = json("/api/taskquery", mapOf("taskid" to id, "bdstoken" to token()))
            checkItems(j)
            when (j.optString("status")) {
                "success" -> return
                "failed",
                "fail" -> throw IOException("百度后台任务失败，请刷新检查结果")
            }
            Thread.sleep(1000)
        }
        throw IOException("百度后台任务尚未确认完成，请刷新检查，避免重复操作")
    }

    override fun share(files: List<Node>, password: String, days: Int): String {
        require(password.matches(Regex("[A-Za-z0-9]{4}"))) { "提取码需为 4 位字母或数字" }
        val j =
            json(
                "/share/set",
                mapOf("bdstoken" to token()),
                mapOf(
                    "fid_list" to JSONArray(files.map { it.id }).toString(),
                    "schannel" to "4",
                    "channel_list" to "[]",
                    "period" to "$days",
                    "pwd" to password,
                ),
            )
        val link = j.optString("link")
        check(
            link.startsWith("https://pan.baidu.com/") || link.startsWith("http://pan.baidu.com/")
        ) {
            "百度未返回分享地址"
        }
        return "${link.replace("http://","https://")}?pwd=$password\n提取码：$password"
    }

    override fun downloadSource(file: Node): MediaSource =
        OriginalAccess(client).resolve(this, file)

    fun transferSource(file: Node): MediaSource =
        OriginalAccess(client).resolve(this, file, forTransfer = true)

    private fun signedDownload(file: Node): MediaSource {
        val t = template(listOf("bdstoken", "sign1", "sign3", "timestamp"))
        val j =
            json(
                "/api/download",
                mapOf(
                    "bdstoken" to t.optString("bdstoken").ifBlank { token() },
                    "sign" to webSign(t.getString("sign3"), t.getString("sign1")),
                    "timestamp" to t.optString("timestamp"),
                    "fidlist" to JSONArray(listOf(file.id)).toString(),
                    "type" to "dlink",
                ),
            )
        val dlinks = j.optJSONArray("dlink") ?: throw IOException("百度未返回原画地址")
        val link = dlinks.optJSONObject(0)?.optString("dlink").orEmpty()
        if (link.isBlank()) throw IOException("百度未返回原画地址")
        return MediaSource(secureUrl(link), userAgent = "pan.baidu.com")
    }

    override fun playbackSource(file: Node, route: PlaybackRoute): MediaSource =
        when (route) {
            PlaybackRoute.ORIGINAL -> {
                val j =
                    json(
                        "/api/filemetas",
                        mapOf(
                            "target" to JSONArray(listOf(file.path)).toString(),
                            "dlink" to "1",
                            "web" to "5",
                            "origin" to "dlna",
                        ),
                    )
                val info =
                    j.optJSONArray("info")?.optJSONObject(0) ?: throw IOException("没有可用的原画地址")
                checked(info)
                val link = info.optString("dlink")
                if (link.isBlank()) throw IOException("没有可用的原画地址")
                MediaSource(secureUrl(link), userAgent = "netdisk")
            }
            PlaybackRoute.VIDEO -> {
                val j =
                    json(
                        "/api/mediainfo",
                        mapOf(
                            "type" to "VideoURL",
                            "path" to file.path,
                            "fs_id" to file.id.toString(),
                            "clienttype" to "1",
                            "nom3u8" to "1",
                            "dlink" to "1",
                            "media" to "1",
                            "origin" to "dlna",
                        ),
                    )
                val info = j.optJSONObject("info") ?: throw IOException("没有可用的视频地址")
                checked(info)
                val link = info.optString("dlink")
                if (link.isBlank()) throw IOException("没有可用的视频地址")
                MediaSource(secureUrl(link), userAgent = "netdisk")
            }
            PlaybackRoute.WEB_DOWNLOAD -> signedDownload(file)
            PlaybackRoute.PCS_ORIGINAL -> locateOriginal(file)
            PlaybackRoute.WEB_HLS ->
                MediaSource(
                    url(
                        "/api/streaming",
                        mapOf(
                            "path" to file.path,
                            "type" to "M3U8_AUTO_480",
                            "bdstoken" to token(),
                            "isplayer" to "1",
                        ),
                    ),
                    "application/x-mpegURL",
                    DESKTOP_UA,
                )
            PlaybackRoute.OPEN115_ORIGINAL,
            PlaybackRoute.OPEN115_HLS -> throw IOException("此线路不适用于百度网盘")
            PlaybackRoute.PCS_HLS ->
                MediaSource(
                    "https://pcs.baidu.com/rest/2.0/pcs/file"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("method", "streaming")
                        .addQueryParameter("path", file.path)
                        .addQueryParameter("type", "M3U8_AUTO_480")
                        .addQueryParameter("app_id", "250528")
                        .build()
                        .toString(),
                    "application/x-mpegURL",
                    NETDISK_UA,
                )
        }

    private fun locateOriginal(file: Node): MediaSource {
        fun request(version: String, extra: Map<String, String> = emptyMap()): JSONObject {
            val u = (pcsOrigin.trimEnd('/') + "/rest/2.0/pcs/file").toHttpUrl().newBuilder()
            (mapOf(
                    "method" to "locatedownload",
                    "app_id" to "250528",
                    "path" to file.path,
                    "ver" to version,
                    "clienttype" to "17",
                ) + extra)
                .forEach { (k, v) -> u.addQueryParameter(k, v) }
            return requestJson(
                Request.Builder()
                    .url(u.build())
                    .header("User-Agent", CLIENT_UA)
                    .header("Referer", MEDIA_REFERER)
                    .post(FormBody.Builder().build())
                    .build()
            )
        }
        fun extract(result: JSONObject): String {
            val urls = result.optJSONArray("urls")
            val link =
                urls?.let {
                    (0 until it.length())
                        .mapNotNull { i ->
                            it.optJSONObject(i)
                                ?.takeIf { j -> j.optInt("encrypt") == 0 }
                                ?.optString("url")
                        }
                        .firstOrNull { it.isNotBlank() }
                }
                    ?: result.optJSONArray("server")?.optString(0)?.let { server ->
                        val path = result.optString("path")
                        if (path.isBlank() || server.isBlank()) null
                        else
                            (if (server.startsWith("http")) server else "https://$server").trimEnd(
                                '/'
                            ) + "/" + path.trimStart('/')
                    }
            if (link.isNullOrBlank()) throw IOException("百度未返回 PCS 原文件地址")
            return secureUrl(link)
        }
        val link =
            try {
                extract(request("2.0"))
            } catch (e: IOException) {
                signedLocate(::request, ::extract)
            } catch (e: PanException) {
                signedLocate(::request, ::extract)
            }
        return MediaSource(link, userAgent = CLIENT_UA)
    }

    private fun signedLocate(
        request: (String, Map<String, String>) -> JSONObject,
        extract: (JSONObject) -> String,
    ): String {
        val cookieUrl = "https://pan.baidu.com/".toHttpUrl()
        val bduss =
            client.cookieJar.loadForRequest(cookieUrl).firstOrNull { it.name == "BDUSS" }?.value
                ?: throw IOException("无法读取原文件会话，请重新登录")
        val user =
            requestJson(
                Request.Builder()
                    .url("https://tieba.baidu.com/f/user/json_userinfo")
                    .header("User-Agent", DESKTOP_UA)
                    .build()
            )
        val data = user.optJSONObject("data")
        val uid = data?.optString("user_id").orEmpty().ifBlank { data?.optString("id").orEmpty() }
        if (!uid.matches(Regex("[0-9]+")) || uid == "0")
            throw IOException("原文件寻址需要有效的百度账号身份；请重新登录后重试")
        return extract(
            request("4.0", PcsSignature.parameters(bduss, uid, System.currentTimeMillis() / 1000))
        )
    }

    override fun openShare(link: ShareLink, password: String): ShareListing {
        val request = Request.Builder().url(link.url).header("User-Agent", WEB_UA).build()
        val (pageUrl, html) = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("分享页返回 HTTP ${response.code}")
            response.request.url to response.body?.string().orEmpty()
        }
        if (html.contains("platform-non-found") || html.contains("error-404"))
            throw IOException("分享已失效或不存在")
        val info = extractShareData(html) ?: throw IOException("未读到百度分享信息，可在官方页面检查链接或完成验证")
        val id = info.optString("shareid").ifBlank { info.optString("share_id") }
        val owner = info.optString("share_uk").ifBlank { info.optString("uk") }
        require(id.isNotBlank() && owner.isNotBlank()) { "未获得分享标识，请使用官方页面" }
        if (password.isNotBlank()) {
            val params = mutableMapOf("shareid" to id, "uk" to owner)
            if (link.shortId.isNotEmpty()) params["surl"] = link.shortId.removePrefix("1")
            val form = FormBody.Builder().add("pwd", password).add("vcode", "").add("vcode_str", "")
                .add("bdstoken", info.optString("bdstoken")).build()
            val verify = Request.Builder().url(url("/share/verify", params)).post(form)
                .header("User-Agent", WEB_UA).header("Origin", origin.trimEnd('/'))
                .header("Referer", pageUrl.toString()).build()
            client.newCall(verify).execute().use { response ->
                val result = readJson(response)
                val endpoint = response.request.url
                if (Cookie.parseAll(endpoint, response.headers).none { it.name == "BDCLND" }) {
                    val ticket = result.optString("randsk").takeIf { it.isNotBlank() && it != "null" }
                        ?: throw IOException("百度未返回分享访问凭据，请在官方页面验证")
                    val cookie = Cookie.Builder().name("BDCLND").value(ticket).hostOnlyDomain(endpoint.host)
                        .secure().httpOnly().path("/").build()
                    client.cookieJar.saveFromResponse(endpoint, listOf(cookie))
                }
            }
        }
        return shareList(ShareListing(link.copy(password = password), id, owner, emptyList()), "/")
    }

    override fun shareList(share: ShareListing, directory: String): ShareListing {
        val list = paged(parse = { response ->
            val entries = response.getJSONArray("list")
            (0 until entries.length()).map { index ->
                val entry = entries.getJSONObject(index)
                Node.from(entry).copy(shareContentUrl = entry.optString("dlink"))
            }
        }) { page ->
            json(
                "/share/list",
                mapOf(
                    "shareid" to share.shareId,
                    "uk" to share.owner,
                    "root" to if (directory == "/") "1" else "0",
                    "dir" to directory,
                    "page" to "$page",
                    "num" to "1000",
                    "order" to "name",
                ),
                referer = share.link.url,
            )
        }
        return share.copy(nodes = list, directory = directory)
    }

    override fun saveShare(share: ShareListing, files: List<Node>, destination: String) {
        require(files.isNotEmpty()) { "请选择需要保存的资源" }
        val j =
            json(
                "/share/transfer",
                mapOf(
                    "shareid" to share.shareId,
                    "from" to share.owner,
                    "bdstoken" to token(),
                    "async" to "1",
                    "ondup" to "fail",
                ),
                mapOf(
                    "fsidlist" to JSONArray(files.map { it.id }).toString(),
                    "path" to cloudPath(destination),
                ),
            )
        checkItems(j)
        j.optString("taskid").takeIf { it.isNotBlank() }?.let(::waitTask)
    }

    fun precreate(
        path: String,
        size: Long,
        hashes: List<String>,
        md5: String,
        slice: String,
        crc: String,
    ): JSONObject =
        json(
            "/api/precreate",
            mapOf("bdstoken" to token()),
            mapOf(
                "path" to path,
                "size" to "$size",
                "isdir" to "0",
                "autoinit" to "1",
                "rtype" to "0",
                "block_list" to JSONArray(hashes).toString(),
                "content-md5" to md5,
                "slice-md5" to slice,
                "contentCrc32" to crc,
            ),
        )

    fun uploadPart(path: String, uploadId: String, index: Int, body: RequestBody): JSONObject {
        val u = "https://d.pcs.baidu.com/rest/2.0/pcs/superfile2".toHttpUrl().newBuilder()
        mapOf(
                "method" to "upload",
                "app_id" to "250528",
                "type" to "tmpfile",
                "path" to path,
                "uploadid" to uploadId,
                "partseq" to "$index",
            )
            .forEach { (k, v) -> u.addQueryParameter(k, v) }
        return requestJson(
            Request.Builder().url(u.build()).header("User-Agent", NETDISK_UA).post(body).build()
        )
    }

    fun commitUpload(path: String, size: Long, uploadId: String, hashes: List<String>): JSONObject =
        json(
            "/api/create",
            mapOf("bdstoken" to token(), "a" to "commit"),
            mapOf(
                "path" to path,
                "size" to "$size",
                "isdir" to "0",
                "rtype" to "0",
                "uploadid" to uploadId,
                "block_list" to JSONArray(hashes).toString(),
            ),
        )

    companion object {
        const val WEB_UA =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        const val CLIENT_UA =
            "netdisk;P2SP;3.0.0.8;netdisk;11.12.3;ANG-AN00;android-android;10.0;JSbridge4.4.0;jointBridge;1.1.0;"
        const val MEDIA_REFERER = "https://pan.baidu.com/disk/home"
        const val NETDISK_UA = "netdisk;P2SP;3.0.0.126"

        /** Extraction codes guard shared files, so use a CSPRNG over the full alphabet. */
        fun randomSharePassword(): String {
            val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
            val random = java.security.SecureRandom()
            return String(CharArray(4) { alphabet[random.nextInt(alphabet.length)] })
        }

        fun secureUrl(value: String): String {
            val u = value.toHttpUrl()
            require(SessionStore.trustedHost(u.host)) { "服务返回了未知的下载域名" }
            return u.newBuilder().scheme("https").build().toString()
        }

        fun webSign(key: String, input: String): String {
            require(key.isNotEmpty())
            val s = IntArray(256) { it }
            var j = 0
            for (i in 0..255) {
                j = (j + s[i] + key[i % key.length].code) % 256
                val t = s[i]
                s[i] = s[j]
                s[j] = t
            }
            var x = 0
            j = 0
            val output = ByteArray(input.length)
            for (i in input.indices) {
                x = (x + 1) % 256
                j = (j + s[x]) % 256
                val t = s[x]
                s[x] = s[j]
                s[j] = t
                output[i] = (input[i].code xor s[(s[x] + s[j]) % 256]).toByte()
            }
            return Base64.getEncoder().encodeToString(output)
        }

        fun extractShareData(html: String): JSONObject? {
            // Balanced scanner handles nested objects and quoted braces in current/legacy page
            // scripts.
            val anchor = html.indexOf("loginstate").takeIf { it >= 0 } ?: return null
            var start = html.lastIndexOf('{', anchor)
            while (start >= 0) {
                var depth = 0
                var quoted = false
                var escaped = false
                for (i in start until html.length) {
                    val c = html[i]
                    if (quoted) {
                        if (escaped) escaped = false
                        else if (c == '\\') escaped = true else if (c == '"') quoted = false
                    } else if (c == '"') quoted = true
                    else if (c == '{') depth++
                    else if (c == '}') {
                        depth--
                        if (depth == 0) {
                            val obj = runCatching {
                                JSONObject(html.substring(start, i + 1))
                            }
                                .getOrNull()
                            if (obj != null && (obj.has("shareid") || obj.has("share_id")))
                                return obj
                            break
                        }
                    }
                }
                start = html.lastIndexOf('{', start - 1)
                if (anchor - start > 200000) return null
            }
            return null
        }
    }
}
