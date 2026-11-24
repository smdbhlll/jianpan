package dev.jianpan.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudIcon
import dev.jianpan.CloudMenuBack
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuLink
import dev.jianpan.CloudTextField
import dev.jianpan.core.*
import kotlinx.coroutines.*

@Composable
fun ResourceSearchControls(resources: ResourceSearchState, state: MagnetSearchState) {
    val keyboard = LocalSoftwareKeyboardController.current
    var sources by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    var filterPage by remember { mutableStateOf<String?>(null) }
    fun search() {
        keyboard?.hide()
        resources.submit(state.query)
        state.submit(true)
    }
    with(state) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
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
                        CloudIcon("search", MaterialTheme.colorScheme.onSurfaceVariant, 20.dp)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResourceTab.entries.forEach { tab ->
                    FilterChip(selected = resources.tab == tab, onClick = { resources.tab = tab; keyboard?.hide() },
                        label = { Text(tab.label) })
                }
            }
            if (resources.tab == ResourceTab.MAGNET) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(
                        onClick = {
                            keyboard?.hide()
                            sources = true
                        }
                    ) {
                        Text(source.label + " ▾")
                    }
                    CloudDropdownMenu(expanded = sources, onDismissRequest = { sources = false }) {
                        MagnetSource.entries.forEach { item ->
                            CloudMenuChoice(item.label, source == item) {
                                state.changeSource(item)
                                sources = false
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    TextButton(
                        onClick = {
                            keyboard?.hide()
                            filterPage = null
                            filters = true
                        }
                    ) {
                        Text(if (filtersActive) "筛选与排序 · 已启用" else "筛选与排序")
                    }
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
                if (busy)
                    TextButton(onClick = { state.cancel() }) {
                        Text("取消")
                    }
            }
        }
    }
}

@Composable
fun MagnetSearchScreen(state: MagnetSearchState, save: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    with(state) {
        val visible = visibleResults
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (submitted.isNotBlank())
                        Text(
                            "$submitted · ${source.label} · 显示 ${visible.size} / 已加载 ${results.size} 条",
                            fontSize = 12.sp,
                        )
                    if (filtersActive) Text("仅筛选已加载结果；缺少对应日期或大小的结果不参与该项筛选。", fontSize = 12.sp)
                    if (error.isNotBlank()) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { state.submit(page == 0) }, enabled = !busy) {
                            Text("重试")
                        }
                    }
                    if (notice.isNotBlank()) Text(notice, fontSize = 12.sp)
                    if (!busy && page > 0 && results.isEmpty())
                        Text("没有找到结果，可更换关键词或来源", modifier = Modifier.padding(vertical = 16.dp))
                    else if (!busy && results.isNotEmpty() && visible.isEmpty())
                        Text(
                            "已加载结果中没有符合筛选条件的项目，可重置筛选或加载更多。",
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                }
                items(visible, key = { it.hash }) { item ->
                    OutlinedCard(
                        Modifier.fillMaxWidth()
                            .combinedClickable(
                                onClick = {},
                                onLongClickLabel = "复制磁力链接",
                                onLongClick = {
                                    clipboard.setText(AnnotatedString(item.magnet))
                                    scope.launch { snackbar.showSnackbar("已复制磁力链接") }
                                },
                            )
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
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
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = { save(item.magnet) }) { Text("保存到 115") }
                            }
                        }
                    }
                }
                if (next)
                    item {
                        OutlinedButton(
                            onClick = { state.submit(false) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("加载更多")
                        }
                    }
            }
            SnackbarHost(snackbar)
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
