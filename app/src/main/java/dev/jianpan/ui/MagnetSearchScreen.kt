package dev.jianpan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jianpan.*
import dev.jianpan.core.*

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
            Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CloudTextField(
                value = query,
                onValueChange = { query = it.take(200) },
                label = { Text("搜索关键词") },
                trailingIcon = {
                    IconButton(
                        onClick = { search() },
                        enabled = query.isNotBlank(),
                        modifier = Modifier.semantics { contentDescription = if (resources.tab == ResourceTab.MAGNET) "搜索磁力" else "搜索资源" },
                    ) {
                        CloudIcon(
                            "search",
                            if (query.isNotBlank()) CloudBlue else CloudMuted,
                            20.dp,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val magnet = resources.tab == ResourceTab.MAGNET
                FilterChip(
                    selected = !magnet,
                    onClick = { keyboard?.hide(); resources.tab = ResourceTab.SHARES },
                    label = { Text(ResourceTab.SHARES.label) },
                    shape = CircleShape,
                )
                Box {
                    var sources by remember(magnet) { mutableStateOf(false) }
                    FilterChip(
                        selected = magnet,
                        onClick = {
                            keyboard?.hide()
                            if (magnet) sources = true else resources.tab = ResourceTab.MAGNET
                        },
                        label = { Text(ResourceTab.MAGNET.label) },
                        shape = CircleShape,
                        trailingIcon = if (magnet) ({ CloudIcon("down", LocalContentColor.current, 16.dp) }) else null,
                        modifier = Modifier.semantics { if (magnet) stateDescription = "当前站点：${source.label}" },
                    )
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
            FilterChip(
                selected = filtersActive,
                onClick = { hideKeyboard(); filterPage = null; filters = true },
                label = { Text("筛选") },
                shape = CircleShape,
                leadingIcon = { CloudIcon("filter", LocalContentColor.current, 16.dp) },
            )
            CloudDropdownMenu(
                expanded = filters,
                onDismissRequest = { filters = false },
                pageKey = filterPage,
            ) {
                if (filterPage != null) CloudMenuBack(filterPage!!) { filterPage = null }
                when (filterPage) {
                    "排序" ->
                        MagnetFilterOptions(
                            MagnetSortMode.entries,
                            sortMode,
                            { it.label },
                        ) {
                            sortMode = it
                            filterPage = null
                        }
                    "更新日期" ->
                        MagnetFilterOptions(
                            MagnetDateRange.entries,
                            dateRange,
                            { it.label },
                        ) {
                            dateRange = it
                            filterPage = null
                        }
                    "文件大小" ->
                        MagnetFilterOptions(
                            MagnetSizeRange.entries,
                            sizeRange,
                            { it.label },
                        ) {
                            sizeRange = it
                            filterPage = null
                        }
                    else -> {
                        CloudMenuLink("排序", sortMode.label) { filterPage = "排序" }
                        CloudMenuLink("更新日期", dateRange.label) { filterPage = "更新日期" }
                        CloudMenuLink("文件大小", sizeRange.label) { filterPage = "文件大小" }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DropdownMenuItem(
                            text = { Text("重置筛选") },
                            onClick = { resetFilters() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MagnetSearchScreen(state: MagnetSearchState, save: (String) -> Unit) {
    val context = LocalContext.current
    with(state) {
        val visible = visibleResults
        Column(Modifier.fillMaxSize().imePadding().cloudLoadingEdge(busy)) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding =
                    PaddingValues(
                        start = CloudSpacing.lg,
                        end = CloudSpacing.lg,
                        top = CloudSpacing.xs,
                        bottom = CloudSpacing.lg,
                    ),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (submitted.isNotBlank() || busy)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (submitted.isNotBlank())
                                        "$submitted · ${source.label} · 显示 ${visible.size} / 已加载 ${results.size} 条"
                                    else "正在搜索 ${source.label}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CloudMuted,
                                    modifier = Modifier.weight(1f),
                                )
                                if (busy)
                                    Surface(
                                        onClick = state::cancel,
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            "取消",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CloudMuted,
                                            modifier =
                                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                            }
                        if (filtersActive)
                            Text(
                                "仅筛选已加载结果；缺少对应日期或大小的结果不参与该项筛选。",
                                style = MaterialTheme.typography.bodySmall,
                                color = CloudMuted,
                            )
                        if (error.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CloudColors.dangerContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        error,
                                        color = CloudColors.danger,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { state.submit(page == 0) }, enabled = !busy) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                        if (notice.isNotBlank())
                            Text(notice, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
                        if (!busy && page > 0 && results.isEmpty())
                            Text(
                                "没有找到结果，可更换关键词或来源",
                                color = CloudMuted,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        else if (!busy && results.isNotEmpty() && visible.isEmpty())
                            Text(
                                "已加载结果中没有符合筛选条件的项目，可重置筛选或加载更多。",
                                color = CloudMuted,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                    }
                }
                items(visible, key = { it.hash }) { item ->
                    CloudCard(
                        shape = RoundedCornerShape(16.dp),
                        modifier =
                            Modifier.fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClickLabel = "复制磁力链接",
                                    onLongClick = {
                                        context.copyPlainText("磁力链接", item.magnet, "已复制磁力链接")
                                    },
                                ),
                    ) {
                        Column(
                            Modifier.padding(horizontal = CloudSpacing.md, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    listOf(
                                            item.size,
                                            item.date,
                                            item.seeders?.let { "做种 $it" }.orEmpty(),
                                        )
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CloudMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                FilledTonalButton(
                                    onClick = { save(item.magnet) },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 34.dp),
                                ) {
                                    Text("保存到 115", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
                if (next)
                    item {
                        OutlinedButton(
                            onClick = { state.submit(false) },
                            enabled = !busy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("加载更多")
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
