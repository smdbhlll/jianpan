package dev.jianpan.core

import java.security.MessageDigest
import java.util.UUID
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** A short-lived playback grant, bound to one CDN host and the current account's session. */
data class MediaRequestAuth(val cookie: String, val host: String) {
    val sessionKey = sessionKey(cookie)

    fun permits(url: HttpUrl, currentCookie: String): Boolean =
        url.isHttps &&
            url.host == host &&
            trusted115MediaHost(host) &&
            sessionKey.isNotEmpty() &&
            sessionKey == sessionKey(currentCookie)

    companion object {
        fun trusted115MediaHost(host: String) =
            listOf("115.com", "115cdn.com", "115cdn.net", "115vod.com", "115-vod.com", "115rc.com")
                .any { host == it || host.endsWith(".$it") }

        private fun sessionKey(cookie: String): String {
            val parts =
                cookie
                    .split(';')
                    .mapNotNull {
                        val p = it.trim().split('=', limit = 2)
                        if (p.size == 2 && p[0] in setOf("UID", "CID", "SEID")) p[0] to p[1]
                        else null
                    }
                    .toMap()
            if (parts.keys.size != 3) return ""
            return MessageDigest.getInstance("SHA-256")
                .digest(
                    parts
                        .toSortedMap()
                        .entries
                        .joinToString(";") { "${it.key}=${it.value}" }
                        .toByteArray()
                )
                .joinToString("") { "%02x".format(it) }
        }
    }
}

/** This interceptor also rechecks redirects; a grant never authorizes a different host. */
class Scoped115MediaInterceptor(private val currentCookie: () -> String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val auth = request.tag(MediaRequestAuth::class.java)
        val builder = request.newBuilder()
        val firstParty =
            request.url.isHttps &&
                (request.url.host == "115.com" || request.url.host.endsWith(".115.com"))
        if (auth != null && auth.permits(request.url, currentCookie()))
            builder.header("Cookie", auth.cookie)
        else if (!firstParty || auth != null) builder.removeHeader("Cookie")
        return chain.proceed(builder.build())
    }
}

class MediaCallFactory(private val client: OkHttpClient, private val auth: MediaRequestAuth?) :
    Call.Factory {
    override fun newCall(request: Request): Call =
        client.newCall(request.newBuilder().tag(MediaRequestAuth::class.java, auth).build())
}

/** MediaSession metadata carries only an opaque ID, never the user's Cookie. */
class MediaAuthRegistry {
    private val entries = LinkedHashMap<String, Pair<Long, MediaRequestAuth>>()

    @Synchronized
    fun put(auth: MediaRequestAuth?): String {
        if (auth == null) return ""
        val now = System.nanoTime()
        entries.entries.removeAll { now - it.value.first > 3_600_000_000_000L }
        while (entries.size >= 32) entries.remove(entries.keys.first())
        val id = UUID.randomUUID().toString()
        entries[id] = now to auth
        return id
    }

    @Synchronized
    fun get(id: String?): MediaRequestAuth? =
        entries[id]?.takeIf { System.nanoTime() - it.first <= 3_600_000_000_000L }?.second

    @Synchronized fun clear() = entries.clear()
}

fun Request.Builder.mediaSource(source: MediaSource): Request.Builder =
    url(source.url)
        .header("User-Agent", source.userAgent)
        .header("Referer", source.referer)
        .tag(MediaRequestAuth::class.java, source.mediaAuth)
