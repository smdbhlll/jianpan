package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.ActionButton
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudChip
import dev.jianpan.CloudColors
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudIcon
import dev.jianpan.CloudInsetDivider
import dev.jianpan.CloudMenuBack
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuLink
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTextField
import dev.jianpan.CloudType
import dev.jianpan.LocalClearance
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.cloudSquircle
import dev.jianpan.core.MagnetDateRange
import dev.jianpan.core.MagnetSizeRange
import dev.jianpan.core.MagnetSortMode
import dev.jianpan.core.MagnetSource
import dev.jianpan.loadingPulse
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun ResourceSearchControls(resources: ResourceSearchState, state: MagnetSearchState) {
    val keyboard = LocalSoftwareKeyboardController.current
    fun search() {
        keyboard?.hide()
        resources.submit(state.query)
        state.submit(true)
    }
    with(state) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg).padding(bottom = CloudSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
        ) {
            CloudTextField(
                value = query,
                onValueChange = { query = it.take(200) },
                placeholder = { Text("搜索网盘分享或磁力关键词", style = CloudType.bodyMedium) },
                trailingIcon = {
                    IconButton(
                        onClick = { search() },
                        enabled = query.isNotBlank(),
                        modifier = Modifier.semantics {
                            contentDescription = if (resources.tab == ResourceTab.MAGNET) "搜索磁力" else "搜索资源"
                        },
                    ) {
                        CloudIcon(
                            "search",
                            if (query.isNotBlank()) CloudBlue else CloudMuted,
                            CloudSpacing.inset,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                val magnet = resources.tab == ResourceTab.MAGNET
                CloudChip(ResourceTab.SHARES.label, !magnet) {
                    keyboard?.hide()
                    resources.tab = ResourceTab.SHARES
                }
                Box {
                    var sources by remember(magnet) { mutableStateOf(false) }
                    CloudChip(
                        label = if (magnet) "${ResourceTab.MAGNET.label} · ${source.label}" else ResourceTab.MAGNET.label,
                        selected = magnet,
                        trailingIcon = if (magnet) "down" else null,
                        modifier = Modifier.semantics { if (magnet) stateDescription = "当前站点：${source.label}" },
                    ) {
                        keyboard?.hide()
                        if (magnet) sources = true else resources.tab = ResourceTab.MAGNET
                    }
                    CloudDropdownMenu(expanded = sources, onDismissRequest = { sources = false }) {
                        MagnetSource.entries.forEach { item ->
                            CloudMenuChoice(item.label, source == item) {
                                sources = false
                                state.changeSource(item)
                            }
                        }
                    }
                }
                if (magnet) {
                    Spacer(Modifier.weight(1f))
                    MagnetFilterMenu(state) { keyboard?.hide() }
                }
            }
        }
    }
}

@Composable
private fun MagnetFilterMenu(state: MagnetSearchState, hideKeyboard: () -> Unit) {
    var filters by remember { mutableStateOf(false) }
    var filterPage by remember { mutableStateOf<String?>(null) }
    with(state) {
        Box {
            CloudChip("筛选", filtersActive, leadingIcon = "filter") {
                hideKeyboard()
                filterPage = null
                filters = true
            }
            CloudDropdownMenu(
                expanded = filters,
                onDismissRequest = { filters = false },
                pageKey = filterPage,
                alignment = PopupPositionProvider.Align.End,
            ) {
                if (filterPage != null) CloudMenuBack(filterPage!!) { filterPage = null }
                when (filterPage) {
                    "排序" ->
                        MagnetFilterOptions(MagnetSortMode.entries, sortMode, { it.label }) {
                            sortMode = it
                            filterPage = null
                        }
                    "更新日期" ->
                        MagnetFilterOptions(MagnetDateRange.entries, dateRange, { it.label }) {
                            dateRange = it
                            filterPage = null
                        }
                    "文件大小" ->
                        MagnetFilterOptions(MagnetSizeRange.entries, sizeRange, { it.label }) {
                            sizeRange = it
                            filterPage = null
                        }
                    else -> {
                        CloudMenuLink("排序", sortMode.label) { filterPage = "排序" }
                        CloudMenuLink("更新日期", dateRange.label) { filterPage = "更新日期" }
                        CloudMenuLink("文件大小", sizeRange.label) { filterPage = "文件大小" }
                        CloudInsetDivider(startIndent = CloudSpacing.lg)
                        CloudMenuChoice("重置筛选", false) { resetFilters() }
                    }
                }
            }
        }
    }
}

@Composable
fun MagnetSearchScreen(state: MagnetSearchState, save: (String) -> Unit) {
    val context = LocalContext.current
    val topPadding = LocalTopBarPadding.current
    with(state) {
        val visible = visibleResults
        Column(Modifier.fillMaxSize().imePadding().loadingPulse(busy)) {
            LazyColumn(
                Modifier.weight(1f).cloudScrollPhysics(LocalPageScrollBehavior.current),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    start = CloudSpacing.lg,
                    end = CloudSpacing.lg,
                    top = topPadding + CloudSpacing.xs,
                    bottom = LocalClearance.current,
                ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                item("summary", "summary") {
                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact)) {
                        if (submitted.isNotBlank() || busy) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                            ) {
                                Text(
                                    if (submitted.isNotBlank())
                                        "$submitted · ${source.label} · 显示 ${visible.size} / 已加载 ${results.size} 条"
                                    else "正在搜索 ${source.label}…",
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                    modifier = Modifier.weight(1f),
                                )
                                if (busy) {
                                    ActionButton(onClick = state::cancel, secondary = true, compact = true) {
                                        Text("取消", style = CloudType.labelSmall)
                                    }
                                }
                            }
                        }
                        if (filtersActive) {
                            Text(
                                "仅筛选已加载结果；缺少对应日期或大小的结果不参与该项筛选。",
                                style = CloudType.bodySmall,
                                color = CloudMuted,
                            )
                        }
                        if (error.isNotBlank()) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .cloudSquircle(CloudColors.dangerContainer, CloudRadius.md)
                                    .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.compact),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    error,
                                    color = CloudColors.danger,
                                    style = CloudType.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                CloudTextButton(onClick = { state.submit(page == 0) }, enabled = !busy, color = CloudColors.danger) {
                                    Text("重试", style = CloudType.labelMedium)
                                }
                            }
                        }
                        if (notice.isNotBlank()) Text(notice, style = CloudType.bodySmall, color = CloudMuted)
                        if (!busy && page > 0 && results.isEmpty()) {
                            Text(
                                "没有找到结果，可更换关键词或来源",
                                color = CloudMuted,
                                style = CloudType.bodyMedium,
                                modifier = Modifier.padding(vertical = CloudSpacing.lg),
                            )
                        } else if (!busy && results.isNotEmpty() && visible.isEmpty()) {
                            Text(
                                "已加载结果中没有符合筛选条件的项目，可重置筛选或加载更多。",
                                color = CloudMuted,
                                style = CloudType.bodyMedium,
                                modifier = Modifier.padding(vertical = CloudSpacing.md),
                            )
                        }
                    }
                }
                items(visible, key = { it.hash }, contentType = { "entry" }) { item ->
                    CloudCard(
                        cornerRadius = CloudRadius.lg,
                        pressFeedback = PressFeedbackType.Sink,
                        onClick = {},
                        onLongPress = { context.copyPlainText("磁力链接", item.magnet, "已复制磁力链接") },
                        modifier = Modifier.fillMaxWidth().animateItem(),
                    ) {
                        Column(
                            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                        ) {
                            Text(
                                item.title,
                                style = CloudType.titleSmall,
                                color = CloudColors.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                            ) {
                                Text(
                                    listOf(
                                        item.size,
                                        item.date,
                                        item.seeders?.let { "做种 $it" }.orEmpty(),
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    modifier = Modifier.weight(1f),
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                ActionButton(secondary = true, compact = true, onClick = { save(item.magnet) }) {
                                    Text("保存到 115", style = CloudType.labelMedium)
                                }
                            }
                        }
                    }
                }
                if (next) {
                    item("next", "next") {
                        ActionButton(
                            onClick = { state.submit(false) },
                            enabled = !busy,
                            secondary = true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("加载更多")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> MagnetFilterOptions(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    choose: (T) -> Unit,
) {
    options.forEach { value ->
        CloudMenuChoice(label(value), selected == value) { choose(value) }
    }
}
