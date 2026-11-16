package dev.jianpan.core

import dev.jianpan.CloudApp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LoginImportResult(val added: Int, val skipped: Int)

/** Sessions are staged under fresh IDs and only published after every account is valid. */
class LoginBackupRepository(private val app: CloudApp) {
    private val gate = Mutex()

    suspend fun snapshot(): List<SavedLoginAccount> = gate.withLock {
        withContext(Dispatchers.IO) {
            app.profiles.entries
                .mapNotNull { profile ->
                    app.storedSession(profile).takeIf { it.loggedIn() }?.exportLogin(profile.name)
                }
                .also {
                    require(it.isNotEmpty()) { "暂无已登录账号可导出" }
                    require(it.size <= LoginBackupCodec.MAX_ACCOUNTS) { "可导出账号数量超过上限" }
                }
        }
    }

    suspend fun restore(accounts: List<SavedLoginAccount>): LoginImportResult = gate.withLock {
        val staged = mutableListOf<AccountProfile>()
        var published = false
        try {
            val skipped =
                withContext(Dispatchers.IO) {
                    require(accounts.size in 1..LoginBackupCodec.MAX_ACCOUNTS) { "备份账号数量无效" }
                    // Validate the entire payload before any persistent write.
                    accounts.forEach { it.validatedCookies() }
                    val identities = mutableSetOf<String>()
                    val fingerprints = mutableSetOf<String>()
                    fun remember(account: SavedLoginAccount) {
                        if (account.accountId.isNotEmpty())
                            identities.add("${account.provider.id}:${account.accountId}")
                        fingerprints.add("${account.provider.id}:${account.fingerprint()}")
                    }
                    app.profiles.entries.forEach { profile ->
                        val session = app.storedSession(profile)
                        if (session.loggedIn())
                            runCatching { session.exportLogin(profile.name) }
                                .getOrNull()
                                ?.let(::remember)
                    }
                    var duplicates = 0
                    accounts.forEach { account ->
                        val identity = "${account.provider.id}:${account.accountId}"
                        val fingerprint = "${account.provider.id}:${account.fingerprint()}"
                        if (
                            (account.accountId.isNotEmpty() && identity in identities) ||
                                fingerprint in fingerprints
                        ) {
                            duplicates++
                        } else {
                            val profile =
                                AccountProfile(
                                    UUID.randomUUID().toString(),
                                    account.provider,
                                    account.name.ifBlank { account.provider.label },
                                )
                            staged.add(profile)
                            SessionStore(app, profile.provider, profile.sessionStorage)
                                .restoreLogin(account)
                            remember(account)
                        }
                    }
                    duplicates
                }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (staged.isNotEmpty()) app.profiles.appendImported(staged)
                published = true
            }
            LoginImportResult(staged.size, skipped)
        } finally {
            if (!published)
                withContext(NonCancellable + Dispatchers.IO) {
                    staged.forEach { app.deleteSharedPreferences(it.sessionStorage) }
                }
        }
    }
}
