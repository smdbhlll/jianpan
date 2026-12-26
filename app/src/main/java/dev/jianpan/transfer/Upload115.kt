package dev.jianpan.transfer

import dev.jianpan.core.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject

/** OSS checkpoints contain the callback, upload ID and parts. Access credentials stay in memory. */
class Upload115(private val api: Pan115Api) {
    fun upload(task: Transfer, active: () -> Unit, save: (String, Long) -> Unit): Node {
        val file = File(task.local)
        require(file.isFile) { "本地待上传文件不存在" }
        val sha = digestFile(file, active)
        val target = task.node.copy(size = file.length())
        val checkpoint = task.uploadId.takeIf { it.startsWith('{') }?.let { JSONObject(it) }
        if (checkpoint != null) {
            require(checkpoint.getString("sha1") == sha && checkpoint.getLong("size") == target.size) {
                "本地文件已变化，请移除旧任务后重新上传"
            }
        }
        // A completion callback may have succeeded just before the process died.
        if (checkpoint?.optBoolean("awaitingConfirmation") == true) {
            return confirm(target, sha, active)
        }
        if (task.uploadId.isNotBlank()) findUploaded(target, sha)?.let { return it }
        val info = api.uploadInfo()
        val uid = info.optString("user_id")
        require(uid.matches(Regex("[0-9]+"))) { "无法确认 115 上传账号，请重新登录" }
        if (info.optString("upload_allowed") in listOf("false", "0")) {
            throw IOException(info.optString("upload_allowed_msg").ifBlank { "115 当前账号暂时无法上传" })
        }
        val limit = info.optLong("size_limit")
        if (limit > 0 && target.size > limit) throw IOException("超过 115 单文件上传限制（${bytes(limit)}）")

        val previous = checkpoint?.takeIf { uploadId(it).isNotEmpty() }
        var current = previous?.let { resume(it, uid, parentPath(target.path)) }
        var restarted = false
        while (true) {
            active()
            val state = current ?: startUpload(file, target, sha, info, active)
            if (!state.optBoolean("awaitingConfirmation")) {
                if (current == null) save(state.toString(), 0)
                val response = try {
                    uploadToOss(file, state, active, save)
                } catch (e: MissingUpload) {
                    // The ID and all its ETags are invalid together. Keep the local file identity
                    // even if the app is paused during the directory check or reinitialization.
                    save(fileIdentity(sha, target.size).toString(), 0)
                    val existing = if (e.method == "PUT") findUploaded(target, sha)
                        else awaitUploaded(target, sha, active)
                    if (existing != null) return existing
                    if (restarted) throw e
                    restarted = true
                    current = null
                    continue
                }
                if (response.trim().startsWith('{')) Pan115Api.checked115(JSONObject(response))
                state.put("awaitingConfirmation", true)
            }
            save(state.toString(), target.size)
            return confirm(target, sha, active)
        }
    }

    private fun fileIdentity(sha: String, size: Long) = JSONObject().put("sha1", sha).put("size", size)

    private fun uploadId(state: JSONObject) = state.optString("uploadId").trim().takeUnless { it == "null" }.orEmpty()

    private fun startUpload(
        file: File,
        target: Node,
        sha: String,
        info: JSONObject,
        active: () -> Unit,
    ): JSONObject {
        val parent = parentPath(target.path)
        val uid = info.optString("user_id")
        val userKey = info.optString("userkey").takeUnless { it.isBlank() || it == "null" } ?: api.uploadKey()
        require(userKey.isNotBlank() && userKey != "null") { "未能获取 115 上传凭证，请重新登录" }
        var initialized = initialize(file, target.name, parent, sha, uid, userKey, "", "")
        if (initialized.optInt("status") in 6..8) {
            val range = initialized.getString("sign_check").split('-')
            require(range.size == 2)
            val first = range[0].toLong()
            val last = range[1].toLong()
            require(first >= 0 && last >= first && last < file.length()) { "115 上传校验区间无效" }
            val value = digestFile(file, active, first, last - first + 1)
            initialized =
                initialize(
                    file,
                    target.name,
                    parent,
                    sha,
                    uid,
                    userKey,
                    initialized.getString("sign_key"),
                    value,
                )
        }
        val state = fileIdentity(sha, target.size)
        if (initialized.optInt("status") == 2) return state.put("awaitingConfirmation", true)
        require(initialized.optInt("status") == 1) { "115 未确认上传初始化，请重试" }
        return state
            .put("bucket", initialized.getString("bucket"))
            .put("object", initialized.getString("object"))
            .put("callback", initialized.getJSONObject("callback"))
            .put("pickcode", pickCode(initialized))
            .put("parts", JSONArray())
    }

