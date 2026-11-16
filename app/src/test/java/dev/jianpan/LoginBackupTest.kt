package dev.jianpan

import dev.jianpan.core.*
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import okhttp3.Cookie
import org.junit.Assert.*
import org.junit.Test

class LoginBackupTest {
    private val password = "备份-password-123".toCharArray()

    private fun cookie(
        domain: String,
        name: String,
        value: String,
        hostOnly: Boolean = false,
    ): SavedLoginCookie {
        val builder =
            Cookie.Builder()
                .name(name)
                .value(value)
                .path("/")
                .secure()
                .httpOnly()
                .expiresAt(System.currentTimeMillis() + 365L * 86400_000)
        if (hostOnly) builder.hostOnlyDomain(domain) else builder.domain(domain)
        return SavedLoginCookie(domain, builder.build().toString())
    }

    private val baidu
        get() =
            SavedLoginAccount(
                CloudProvider.BAIDU,
                "百度测试账号",
                "a".repeat(64),
                listOf(
                    cookie("baidu.com", "BDUSS", "secret-baidu-login"),
                    cookie("pan.baidu.com", "BDUSS", "secret-host-login", true),
                    cookie("baidupcs.com", "BDUSS", "secret-pcs-login"),
                ),
            )

    private val cloud115
        get() =
            SavedLoginAccount(
                CloudProvider.CLOUD115,
                "115 测试账号",
                "b".repeat(64),
                listOf(
                    cookie("115.com", "UID", "123_fixture"),
                    cookie("115.com", "CID", "secret-cid"),
                    cookie("115.com", "SEID", "secret-seid"),
                ),
            )

    @Test
    fun bothProvidersRoundTripWithAccountIdentityAndCookieScopeIntact() {
        val input = listOf(baidu, cloud115)
        val decoded = LoginBackupCodec.decrypt(LoginBackupCodec.encrypt(input, password), password)
        assertEquals(input, decoded)
        assertEquals(input[0].validatedCookies(), decoded[0].validatedCookies())
        assertTrue(decoded[0].validatedCookies().single { it.domain == "pan.baidu.com" }.hostOnly)
        assertEquals(input[1].fingerprint(), decoded[1].fingerprint())
    }

    @Test
    fun repeatedExportsAreRandomizedAndContainNoPlaintextLoginOrAccountName() {
        val accounts = listOf(baidu, cloud115)
        val first = LoginBackupCodec.encrypt(accounts, password)
        val second = LoginBackupCodec.encrypt(accounts, password)
        assertFalse(first.contentEquals(second))
        val text = String(first, Charsets.ISO_8859_1)
        for (secret in listOf("secret-baidu-login", "secret-cid", "secret-seid", "BDUSS", "CID")) {
            assertFalse(text.contains(secret))
        }
        assertFalse(
            first.toList().windowed("百度测试账号".toByteArray().size).any {
                it == "百度测试账号".toByteArray().toList()
            }
        )
    }

    @Test
    fun wrongPasswordAndTamperedSaltNonceOrCiphertextFailAuthentication() {
        val encoded = LoginBackupCodec.encrypt(listOf(baidu), password)
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.decrypt(encoded, "wrong-password".toCharArray())
        }
        for (index in listOf(12, 28, encoded.lastIndex)) {
            val changed = encoded.copyOf()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            val failure =
                assertThrows(IllegalArgumentException::class.java) {
                    LoginBackupCodec.decrypt(changed, password)
                }
            assertEquals("密码错误或备份文件已损坏", failure.message)
        }
    }

    @Test
    fun unsupportedHeadersAndExcessiveKdfWorkAreRejectedBeforeDecryption() {
        val encoded = LoginBackupCodec.encrypt(listOf(baidu), password)
        val badVersion = encoded.copyOf().also { it[7] = '9'.code.toByte() }
        val badIterations = encoded.copyOf().also { ByteBuffer.wrap(it).putInt(8, Int.MAX_VALUE) }
        for (bad in listOf(badVersion, badIterations, encoded.copyOf(10))) {
            assertThrows(IllegalArgumentException::class.java) {
                LoginBackupCodec.decrypt(bad, password)
            }
        }
    }

    @Test
    fun weakPasswordsEmptyBackupsAndTooManyAccountsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.encrypt(listOf(baidu), "short".toCharArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.encrypt(emptyList(), password)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.encrypt(List(LoginBackupCodec.MAX_ACCOUNTS + 1) { baidu }, password)
        }
    }

    @Test
    fun ForeignCookieDomainsAndMismatchedCookieDomainAttributesAreRejected() {
        val badAccounts =
            listOf(
                baidu.copy(cookies = listOf(cookie("evil.example", "BDUSS", "fake"))),
                baidu.copy(
                    cookies =
                        listOf(
                            SavedLoginCookie("baidu.com", "BDUSS=fake; Domain=evil.example; Secure")
                        )
                ),
                cloud115.copy(cookies = cloud115.cookies + cookie("baidu.com", "BDUSS", "fake")),
            )
        for (bad in badAccounts) assertThrows(IllegalArgumentException::class.java) {
            bad.validatedCookies()
        }
    }

    @Test
    fun expiredOrIncompleteLoginCannotBeImportedAsAnActiveAccount() {
        val expired =
            SavedLoginCookie("baidu.com", "BDUSS=expired; Max-Age=0; Domain=baidu.com; Secure")
        assertThrows(IllegalArgumentException::class.java) {
            baidu.copy(cookies = listOf(expired)).validatedCookies()
        }
        assertThrows(IllegalArgumentException::class.java) {
            cloud115.copy(cookies = cloud115.cookies.dropLast(1)).validatedCookies()
        }
        assertThrows(IllegalArgumentException::class.java) {
            baidu.copy(accountId = "invalid").validatedCookies()
        }
    }

    @Test
    fun documentInputIsBoundedBeforeParsingOrKeyDerivation() {
        val small = ByteArray(100) { it.toByte() }
        assertArrayEquals(small, LoginBackupCodec.readFile(ByteArrayInputStream(small)))
        assertThrows(IllegalArgumentException::class.java) {
            LoginBackupCodec.readFile(
                ByteArrayInputStream(ByteArray(LoginBackupCodec.MAX_FILE_BYTES + 1))
            )
        }
    }
}
