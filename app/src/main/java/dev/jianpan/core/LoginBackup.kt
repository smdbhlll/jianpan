package dev.jianpan.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.Cookie
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

data class SavedLoginCookie(val domain: String, val value: String) {
    override fun toString() = "SavedLoginCookie(redacted)"
}

data class SavedLoginAccount(
    val provider: CloudProvider,
    val name: String,
    val accountId: String,
    val cookies: List<SavedLoginCookie>,
) {
    override fun toString() = "SavedLoginAccount(${provider.id}, ${cookies.size} cookies)"

    fun validatedCookies(now: Long = System.currentTimeMillis()): List<Cookie> {
        require(
            name.length <= 160 && (accountId.isEmpty() || accountId.matches(Regex("[a-f0-9]{64}")))
        ) {
            "备份账号资料无效"
        }
        require(cookies.size in 1..256) { "备份登录信息无效" }
        val parsed =
            cookies
                .map { saved ->
                    require(saved.domain.length in 1..253 && saved.value.length in 1..16384) {
                        "备份登录信息无效"
                    }
                    val domain = saved.domain.trimStart('.').lowercase()
                    val trusted =
                        if (provider == CloudProvider.CLOUD115)
                            domain == "115.com" || domain.endsWith(".115.com")
                        else SessionStore.trustedHost(domain)
                    require(trusted) { "备份包含不属于该网盘的登录信息" }
                    val url = HttpUrl.Builder().scheme("https").host(domain).build()
                    Cookie.parse(url, saved.value) ?: throw IllegalArgumentException("备份登录信息无效")
                }
                .filter { it.expiresAt > now }
        val required =
            if (provider == CloudProvider.CLOUD115) setOf("UID", "CID", "SEID") else setOf("BDUSS")
        require(required.all { name -> parsed.any { it.name == name && it.value.isNotBlank() } }) {
            "备份中的登录信息不完整或已过期，请重新登录"
        }
        require(parsed.distinctBy { Triple(it.name, it.domain, it.path) }.size == parsed.size) {
            "备份登录信息重复"
        }
        return parsed
    }

    fun fingerprint(): String {
        val canonical = validatedCookies().map { "${it.domain}\n$it" }.sorted().joinToString("\n")
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

/** Portable authenticated encryption. No plaintext file, Android key or password is exported. */
object LoginBackupCodec {
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    const val MAX_ACCOUNTS = 50
    private const val MAX_PLAIN_BYTES = 1024 * 1024
    private const val ITERATIONS = 310_000
    private val magic = "JPLBACK1".toByteArray(Charsets.US_ASCII)
    private const val HEADER_BYTES = 8 + 4 + 16 + 12
    private val random = SecureRandom()

    fun validatePassword(password: CharArray) {
        require(password.size in 8..256) { "备份密码需为 8 至 256 个字符" }
    }

    fun encrypt(accounts: List<SavedLoginAccount>, password: CharArray): ByteArray {
        validatePassword(password)
        require(accounts.size in 1..MAX_ACCOUNTS) { "可备份账号数量需为 1 至 $MAX_ACCOUNTS 个" }
        accounts.forEach { it.validatedCookies() }
        val records =
            JSONArray(
                accounts.map { account ->
                    JSONObject()
                        .put("provider", account.provider.id)
                        .put("name", account.name)
                        .put("accountId", account.accountId)
                        .put(
                            "cookies",
                            JSONArray(
                                account.cookies.map {
                                    JSONObject().put("domain", it.domain).put("cookie", it.value)
                                }
                            ),
                        )
                }
            )
        val plain =
            JSONObject()
                .put("version", 1)
                .put("accounts", records)
                .toString()
                .toByteArray(Charsets.UTF_8)
        require(plain.size <= MAX_PLAIN_BYTES) { "登录备份内容过大" }
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val header =
            ByteBuffer.allocate(HEADER_BYTES)
                .put(magic)
                .putInt(ITERATIONS)
                .put(salt)
                .put(nonce)
                .array()
        val key = derive(password, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce),
            )
            cipher.updateAAD(header)
            header + cipher.doFinal(plain)
        } finally {
            key.fill(0)
            plain.fill(0)
        }
    }

    fun decrypt(encoded: ByteArray, password: CharArray): List<SavedLoginAccount> {
        validatePassword(password)
        require(encoded.size in (HEADER_BYTES + 16 + 2)..MAX_FILE_BYTES) { "备份文件大小无效" }
        val buffer = ByteBuffer.wrap(encoded)
        val signature = ByteArray(8).also(buffer::get)
        require(signature.contentEquals(magic) && buffer.int == ITERATIONS) { "不是支持的简盘登录备份文件" }
        val salt = ByteArray(16).also(buffer::get)
        val nonce = ByteArray(12).also(buffer::get)
        val key = derive(password, salt)
        val plain =
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(128, nonce),
                )
                cipher.updateAAD(encoded, 0, HEADER_BYTES)
                cipher.doFinal(encoded, HEADER_BYTES, encoded.size - HEADER_BYTES)
            } catch (e: AEADBadTagException) {
                throw IllegalArgumentException("密码错误或备份文件已损坏")
            } finally {
                key.fill(0)
            }
        return try {
            require(plain.size <= MAX_PLAIN_BYTES) { "登录备份内容过大" }
            val payload = JSONObject(String(plain, Charsets.UTF_8))
            require(payload.getInt("version") == 1) { "不支持的登录备份版本" }
            val accounts = payload.getJSONArray("accounts")
            require(accounts.length() in 1..MAX_ACCOUNTS) { "备份账号数量无效" }
            (0 until accounts.length()).map { index ->
                val record = accounts.getJSONObject(index)
                val provider =
                    CloudProvider.entries.firstOrNull { it.id == record.getString("provider") }
                        ?: throw IllegalArgumentException("备份包含不支持的网盘")
                val cookies = record.getJSONArray("cookies")
                require(cookies.length() in 1..256) { "备份登录信息无效" }
                SavedLoginAccount(
                        provider,
                        record.getString("name"),
                        record.getString("accountId"),
                        (0 until cookies.length()).map {
                            val cookie = cookies.getJSONObject(it)
                            SavedLoginCookie(cookie.getString("domain"), cookie.getString("cookie"))
                        },
                    )
                    .also { it.validatedCookies() }
            }
        } finally {
            plain.fill(0)
        }
    }

    fun readFile(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_FILE_BYTES) { "备份文件过大" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
