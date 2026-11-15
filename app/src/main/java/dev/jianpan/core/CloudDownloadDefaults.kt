package dev.jianpan.core

import android.content.Context
import androidx.compose.runtime.*
import org.json.JSONObject

data class CloudDestination(val path: String, val label: String)

/** Directory IDs belong to one account and must never carry over to another account. */
class CloudDownloadDefaults(context: Context) {
    private val prefs = context.getSharedPreferences("cloudDownloadDefaults", Context.MODE_PRIVATE)
    private var revision by mutableIntStateOf(0)

    fun get(owner: String): CloudDestination? {
        revision
        if (owner.isBlank()) return null
        return runCatching {
            val value = JSONObject(prefs.getString(owner, null) ?: return null)
            CloudDestination(cloudPath(value.getString("path")), value.getString("label"))
        }
            .getOrNull()
    }

    fun filter(owner: String): MagnetFileFilter {
        revision
        if (owner.isBlank()) return MagnetFileFilter()
        return runCatching {
                MagnetFileFilter.from(JSONObject(prefs.getString("filter:$owner", "{}")!!))
            }
            .getOrDefault(MagnetFileFilter())
    }

    fun setFilter(owner: String, filter: MagnetFileFilter) {
        require(owner.isNotBlank())
        if (filter.enabled) filter.validate()
        check(prefs.edit().putString("filter:$owner", filter.json().toString()).commit()) {
            "过滤规则保存失败"
        }
        revision++
    }

    fun set(owner: String, path: String, label: String) {
        require(owner.isNotBlank()) { "请先登录 115" }
        val valid = cloudPath(path)
        val value = JSONObject().put("path", valid).put("label", label.ifBlank { valid })
        check(prefs.edit().putString(owner, value.toString()).commit()) { "默认云下载目录保存失败" }
        revision++
    }
}