    private class MissingUpload(val method: String, stage: String) :
        IOException("115 OSS ${stage}时上传会话再次失效（404 NoSuchUpload），请重试")

    private fun uploadToOss(
        file: File,
        current: JSONObject,
        active: () -> Unit,
        save: (String, Long) -> Unit,
    ): String {
        var token = ossToken()
        val bucket = current.getString("bucket")
        val objectKey = current.getString("object")
        require(bucket.matches(Regex("[a-z0-9][a-z0-9-]{1,62}")))
        val endpoint = ossEndpoint(token)
        val objectUrl = endpoint.newBuilder().host("$bucket.${endpoint.host}").addPathSegments(objectKey).build()
        fun call(
            method: String,
            query: Map<String, String>,
            body: RequestBody? = null,
            extra: Map<String, String> = emptyMap(),
        ): Pair<String, String> {
            repeat(2) { attempt ->
                active()
                val url = objectUrl.newBuilder().apply {
                    query.forEach { (name, value) -> addQueryParameter(name, value.ifEmpty { null }) }
                }.build()
                val date =
                    SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
                        .apply { timeZone = TimeZone.getTimeZone("GMT") }
                        .format(Date())
                val headers =
                    sortedMapOf("x-oss-security-token" to token.getString("SecurityToken")).apply {
                        putAll(extra)
                    }
                val resource =
                    "/$bucket/$objectKey" +
                        if (query.isEmpty()) ""
                        else
                            query
                                .filterKeys { it in OSS_SIGNED_PARAMS }
                                .toSortedMap()
                                .entries
                                .joinToString("&", "?") { (k, v) ->
                                    if (v.isBlank()) k else "$k=$v"
                                }
                val type = body?.contentType()?.toString().orEmpty()
                val signature =
                    sign(
                        token.getString("AccessKeySecret"),
                        "$method\n\n$type\n$date\n" +
                            headers.entries.joinToString("") { "${it.key}:${it.value}\n" } +
                            resource,
                    )
                val request =
                    Request.Builder()
                        .url(url)
                        .header("Date", date)
                        .header("Authorization", "OSS ${token.getString("AccessKeyId")}:$signature")
                        .method(method, body)
                        .apply { headers.forEach { (k, v) -> header(k, v) } }
                        .build()
                api.client.newCall(request).execute().use { r ->
                    val data = r.body?.string().orEmpty()
                    if (r.isSuccessful) return data to r.header("ETag").orEmpty()
                    val error = OSS_ERROR.find(data)?.groupValues?.get(1)
                    if (r.code == 403 && error in listOf("SecurityTokenExpired", "ExpiredToken") && attempt == 0) {
                        token = ossToken()
                        return@repeat
                    }
                    if (r.code == 404 && error == "NoSuchUpload" && "uploadId" in query) {
                        val stage = when (method) {
                            "GET" -> "查询分片"
                            "PUT" -> "发送分片"
                            else -> "合并分片"
                        }
                        throw MissingUpload(method, stage)
                    }
                    val details = error?.let { "（$it）" }.orEmpty()
                    throw IOException("115 OSS 上传 HTTP ${r.code}$details，可稍后继续")
                }
            }
            error("上传凭证刷新失败")
        }

        val previousId = uploadId(current)
        if (previousId.isEmpty() && file.length() <= DIRECT_UPLOAD_LIMIT) {
            val body = fileBody(file, 0, file.length(), active)
            return call("PUT", emptyMap(), body, callbackHeaders(current)).first
        }
        val uploadId = previousId.ifEmpty {
            val params = mapOf("sequential" to "", "uploads" to "", "x-oss-enable-sha1" to "")
            val result = call("POST", params, ByteArray(0).toRequestBody("application/octet-stream".toMediaType()))
            val id = xmlText(result.first, "UploadId")
            current.put("uploadId", id)
            save(current.toString(), 0)
            id
        }
        // Reconcile server-side parts, covering a lost response or a checkpoint write interruption.
        val serverParts = mutableMapOf<Int, Pair<String, Long>>()
        var marker = "0"
        while (previousId.isNotEmpty()) {
            val raw =
                call("GET", mapOf("uploadId" to uploadId, "part-number-marker" to marker)).first
            val doc = xml(raw)
            val entries = doc.getElementsByTagName("Part")
            for (i in 0 until entries.length) {
                val e = entries.item(i) as org.w3c.dom.Element
                serverParts[e.getElementsByTagName("PartNumber").item(0).textContent.toInt()] =
                    e.getElementsByTagName("ETag").item(0).textContent to
                        e.getElementsByTagName("Size").item(0).textContent.toLong()
            }
            if (doc.getElementsByTagName("IsTruncated").item(0)?.textContent != "true") break
            val next =
                doc.getElementsByTagName("NextPartNumberMarker").item(0)?.textContent
                    ?: error("OSS 分页无效")
            require(next != marker)
            marker = next
        }
        val block = maxOf(16 * 1024 * 1024L, (file.length() + 9998) / 9999)
        val count = maxOf(1, ((file.length() + block - 1) / block).toInt())
        val completed = JSONArray()
        for (part in 1..count) {
            val start = (part - 1) * block
            val length = minOf(block, file.length() - start)
            val existing = serverParts[part]?.takeIf { it.second == length }
            val tag =
                existing?.first
                    ?: call(
                            "PUT",
                            mapOf("partNumber" to "$part", "uploadId" to uploadId),
                            fileBody(file, start, length, active),
                        )
                        .second
            require(tag.isNotBlank()) { "OSS 未返回分片确认，请继续上传" }
            completed.put(JSONObject().put("part", part).put("etag", tag))
            current.put("parts", completed)
            save(current.toString(), start + length)
        }
        val complete = buildString {
            append("<CompleteMultipartUpload>")
            for (i in 0 until completed.length()) {
                val p = completed.getJSONObject(i)
                append(
                    "<Part><PartNumber>${p.getInt("part")}</PartNumber><ETag>${escape(p.getString("etag"))}</ETag></Part>"
                )
            }
            append("</CompleteMultipartUpload>")
        }
        return call(
            "POST",
            mapOf("uploadId" to uploadId),
            complete.toRequestBody("application/xml".toMediaType()),
            callbackHeaders(current),
        ).first
    }

