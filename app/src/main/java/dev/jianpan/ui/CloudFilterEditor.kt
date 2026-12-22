package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import dev.jianpan.ActionButton
import dev.jianpan.CloudColors
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuNote
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudSwitch
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTextField
import dev.jianpan.CloudType
import dev.jianpan.core.MagnetFileFilter
import dev.jianpan.core.MagnetFileType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun CloudFilterSettings(model: CloudModel, saved: () -> Unit) {
    val owner = model.app.session.accountId()
    val profile = model.app.profile.id
    var draft by rememberSaveable(owner) {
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
                            profile == model.app.profile.id,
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
    if (error.isNotBlank()) Text(error, color = CloudRed, style = CloudType.bodySmall)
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
            .padding(vertical = CloudSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        Text(label, Modifier.weight(1f), style = CloudType.bodyMedium, color = CloudColors.primary)
        CloudSwitch(checked, enabled)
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
            ActionButton(
                secondary = true,
                onClick = { menu = true },
                enabled = enabled,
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
            style = CloudType.bodySmall,
            color = CloudMuted,
        )
        Text(
            "按单个文件筛选，所有已填条件同时满足才会保留。",
            style = CloudType.bodySmall,
            color = CloudMuted,
        )
        fun message(key: String, fallback: String) = errors[key] ?: fallback
        CloudTextField(
            filter.include,
            { change(filter.copy(include = it)) },
            Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("包含关键词", style = CloudType.bodySmall) },
            supportingText = { Text(message("keywords", "逗号分隔，命中任一；忽略大小写"), style = CloudType.bodySmall) },
            isError = errors.containsKey("keywords"),
            maxLines = 3,
        )
        CloudTextField(
            filter.exclude,
            { change(filter.copy(exclude = it)) },
            Modifier.fillMaxWidth().padding(top = CloudSpacing.sm),
            enabled = enabled,
            label = { Text("排除关键词", style = CloudType.bodySmall) },
            supportingText = { Text("命中任一即排除，例如 sample, 预告", style = CloudType.bodySmall) },
            maxLines = 3,
        )
        CloudTextField(
            filter.regex,
            { change(filter.copy(regex = it)) },
            Modifier.fillMaxWidth().padding(top = CloudSpacing.sm),
            enabled = enabled,
            label = { Text("文件名正则", style = CloudType.bodySmall) },
            supportingText = { Text(message("regex", "留空不限；默认忽略大小写"), style = CloudType.bodySmall) },
            isError = errors.containsKey("regex"),
            maxLines = 3,
        )
        Box {
            var menu by remember { mutableStateOf(false) }
            CloudTextButton(onClick = { menu = true }, enabled = enabled) {
                Text(if (filter.excludeRegex) "正则：排除匹配" else "正则：保留匹配", style = CloudType.labelMedium)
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
        Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
            CloudTextField(
                filter.min,
                { change(filter.copy(min = it)) },
                Modifier.weight(1f),
                enabled = enabled,
                label = { Text("最小大小", style = CloudType.bodySmall) },
                singleLine = true,
                isError = errors.containsKey("min"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            CloudTextField(
                filter.max,
                { change(filter.copy(max = it)) },
                Modifier.weight(1f),
                enabled = enabled,
                label = { Text("最大大小", style = CloudType.bodySmall) },
                singleLine = true,
                isError = errors.containsKey("max"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        (errors["min"] ?: errors["max"])?.let {
            Text(it, color = CloudRed, style = CloudType.bodySmall)
        }
        Box {
            var menu by remember { mutableStateOf(false) }
            CloudTextButton(onClick = { menu = true }, enabled = enabled) {
                Text("大小单位：${filter.unit} · 留空不限", style = CloudType.labelMedium)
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
            ActionButton(
                secondary = true,
                onClick = { menu = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "文件类型：" +
                        if (filter.types.isEmpty())
                            (if (filter.extensionSet().isEmpty()) "全部" else "自定义")
                        else filter.types.joinToString("、") { it.label },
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
                                types = if (type in filter.types) filter.types - type else filter.types + type,
                            ),
                        )
                    }
                }
            }
        }
        CloudTextField(
            filter.extensions,
            { change(filter.copy(extensions = it)) },
            Modifier.fillMaxWidth().padding(top = CloudSpacing.sm),
            enabled = enabled,
            label = { Text("自定义扩展名", style = CloudType.bodySmall) },
            supportingText = { Text(message("extensions", "逗号分隔；与已选类型合并，例如 mkv, srt"), style = CloudType.bodySmall) },
            isError = errors.containsKey("extensions"),
            maxLines = 2,
        )
    }
    ActionButton(
        onClick = save,
        enabled = enabled && (!filter.enabled || errors.isEmpty()),
        modifier = Modifier.fillMaxWidth().padding(top = CloudSpacing.xs),
    ) {
        Text("保存过滤设置")
    }
}
