package dev.jianpan.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject

enum class ShareFailure115 {
    AUTH,
    VERIFICATION,
    ENDPOINT,
    API,
    TRANSPORT,
    UNKNOWN_RESULT,
    LIMIT,
}

class ShareAccessException115(
    val reason: ShareFailure115,
    val code: Int,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal enum class ShareRoute115 {
    WEB,
    PUBLIC_WEB,
    ANDROID,
}

/**
 * Share authentication is a feature boundary; its rejection cannot invalidate the drive session.
 */
internal class Share115Api(
    private val client: OkHttpClient,
    private val endpoints: Pan115Api.Endpoints,
    private val pacing: Pan115Api.RequestPacing,
) {
    fun open(link: ShareLink, password: String): ShareListing =
        list(ShareListing(link.copy(password = password), link.shortId, "", emptyList()), "0")

    fun list(share: ShareListing, directory: String): ShareListing {
        require(directory.matches(Regex("[0-9]+"))) { "分享目录标识无效" }
        val preferred =
            ShareRoute115.entries.firstOrNull { it.name == share.access } ?: ShareRoute115.WEB
        val routes =
            (listOf(preferred, ShareRoute115.WEB, ShareRoute115.PUBLIC_WEB, ShareRoute115.ANDROID))
                .distinct()
        var failure: ShareAccessException115? = null
        for (route in routes) {
            try {
                return listUsing(share, directory, route)
            } catch (e: ShareAccessException115) {
                if (
                    e.reason !in
                        setOf(ShareFailure115.AUTH, ShareFailure115.ENDPOINT, ShareFailure115.LIMIT)
                )
                    throw e
                failure = e
            }
        }
        throw requireNotNull(failure)
    }

    private fun listUsing(
        share: ShareListing,
        directory: String,
        route: ShareRoute115,
    ): ShareListing {
        val found = linkedMapOf<String, Node>()
        var offset = 0
        repeat(5000) {
            val j =
                request(
                    share,
                    route,
                    "snap",
                    mapOf(
                        "share_code" to share.link.shortId,
                        "receive_code" to share.link.password,
                        "cid" to directory,
                        "limit" to "200",
                        "offset" to "$offset",
                        "o" to "file_name",
                        "asc" to "1",
                    ),
                )
            val data = j.optJSONObject("data") ?: throw dataFailure("115 未返回分享信息")
            val entries = data.optJSONArray("list") ?: throw dataFailure("115 未返回分享文件列表")
            var added = 0
            for (i in 0 until entries.length()) {
                val entry = entries.getJSONObject(i)
                val n =
                    Pan115Api.node(
                        entry,
                        if (directory == "0") "/" else "/$directory",
                    ).copy(shareContentUrl = entry.optString("dlink"))
                if (found.put(n.remoteId, n) == null) added++
            }
            offset += entries.length()
            val count = data.optInt("count", j.optInt("count", -1))
            if (route == ShareRoute115.ANDROID && (count > 1000 || offset >= 1000))
                throw ShareAccessException115(
                    ShareFailure115.LIMIT,
                    0,
                    "115 App 分享接口可能限制为前 1000 项，未将此目录当作完整列表；请在官方端打开此分享",
                )
            val hasMore = data.opt("has_more")?.toString()
            if (entries.length() > 0 && added == 0) throw dataFailure("115 分享接口返回重复分页，未显示不完整列表")
            if (count >= 0 && offset >= count && found.size < count)
                throw dataFailure("115 分享分页有遗漏，未显示不完整列表")
            val done =
                if (count >= 0) offset >= count
                else if (hasMore != null) hasMore in listOf("0", "false")
                else entries.length() < 200
            if (done)
                return share.copy(
                    nodes = found.values.toList(),
                    directory = directory,
                    access = route.name,
                )
            if (entries.length() == 0) throw dataFailure("115 分享文件分页中断，请重试")
        }
        throw dataFailure("分享目录过大，请在官方端打开")
    }

    fun save(share: ShareListing, files: List<Node>, destination: String) {
        require(
            files.isNotEmpty() &&
                files.all { it.provider == "115" && it.remoteId.matches(Regex("[0-9]+")) }
        ) {
            "请先选择此 115 分享中的文件"
        }
        val form =
            mapOf(
                "share_code" to share.link.shortId,
                "receive_code" to share.link.password,
                "file_id" to files.joinToString(",") { it.remoteId },
                "cid" to Pan115Api.directoryId(destination),
            )
        val preferred =
            if (share.access in setOf(ShareRoute115.ANDROID.name, ShareRoute115.PUBLIC_WEB.name))
                ShareRoute115.ANDROID
            else ShareRoute115.WEB
        val routes =
            listOf(
                preferred,
                if (preferred == ShareRoute115.WEB) ShareRoute115.ANDROID else ShareRoute115.WEB,
            )
        for ((index, route) in routes.withIndex()) {
            try {
                val result = request(share, route, "receive", form, write = true)
                if (result.opt("state")?.toString() !in listOf("true", "1"))
                    throw uncertain("115 未明确确认分享转存结果")
                return
            } catch (e: ShareAccessException115) {
                // Only an explicit authentication rejection establishes that this POST was not
                // applied.
                if (index == routes.lastIndex || e.reason != ShareFailure115.AUTH) throw e
            }
        }
    }

    private fun request(
        share: ShareListing,
        route: ShareRoute115,
        action: String,
        fields: Map<String, String>,
        write: Boolean = false,
    ): JSONObject {
        val operation = if (write) "转存" else "读取"
        val public = route == ShareRoute115.PUBLIC_WEB
        require(!write || !public)
        val jar =
            if (public) CookieJar.NO_COOKIES
            else
                object : CookieJar {
                    override fun loadForRequest(url: HttpUrl) = client.cookieJar.loadForRequest(url)

                    // A rejected share endpoint may expire a browser-only cookie. Keep the main
                    // session intact.
                    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
                }
        val transport =
            client
                .newBuilder()
                .cookieJar(jar)
                .retryOnConnectionFailure(!write)
                .followRedirects(false)
                .followSslRedirects(false)
                .callTimeout(30, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().removeHeader("Cookie").build())
                }
                .build()
        val base =
            if (route == ShareRoute115.ANDROID) endpoints.pro.trimEnd('/') + "/android/2.0/share/"
            else endpoints.web.trimEnd('/') + "/share/"
        val url =
            (base + action)
                .toHttpUrl()
                .newBuilder()
                .apply {
                    if (!write) fields.forEach { (k, v) -> addQueryParameter(k, v) }
                }
                .build()
        val builder =
            Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    if (route == ShareRoute115.ANDROID) Pan115Api.CLOUD_UA else Pan115Api.UA,
                )
                .header("Referer", "https://115.com/s/${share.link.shortId}")
                .header("Origin", "https://115.com")
        if (write) {
            val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
            builder.post(
                object : RequestBody() {
                    override fun contentType() = form.contentType()

                    override fun contentLength() = form.contentLength()

                    override fun isOneShot() = true

                    override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
                }
            )
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        pacing.acquire()
        try {
            return transport.newCall(builder.build()).execute().use { response ->
                if (response.code == 401) throw auth(operation, 401, "该分享接口未接受当前登录")
                if (response.code == 403 || response.code == 429)
                    throw ShareAccessException115(
                        ShareFailure115.VERIFICATION,
                        response.code,
                        "115 分享$operation 被拒绝（HTTP ${response.code}），请在官方端确认分享权限或完成安全验证；目录和播放登录状态已保留",
                    )
                if (!response.isSuccessful) {
                    if (write) throw uncertain("115 分享转存返回 HTTP ${response.code}")
                    if (response.code in listOf(404, 405, 501))
                        throw ShareAccessException115(
                            ShareFailure115.ENDPOINT,
                            response.code,
                            "115 当前分享读取接口不可用（HTTP ${response.code}）",
                        )
                    if (response.code in 300..399)
                        throw auth(operation, response.code, "分享读取被转到登录或验证页面")
                    throw dataFailure("115 分享读取返回 HTTP ${response.code}")
                }
                val source =
                    response.body?.source()
                        ?: if (write) throw uncertain("115 分享转存返回空响应")
                        else throw dataFailure("115 分享读取返回空响应")
                if (source.request(16 * 1024 * 1024L + 1))
                    throw if (write) uncertain("115 分享转存响应异常") else dataFailure("分享响应过大")
                val raw = source.readUtf8().trim().trimStart('\uFEFF')
                val result =
                    runCatching { JSONObject(raw) }.getOrNull()
                        ?: if (write) throw uncertain("115 未返回可确认的分享转存数据")
                        else if (
                            Regex("captcha|验证码|安全验证", RegexOption.IGNORE_CASE).containsMatchIn(raw)
                        )
                            throw ShareAccessException115(
                                ShareFailure115.VERIFICATION,
                                0,
                                "115 分享读取需要安全验证，请在官方端完成；目录与播放会话未改动",
                            )
                        else if (
                            Regex("login|passport|登录|登陆", RegexOption.IGNORE_CASE)
                                .containsMatchIn(raw)
                        )
                            throw auth(operation, 0, "分享接口返回登录页面")
                        else throw dataFailure("115 分享接口未返回有效数据，请稍后重试")
                try {
                    checked(result, operation)
                } catch (e: ShareAccessException115) {
                    if (
                        write &&
                            e.reason == ShareFailure115.AUTH &&
                            result.opt("state")?.toString() !in listOf("false", "0")
                    )
                        throw uncertain("115 返回的分享转存结果不一致", e)
                    throw e
                }
                try {
                    result.optJSONObject("data")?.let { checked(it, operation) }
                    result.optJSONArray("info")?.let { entries ->
                        for (i in 0 until entries.length()) entries.optJSONObject(i)?.let {
                            checked(it, operation)
                        }
                    }
                } catch (e: ShareAccessException115) {
                    if (write) throw uncertain("115 未确认全部分享文件的转存结果", e)
                    throw e
                }
                result
            }
        } catch (e: ShareAccessException115) {
            throw e
        } catch (e: IOException) {
            if (write) throw uncertain("115 分享转存连接中断或超时", e)
            throw ShareAccessException115(
                ShareFailure115.TRANSPORT,
                0,
                "115 分享读取连接失败，请重试；目录和播放登录状态已保留",
                e,
            )
        }
    }

    private fun checked(j: JSONObject, operation: String) {
        val code = j.optInt("errno", j.optInt("errNo", j.optInt("code", j.optInt("errcode"))))
        if (code == 0 && j.opt("state")?.toString() !in listOf("false", "0")) return
        val raw =
            j.optString("message").ifBlank {
                j.optString("error").ifBlank {
                    j.optString("error_msg").ifBlank { j.optString("msg", "请求未成功") }
                }
            }
        val detail =
            raw.replace(Regex("https?://[^\\s<>]+"), "验证页面")
                .replace(Regex("[\\r\\n]+"), " ")
                .take(240)
        if (code == 911 || listOf("安全验证", "验证码", "扫码验证").any { detail.contains(it) })
            throw ShareAccessException115(
                ShareFailure115.VERIFICATION,
                code,
                "115 分享$operation 需要验证（$code）：$detail；请在官方端完成验证，目录和播放登录状态已保留",
            )
        if (
            code in setOf(99, 990001, 40101004, 40101017, 40101032, 40140116) ||
                Regex("未登[录陆]|请(?:先|重新)?登[录陆]|登[录陆](?:已)?(?:失效|过期|超时)|登[录陆]异常|需要登[录陆]")
                    .containsMatchIn(detail)
        )
            throw auth(operation, code, detail)
        throw ShareAccessException115(
            ShareFailure115.API,
            code,
            "115 分享$operation 失败（$code）：$detail",
        )
    }

    private fun auth(operation: String, code: Int, detail: String) =
        ShareAccessException115(
            ShareFailure115.AUTH,
            code,
            "115 分享$operation 未通过登录校验（$code）：$detail；目录与播放会话未改动，可在 115 官方端核对该分享的访问权限",
        )

    private fun dataFailure(message: String) =
        ShareAccessException115(ShareFailure115.API, 0, message)

    private fun uncertain(message: String, cause: Throwable? = null) =
        ShareAccessException115(
            ShareFailure115.UNKNOWN_RESULT,
            0,
            "$message；转存结果未确认，请先核对保存目录，避免重复操作",
            cause,
        )
}
