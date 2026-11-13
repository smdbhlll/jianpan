package dev.jianpan.transfer

import dev.jianpan.core.*
import java.io.File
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

/** OSS checkpoints contain IDs and ETags only; temporary access secrets stay in memory. */
class Upload115(private val api: Pan115Api) {
    fun upload(task: Transfer, active: () -> Unit, save: (String, Long) -> Unit) {
        val file = File(task.local)
        require(file.isFile) { "本地待上传文件不存在" }
        val sha = digestFile(file, active)
        val parent = parentPath(task.node.path)
        // A completion callback may have succeeded just before the process died.
        if (
            task.uploadId.isNotBlank() &&
                api.list(parent).any {
                    it.name == task.node.name &&
                        it.size == file.length() &&
                        it.sha1.equals(sha, true)
                }
        )
            return
        val info = api.uploadInfo()
        val uid = info.get("user_id").toString()
        val userKey = info.getString("userkey")
        var state = task.uploadId.takeIf { it.startsWith('{') }?.let { JSONObject(it) }
        if (state != null) {
            require(state.getString("sha1") == sha && state.getLong("size") == file.length()) {
                "本地文件已变化，请移除旧任务后重新上传"
            }
            val resumed =
                api.json(
                    api.uploadOrigin() + "/3.0/resumeupload.php",
                    form =
                        mapOf(
                            "fileid" to sha,
                            "filesize" to "${file.length()}",
                            "target" to "U_1_${Pan115Api.directoryId(parent)}",
                            "pickcode" to state.getString("pickcode"),
                            "userid" to uid,
                        ),
                )
            val callback =
                resumed.optJSONObject("callback")
                    ?: resumed.optJSONObject("data")?.optJSONObject("callback")
            if (callback != null) state.put("callback", callback)
        } else {
            var initialized = initialize(file, task.node.name, parent, sha, uid, userKey, "", "")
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
                        task.node.name,
                        parent,
                        sha,
                        uid,
                        userKey,
                        initialized.getString("sign_key"),
                        value,
                    )
            }
            if (initialized.optInt("status") == 2) {
                confirm(parent, task.node.name, file.length(), sha)
                return
            }
            require(initialized.optInt("status") == 1) { "115 未确认上传初始化，请重试" }
            state =
                JSONObject()
                    .put("sha1", sha)
                    .put("size", file.length())
                    .put("bucket", initialized.getString("bucket"))
                    .put("object", initialized.getString("object"))
                    .put("callback", initialized.getJSONObject("callback"))
                    .put(
                        "pickcode",
                        initialized.optString("pickcode").ifBlank {
                            initialized.optString("pick_code")
                        },
                    )
                    .put("parts", JSONArray())
            save(state.toString(), 0)
        }
        val current = requireNotNull(state)
        var token = api.json(api.uploadOrigin() + "/3.0/gettoken.php")
        val bucket = current.getString("bucket")
        val objectKey = current.getString("object")
        fun call(
            method: String,
            query: Map<String, String>,
            body: RequestBody? = null,
            extra: Map<String, String> = emptyMap(),
        ): Pair<String, String> {
            repeat(2) { attempt ->
                active()
                val endpoint =
                    token
                        .optString("endpoint")
                        .ifBlank {
                            token.optString("Endpoint", "https://oss-cn-shenzhen.aliyuncs.com")
                        }
                        .toHttpUrl()
                require(endpoint.isHttps && endpoint.host.endsWith(".aliyuncs.com")) {
                    "115 未提供受信任的 HTTPS OSS 地址"
                }
                require(bucket.matches(Regex("[a-z0-9][a-z0-9-]{1,62}")))
                val url =
                    endpoint
                        .newBuilder()
                        .host("$bucket.${endpoint.host}")
                        .addPathSegments(objectKey)
                        .apply {
                            query.forEach { (k, v) ->
                                addQueryParameter(k, v.takeIf { it.isNotEmpty() })
                            }
                        }
                        .build()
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
                                .filterKeys { it in setOf("uploads", "uploadId", "partNumber") }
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
                    if (r.code == 403 && data.contains("SecurityTokenExpired") && attempt == 0) {
                        token = api.json(api.uploadOrigin() + "/3.0/gettoken.php")
                    } else {
                        if (!r.isSuccessful)
                            throw java.io.IOException("OSS 上传 HTTP ${r.code}，可稍后继续")
                        return data to r.header("ETag").orEmpty()
                    }
                }
            }
            error("上传凭证刷新失败")
        }
        if (current.optString("uploadId").isBlank()) {
            val result = call("POST", mapOf("uploads" to ""), ByteArray(0).toRequestBody())
            current.put("uploadId", xmlText(result.first, "UploadId"))
            save(current.toString(), 0)
        }
        val uploadId = current.getString("uploadId")
        // Reconcile server-side parts, covering a lost response or a checkpoint write interruption.
        val serverParts = mutableMapOf<Int, Pair<String, Long>>()
        var marker = "0"
        while (true) {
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
                            object : RequestBody() {
                                override fun contentType() =
                                    "application/octet-stream".toMediaType()

                                override fun contentLength() = length

                                override fun writeTo(sink: BufferedSink) {
                                    RandomAccessFile(file, "r").use { input ->
                                        input.seek(start)
                                        val bytes = ByteArray(128 * 1024)
                                        var remaining = length
                                        while (remaining > 0) {
                                            active()
                                            val n =
                                                input.read(
                                                    bytes,
                                                    0,
                                                    minOf(bytes.size.toLong(), remaining).toInt(),
                                                )
                                            check(n > 0)
                                            sink.write(bytes, 0, n)
                                            remaining -= n
                                        }
                                    }
                                }
                            },
                        )
                        .second
            require(tag.isNotBlank()) { "OSS 未返回分片确认，请继续上传" }
            completed.put(JSONObject().put("part", part).put("etag", tag))
            current.put("parts", completed)
            save(current.toString(), start + length)
        }
        val callback = current.getJSONObject("callback")
        val headers =
            mapOf(
                "x-oss-callback" to base64(callback.getString("callback")),
                "x-oss-callback-var" to base64(callback.getString("callback_var")),
            )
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
        val response =
            call(
                    "POST",
                    mapOf("uploadId" to uploadId),
                    complete.toRequestBody("application/xml".toMediaType()),
                    headers,
                )
                .first
        if (response.trim().startsWith('{')) Pan115Api.checked115(JSONObject(response))
        confirm(parent, task.node.name, file.length(), sha)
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
                        "36.2.28")
                    .toByteArray(),
            )
        val form =
            sortedMapOf(
                "appid" to "0",
                "appversion" to "36.2.28",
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
                .header("User-Agent", Pan115Api.UPLOAD_UA)
                .header("Referer", Pan115Api.REFERER)
                .post(
                    Cipher115.uploadEncrypt(buffer.readByteArray())
                        .toRequestBody("application/x-www-form-urlencoded".toMediaType())
                )
                .build()
        return api.client.newCall(request).execute().use { r ->
            check(r.isSuccessful) { "115 上传初始化 HTTP ${r.code}" }
            val result =
                JSONObject(
                    String(Cipher115.uploadDecrypt(requireNotNull(r.body).bytes()), Charsets.UTF_8)
                )
            if (result.optInt("status") !in 6..8) Pan115Api.checked115(result)
            result
        }
    }

    private fun confirm(parent: String, name: String, size: Long, sha: String) {
        check(
            api.list(parent).any { it.name == name && it.size == size && it.sha1.equals(sha, true) }
        ) {
            "115 尚未确认最终文件，保留续传记录，请刷新后继续"
        }
    }

    companion object {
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
            xml(text).getElementsByTagName(tag).item(0)?.textContent?.takeIf { it.isNotBlank() }
                ?: error("OSS 未返回 $tag")
    }
}
