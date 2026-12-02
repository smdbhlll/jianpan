package dev.jianpan.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

class SessionStore(
    context: Context,
    val provider: CloudProvider = CloudProvider.BAIDU,
    storageName: String = "private_session",
) : CookieJar {
    private val prefs = context.getSharedPreferences(storageName, Context.MODE_PRIVATE)
    private val cookies = mutableListOf<Cookie>()
    private var loadFailure = false
    private var retired = false

    init {
        runCatching {
            val encoded = prefs.getString("encrypted", null) ?: return@runCatching
            val envelope = JSONObject(encoded)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(128, Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)),
            )
            val saved =
                JSONArray(
                    String(
                        cipher.doFinal(Base64.decode(envelope.getString("data"), Base64.NO_WRAP)),
                        Charsets.UTF_8,
                    )
                )
            for (i in 0 until saved.length()) {
                val j = saved.getJSONObject(i)
                Cookie.parse(
                        HttpUrl.Builder()
                            .scheme("https")
                            .host(j.getString("domain").trimStart('.'))
                            .build(),
                        j.getString("cookie"),
                    )
                    ?.let { cookies.add(it) }
            }
        }
            .onFailure {
                loadFailure = true
                prefs.edit().remove("encrypted").apply()
            }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("jianpan.cookies", null) as? SecretKey)?.let {
            return it
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            "jianpan.cookies",
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }
            .generateKey()
    }

    @Synchronized
    private fun persist() {
        check(prefs.edit().putString("encrypted", encryptedCookies(cookies)).commit()) {
            "无法保存登录状态"
        }
    }

    private fun encryptedCookies(values: List<Cookie>): String {
        val a = JSONArray()
        values
            .filter { it.expiresAt > System.currentTimeMillis() }
            .forEach { a.put(JSONObject().put("domain", it.domain).put("cookie", it.toString())) }
        val cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(a.toString().toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
    }

    @Synchronized
    fun exportLogin(name: String): SavedLoginAccount =
        SavedLoginAccount(
                provider,
                name.take(160),
                accountId(),
                cookies
                    .filter { it.expiresAt > System.currentTimeMillis() }
                    .map {
                        SavedLoginCookie(it.domain, it.toString())
                    },
            )
            .also { it.validatedCookies() }

    @Synchronized
    fun restoreLogin(account: SavedLoginAccount) {
        check(!retired) { "本机账号已删除" }
        require(account.provider == provider) { "备份网盘类型不匹配" }
        val restored = account.validatedCookies()
        val encrypted = encryptedCookies(restored)
        check(
            prefs
                .edit()
                .putString("encrypted", encrypted)
                .putString("account", account.accountId)
                .commit()
        ) {
            "无法保存导入的登录信息"
        }
        cookies.clear()
        cookies.addAll(restored)
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (retired || !cookieHost(url.host)) return
        cookies.forEach { c ->
            this.cookies.removeAll {
                it.name == c.name && it.domain == c.domain && it.path == c.path
            }
            this.cookies.add(c)
        }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        if (url.isHttps && cookieHost(url.host))
            cookies
                .filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
                .sortedWith(
                    compareByDescending<Cookie> { it.path.length }
                        .thenByDescending { it.domain.length }
                )
                .distinctBy { it.name }
        else emptyList()

    @Synchronized
    fun importCookie(raw: String) {
        check(!retired) { "本机账号已删除" }
        val text = raw.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
        val parsed =
            text.split(';').mapNotNull { part ->
                val p = part.trim().split('=', limit = 2)
                if (
                    p.size == 2 &&
                        p[0].matches(Regex("[A-Za-z0-9_-]+")) &&
                        p[1].isNotBlank() &&
                        p[1].none { it == '\n' || it == '\r' }
                )
                    p[0] to p[1].trim('"')
                else null
            }
        val unique = parsed.distinctBy { it.first }
        if (provider == CloudProvider.CLOUD115) {
            require(
                listOf("UID", "CID", "SEID").all { field -> unique.any { it.first == field } }
            ) {
                "115 CK 需包含 UID、CID、SEID，请粘贴完整 Cookie"
            }
        } else require(unique.any { it.first == "BDUSS" }) { "CK 需包含 BDUSS；建议粘贴网盘页面的完整 Cookie" }
        cookies.clear()
        prefs.edit().remove("account").commit()
        for (domain in
            (if (provider == CloudProvider.CLOUD115) listOf("115.com")
            else listOf("baidu.com", "baidupcs.com"))) for ((name, value) in unique) {
            cookies.add(
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(domain)
                    .path("/")
                    .secure()
                    .httpOnly()
                    .expiresAt(System.currentTimeMillis() + 365L * 86400_000)
                    .build()
            )
        }
        persist()
    }

    @Synchronized
    fun bindAccount(uk: String) {
        check(!retired) { "本机账号已删除" }
        require(uk.isNotBlank()) { "无法确认账号标识，请重新登录" }
        prefs
            .edit()
            .putString(
                "account",
                java.security.MessageDigest.getInstance("SHA-256")
                    .digest(uk.toByteArray())
                    .joinToString("") { "%02x".format(it) },
            )
            .commit()
    }

    fun accountId() = prefs.getString("account", "").orEmpty()

    /** Ignore responses that outlive removal and keep them from recreating this session. */
    @Synchronized
    fun retire() {
        check(prefs.edit().clear().commit()) { "无法清除登录信息" }
        cookies.clear()
        retired = true
    }

    @Synchronized
    fun clear() {
        cookies.clear()
        prefs.edit().clear().commit()
    }

    @Synchronized
    fun loggedIn() = cookies.any {
        it.name == (if (provider == CloudProvider.CLOUD115) "UID" else "BDUSS") &&
            it.expiresAt > System.currentTimeMillis()
    }

    fun header(host: String = "pan.baidu.com") =
        loadForRequest(HttpUrl.Builder().scheme("https").host(host).build()).joinToString("; ") {
            "${it.name}=${it.value}"
        }

    private fun cookieHost(h: String) =
        if (provider == CloudProvider.CLOUD115) h == "115.com" || h.endsWith(".115.com")
        else trustedHost(h)

    companion object {
        fun trustedHost(h: String) =
            listOf("baidu.com", "baidupcs.com").any { h == it || h.endsWith(".$it") }
    }
}
