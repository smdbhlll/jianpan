package dev.jianpan

import dev.jianpan.core.AccountProfile
import dev.jianpan.core.CloudApi
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.SessionStore
import okhttp3.OkHttpClient

internal class LinkedDrive(
    val profile: AccountProfile,
    val owner: String,
    val session: SessionStore,
    val client: OkHttpClient,
    val api: CloudApi,
) {
    fun valid() = session.loggedIn() && session.accountId() == owner
}

internal fun CloudApp.preferred(provider: CloudProvider): AccountProfile? {
    val entries = profiles.entries.filter { it.provider == provider }
    val preferred = profile.takeIf { it.provider == provider } ?: profiles.lastFor(provider)
    return preferred?.takeIf { storedSession(it).loggedIn() }
        ?: entries.firstOrNull { storedSession(it).loggedIn() } ?: preferred ?: entries.firstOrNull()
}
