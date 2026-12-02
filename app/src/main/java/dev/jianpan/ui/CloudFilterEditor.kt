package dev.jianpan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun CloudFilterSettings(model: CloudModel, saved: () -> Unit) {
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    var draft by
        rememberSaveable(owner) {
            mutableStateOf(model.app.cloudDownloadDefaults.filter(owner).json().toString())
        }
    val filter = remember(draft) { MagnetFileFilter.from(JSONObject(draft)) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    CloudFilterEditor(
        filter,
        !saving,
        {
            draft = it.json().toString()
            error = ""
        },
    ) {
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    check(
                        owner.isNotBlank() &&
                            owner == model.app.session.accountId() &&
                            profile == model.app.profile.id
                    ) {
                        "账号已变化，请重新打开过滤设置"
                    }
                    model.app.cloudDownloadDefaults.setFilter(owner, filter)
                }
                saved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "过滤设置保存失败"
            } finally {
                saving = false
            }
        }
    }
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun CloudToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
internal fun CloudFilterEditor(
    filter: MagnetFileFilter,
    enabled: Boolean,
    change: (MagnetFileFilter) -> Unit,
    save: () -> Unit,
) {
    val errors = remember(filter) { filter.errors() }
    CloudToggleRow("启用文件过滤", filter.enabled, enabled) {
        change(filter.copy(enabled = it))
    }
    if (filter.enabled) {
        Box {
            var menu by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { menu = true },
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("过滤时机：" + if (filter.beforeDownload) "下载前精确过滤" else "离线完成后整理")
            }
            CloudDropdownMenu(menu, { menu = false }) {
                CloudMenuChoice("离线完成后整理", !filter.beforeDownload) {
                    change(filter.copy(beforeDownload = false))
                    menu = false
                }
                CloudMenuChoice("下载前精确过滤", filter.beforeDownload) {
                    change(filter.copy(beforeDownload = true))
                    menu = false
                }
            }
        }
        Text(
            if (filter.beforeDownload) "先读取文件清单再提交，可能需要等待解析。"
            else "先提交全部文件，完成后在独立子目录内整理；不匹配文件移入回收站。",
            style = MaterialTheme.typography.bodySmall,
            color = CloudMuted,
        )
        Text(
            "按单个文件筛选，所有已填条件同时满足才会保留。",
            style = MaterialTheme.typography.bodySmall,
            color = CloudMuted,
        )
        fun message(key: String, fallback: String) = errors[key] ?: fallback
        CloudTextField(
            filter.include,
            { change(filter.copy(include = it)) },
            Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("包含关键词") },
            supportingText = { Text(message("keywords", "逗号分隔，命中任一；忽略大小写")) },
            isError = errors.containsKey("keywords"),
            maxLines = 3,
        )
        CloudTextField(
            filter.exclude,
            { change(filter.copy(exclude = it)) },
            Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = enabled,
            label = { Text("排除关键词") },
            supportingText = { Text("命中任一即排除，例如 sample, 预告") },
            maxLines = 3,
        )
        CloudTextField(
            filter.regex,
            { change(filter.copy(regex = it)) },
            Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = enabled,
            label = { Text("文件名正则") },
            supportingText = { Text(message("regex", "留空不限；默认忽略大小写")) },
            isError = errors.containsKey("regex"),
            maxLines = 3,
        )
        Box {
            var menu by remember { mutableStateOf(false) }
            TextButton(onClick = { menu = true }, enabled = enabled) {
                Text(if (filter.excludeRegex) "正则：排除匹配" else "正则：保留匹配")
            }
            CloudDropdownMenu(menu, { menu = false }) {
                CloudMenuChoice("保留匹配", !filter.excludeRegex) {
                    change(filter.copy(excludeRegex = false))
                    menu = false
                }
                CloudMenuChoice("排除匹配", filter.excludeRegex) {
                    change(filter.copy(excludeRegex = true))
                    menu = false
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CloudTextField(
                filter.min,
                { change(filter.copy(min = it)) },
                Modifier.weight(1f),
                enabled = enabled,
                label = { Text("最小大小") },
                singleLine = true,
                isError = errors.containsKey("min"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            CloudTextField(
                filter.max,
                { change(filter.copy(max = it)) },
                Modifier.weight(1f),
                enabled = enabled,
                label = { Text("最大大小") },
                singleLine = true,
                isError = errors.containsKey("max"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        (errors["min"] ?: errors["max"])?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Box {
            var menu by remember { mutableStateOf(false) }
            TextButton(onClick = { menu = true }, enabled = enabled) {
                Text("大小单位：${filter.unit} · 留空不限")
            }
            CloudDropdownMenu(menu, { menu = false }) {
                listOf("MB", "GB").forEach { unit ->
                    CloudMenuChoice(unit, filter.unit == unit) {
                        change(filter.copy(unit = unit))
                        menu = false
                    }
                }
            }
        }
        Box {
            var menu by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { menu = true },
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "文件类型：" +
                        if (filter.types.isEmpty())
                            (if (filter.extensionSet().isEmpty()) "全部" else "自定义")
                        else filter.types.joinToString("、") { it.label }
                )
            }
            CloudDropdownMenu(menu, { menu = false }) {
                CloudMenuNote("多选文件类型")
                CloudMenuChoice("全部类型", filter.types.isEmpty() && filter.extensions.isBlank()) {
                    change(filter.copy(types = emptySet(), extensions = ""))
                    menu = false
                }
                MagnetFileType.entries.forEach { type ->
                    CloudMenuChoice(type.label, type in filter.types) {
                        change(
                            filter.copy(
                                types =
                                    if (type in filter.types) filter.types - type
                                    else filter.types + type
                            )
                        )
                    }
                }
            }
        }
        CloudTextField(
            filter.extensions,
            { change(filter.copy(extensions = it)) },
            Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = enabled,
            label = { Text("自定义扩展名") },
            supportingText = { Text(message("extensions", "逗号分隔；与已选类型合并，例如 mkv, srt")) },
            isError = errors.containsKey("extensions"),
            maxLines = 2,
        )
    }
    FilledTonalButton(
        onClick = save,
        enabled = enabled && (!filter.enabled || errors.isEmpty()),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Text("保存过滤设置")
    }
}
