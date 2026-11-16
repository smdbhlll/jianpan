package dev.jianpan.core

import android.content.Context
import androidx.compose.runtime.*
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class CloudProvider(val id: String, val label: String) {
    BAIDU("baidu", "百度网盘"),
    CLOUD115("115", "115 网盘");

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: BAIDU
    }
}

data class AccountProfile(
    val id: String,
    val provider: CloudProvider,
    val name: String = "未登录",
) {
    val sessionStorage
        get() = if (id == "baidu") "private_session" else "session_$id"

    val settingsStorage
        get() = if (id == "baidu") "settings" else "settings_$id"
}

/** Only account labels live here. Each profile has its own encrypted SessionStore. */
class AccountProfiles(context: Context) {
    private val prefs = context.getSharedPreferences("account_profiles", 0)
    var entries by mutableStateOf(read())
        private set

    var activeId by
        mutableStateOf(
            prefs.getString("active", "baidu").orEmpty().takeIf { id ->
                entries.any { it.id == id }
            } ?: entries.first().id
        )
        private set

    val active
        get() = entries.firstOrNull { it.id == activeId } ?: entries.first()

    private fun read(): List<AccountProfile> = runCatching {
        val data = JSONArray(prefs.getString("profiles", "[]"))
        (0 until data.length())
            .map { i ->
                val p = data.getJSONObject(i)
                AccountProfile(
                    p.getString("id"),
                    CloudProvider.from(p.getString("provider")),
                    p.optString("name", "未登录"),
                )
            }
            .distinctBy { it.id }
            .filter { it.id.matches(Regex("[A-Za-z0-9_-]+")) }
    }
        .getOrDefault(emptyList())
        .let { saved ->
            if (saved.isEmpty())
                listOf(
                    AccountProfile("baidu", CloudProvider.BAIDU),
                    AccountProfile("115", CloudProvider.CLOUD115),
                )
            else saved
        }

    fun select(id: String) {
        require(entries.any { it.id == id }) { "账号不存在" }
        activeId = id
        prefs.edit().putString("active", id).putString("last_${active.provider.id}", id).commit()
    }

    fun lastFor(provider: CloudProvider) = entries.firstOrNull {
        it.id == prefs.getString("last_${provider.id}", null) && it.provider == provider
    }

    fun add(provider: CloudProvider): AccountProfile {
        val profile = AccountProfile(UUID.randomUUID().toString(), provider)
        entries = entries + profile
        persist()
        return profile
    }

    fun rename(id: String, name: String) {
        entries = entries.map { if (it.id == id) it.copy(name = name) else it }
        persist()
    }

    fun appendImported(accounts: List<AccountProfile>) {
        val updated = entries + accounts
        require(updated.distinctBy { it.id }.size == updated.size) { "导入账号标识重复" }
        check(prefs.edit().putString("profiles", encode(updated)).commit()) { "无法保存导入的账号" }
        entries = updated
    }

    fun remove(id: String) {
        require(id != active.id) { "请先切换到其他账号" }
        entries = entries.filterNot { it.id == id }
        persist()
    }

    private fun persist() {
        prefs
            .edit()
            .putString(
                "profiles",
                encode(entries),
            )
            .commit()
    }

    private fun encode(values: List<AccountProfile>): String =
        JSONArray(
                values.map {
                    JSONObject()
                        .put("id", it.id)
                        .put("provider", it.provider.id)
                        .put("name", it.name)
                }
            )
            .toString()
}