    private fun callbackHeaders(state: JSONObject): Map<String, String> {
        val callback = state.getJSONObject("callback")
        return mapOf(
            "x-oss-callback" to base64(callback.getString("callback")),
            "x-oss-callback-var" to base64(callback.getString("callback_var")),
        )
    }

    private fun fileBody(file: File, start: Long, length: Long, active: () -> Unit) =
        object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length

            override fun writeTo(sink: BufferedSink) {
                RandomAccessFile(file, "r").use { input ->
                    input.seek(start)
                    val bytes = ByteArray(128 * 1024)
                    var remaining = length
                    while (remaining > 0) {
                        active()
                        val n = input.read(bytes, 0, minOf(bytes.size.toLong(), remaining).toInt())
                        check(n > 0)
                        sink.write(bytes, 0, n)
                        remaining -= n
                    }
                }
            }
        }

    private fun pickCode(data: JSONObject): String {
        val code = data.optString("pickcode").ifBlank { data.optString("pick_code") }
        if (code.isNotBlank()) return code
        // Some responses (and older checkpoints) carry the pick code only in the callback.
        val variables = data.optJSONObject("callback")?.optString("callback_var").orEmpty()
        return runCatching { JSONObject(variables).optString("x:pick_code") }.getOrDefault("")
    }

    private fun resume(state: JSONObject, uid: String, parent: String): JSONObject? {
        val pick = pickCode(state)
        if (pick.isBlank()) return state
        val resumed = api.json(
            api.uploadOrigin() + "/3.0/resumeupload.php",
            form = mapOf(
                "fileid" to state.getString("sha1"),
                "filesize" to state.getLong("size").toString(),
                "target" to "U_1_${Pan115Api.directoryId(parent)}",
                "pickcode" to pick,
                "userid" to uid,
            ),
            userAgent = Pan115Api.CLOUD_UA,
        )
        val data = resumed.optJSONObject("data") ?: resumed
        // A multipart ID is scoped to a single bucket and object.
        for (key in listOf("bucket", "object")) {
            val value = data.optString(key).ifBlank { resumed.optString(key) }
            if (value.isNotBlank() && value != state.getString(key)) return null
        }
        val callback = data.optJSONObject("callback") ?: resumed.optJSONObject("callback")
        if (callback != null) state.put("callback", callback)
        return state
    }

    private fun ossToken(): JSONObject {
        val response = api.json(api.uploadOrigin() + "/3.0/gettoken.php", userAgent = Pan115Api.CLOUD_UA)
        val status = response.optInt("StatusCode", 200)
        if (status != 200) throw IOException("115 上传凭证获取失败（$status）")
        val token = response.optJSONObject("data") ?: response
        if (token.optString("AccessKeyId").isBlank()) token.put("AccessKeyId", token.optString("AccessKeyID"))
        if (listOf("AccessKeyId", "AccessKeySecret", "SecurityToken").any { token.isNull(it) || token.optString(it).isBlank() }) {
            throw IOException("115 未返回完整的 OSS 上传凭证，请稍后重试")
        }
        return token
    }

    private fun ossEndpoint(token: JSONObject): okhttp3.HttpUrl {
        val address = token.optString("endpoint").ifBlank { token.optString("Endpoint") }
            .ifBlank { "oss-cn-shenzhen.aliyuncs.com" }
        val host = address.removePrefix("https://").removePrefix("http://")
        val endpoint = "https://$host".toHttpUrl()
        require(endpoint.host.endsWith(".aliyuncs.com") && endpoint.encodedPath == "/" &&
            endpoint.username.isEmpty() && endpoint.password.isEmpty() && endpoint.query == null) {
            "115 未提供受信任的 HTTPS OSS 地址"
        }
        return endpoint
    }

    private fun initialize(
        file: File,
        name: String,
        parent: String,
        sha: String,
        uid: String,
        userKey: String,
        signKey: String,
        signVal: String,
    ): JSONObject {
        val timestamp = System.currentTimeMillis() / 1000
        val target = "U_1_${Pan115Api.directoryId(parent)}"
        val inner = Cipher115.digest("SHA-1", "$uid$sha${target}0".toByteArray())
        val signature =
            Cipher115.digest("SHA-1", (userKey + inner + "000000").toByteArray()).uppercase()
        val token =
            Cipher115.digest(
                "MD5",
                ("Qclm8MGWUv59TnrR0XPg" +
                        sha +
                        file.length() +
                        signKey +
                        signVal +
                        uid +
                        timestamp +
                        Cipher115.digest("MD5", uid.toByteArray()) +
                        Pan115Api.CLOUD_VERSION)
                    .toByteArray(),
            )
        val form =
            sortedMapOf(
                "appid" to "0",
                "appversion" to Pan115Api.CLOUD_VERSION,
                "userid" to uid,
                "filename" to name,
                "filesize" to "${file.length()}",
                "fileid" to sha,
                "target" to target,
                "sig" to signature,
                "t" to "$timestamp",
                "token" to token,
                "topupload" to "true",
            )
        if (signKey.isNotBlank()) {
            form["sign_key"] = signKey
            form["sign_val"] = signVal
        }
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        val url =
            (api.uploadOrigin() + "/4.0/initupload.php")
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("k_ec", Cipher115.uploadToken(timestamp))
                .build()
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", Pan115Api.CLOUD_UA)
                .header("Referer", Pan115Api.REFERER)
                .post(
                    Cipher115.uploadEncrypt(buffer.readByteArray())
                        .toRequestBody("application/x-www-form-urlencoded".toMediaType())
                )
                .build()
        return api.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("115 上传初始化 HTTP ${r.code}")
            val response = JSONObject(Cipher115.uploadDecrypt(requireNotNull(r.body).bytes()).decodeToString())
            val result = response.optJSONObject("data")?.takeIf { it.has("status") } ?: response
            val status = result.optInt("status")
            val code = result.optInt("statuscode", response.optInt("statuscode"))
            val challenge = status in 6..8 && result.optString("sign_key").isNotBlank() &&
                result.optString("sign_check").isNotBlank()
            if (challenge && (code == 0 || code == 701)) return@use result
            val reason = result.optString("statusmsg").ifBlank { response.optString("statusmsg") }
            if (code != 0 || status !in 1..2 && reason.isNotBlank()) {
                throw IOException("115 上传初始化失败（$code）${reason.take(200)}")
            }
            Pan115Api.checked115(response)
            if (status !in 1..2) throw IOException("115 未确认上传初始化（状态 $status）")
            result
        }
    }

    private fun findUploaded(node: Node, sha: String) = api.list(parentPath(node.path)).firstOrNull {
        !it.directory && it.name == node.name && it.size == node.size && it.sha1.equals(sha, true)
    }

    private fun awaitUploaded(node: Node, sha: String, active: () -> Unit): Node? {
        // The directory index may lag behind a successful instant upload or OSS callback.
        for (delay in longArrayOf(0, 500, 1500)) {
            if (delay > 0) Thread.sleep(delay)
            active()
            findUploaded(node, sha)?.let { return it }
        }
        return null
    }

    private fun confirm(node: Node, sha: String, active: () -> Unit): Node =
        awaitUploaded(node, sha, active)
            ?: throw IOException("115 尚未确认最终文件，保留上传记录，请稍后重试核对")

    companion object {
        private const val DIRECT_UPLOAD_LIMIT = 10L * 1024 * 1024
        private val OSS_SIGNED_PARAMS = setOf("sequential", "uploads", "x-oss-enable-sha1", "uploadId", "partNumber")
        private val OSS_ERROR = Regex("""<Code>\s*([A-Za-z0-9._-]{1,80})\s*</Code>""")

        fun digestFile(
            file: File,
            active: () -> Unit,
            start: Long = 0,
            length: Long = file.length(),
        ): String {
            val digest = MessageDigest.getInstance("SHA-1")
            RandomAccessFile(file, "r").use { input ->
                input.seek(start)
                var remaining = length
                val bytes = ByteArray(128 * 1024)
                while (remaining > 0) {
                    active()
                    val n = input.read(bytes, 0, minOf(bytes.size.toLong(), remaining).toInt())
                    check(n > 0)
                    digest.update(bytes, 0, n)
                    remaining -= n
                }
            }
            return digest.digest().joinToString("") { "%02X".format(it) }
        }

        fun sign(secret: String, text: String): String =
            Base64.getEncoder()
                .encodeToString(
                    Mac.getInstance("HmacSHA1")
                        .apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA1")) }
                        .doFinal(text.toByteArray())
                )

        private fun base64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

        private fun escape(s: String) =
            s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")

        private fun xml(text: String): org.w3c.dom.Document {
            require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true)) {
                "OSS XML 响应无效"
            }
            return DocumentBuilderFactory.newInstance()
                .apply {
                    isExpandEntityReferences = false
                    runCatching {
                        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    }
                    runCatching {
                        setFeature("http://xml.org/sax/features/external-general-entities", false)
                    }
                    runCatching {
                        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                    }
                }
                .newDocumentBuilder()
                .parse(text.byteInputStream())
        }

        private fun xmlText(text: String, tag: String) =
            xml(text).getElementsByTagName(tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                ?: error("OSS 未返回 $tag")
    }
}
