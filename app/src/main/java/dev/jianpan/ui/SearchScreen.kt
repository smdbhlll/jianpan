package dev.jianpan.ui

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import dev.jianpan.*
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import kotlinx.coroutines.delay

@Composable
internal fun DriveWarnings(model: CloudModel, bind: (CloudProvider) -> Unit) {
    val network = model.app.getSystemService(ConnectivityManager::class.java)
    var offline by remember { mutableStateOf(network.activeNetwork == null) }
    DisposableEffect(network) {
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { offline = false }
            override fun onLost(network: Network) { offline = true }
        }
        network.registerDefaultNetworkCallback(listener)
        onDispose { network.unregisterNetworkCallback(listener) }
    }
    val fusion = model.fusion
    val other = fusion.peer?.profile?.provider
    val message = when {
        offline -> "当前无网络连接 · 可浏览已缓存目录"
        model.authWarning -> "${model.app.profile.provider.label}登录已失效，点击重新登录"
        fusion.failure.isNotEmpty() && other != null -> "${other.label} · ${fusion.failure}"
        else -> return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs)
        .background(CloudColors.warningContainer, CloudShape.md).clickable {
            when {
                offline -> model.refresh()
                model.authWarning -> bind(model.app.profile.provider)
                fusion.expired && other != null -> bind(other)
                else -> model.refresh()
            }
        }.padding(CloudSpacing.md), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
        CloudIcon("warning", CloudColors.warning, CloudSpacing.inset)
        Text(message, style = MaterialTheme.typography.bodySmall, color = CloudColors.warning)
    }
}

@Composable
internal fun SearchReveal(model: CloudModel, bind: (CloudProvider) -> Unit, open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit, page: @Composable ((Offset) -> Unit) -> Unit) {
    val active = model.searching
    val progress = animateFloatAsState(if (active) 1f else 0f,
        if (LocalReduceMotion.current) snap() else Motion.standard(if (active) Motion.medium else Motion.search),
        label = "search-reveal")
    val expanded by remember { derivedStateOf { progress.value == 1f } }
    val hidden by remember { derivedStateOf { progress.value == 0f } }
    var anchor by remember { mutableStateOf<Offset?>(null) }
    Box(Modifier.fillMaxSize()) {
        if (!active || !expanded) page { if (!active) anchor = it }
        if (active || !hidden) {
            val focus = LocalFocusManager.current
            LaunchedEffect(active) { if (!active) focus.clearFocus() }
            Box(Modifier.fillMaxSize().circularReveal(anchor, progress).background(CloudBg)) {
                SearchScreen(model, bind, open, action, active && expanded)
            }
        }
    }
}

@Composable
private fun SearchScreen(model: CloudModel, bind: (CloudProvider) -> Unit, open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit, expanded: Boolean) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var input by rememberSaveable { mutableStateOf(model.query) }
    var historyMode by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(expanded) {
        if (expanded && input.isEmpty() && model.selected.isEmpty()) focus.requestFocus()
    }
    fun submit() {
        keyboard?.hide()
        if (input.isNotBlank()) model.search(input, true)
    }
    fun clear() {
        input = ""
        model.beginSearch()
    }
    LaunchedEffect(input) {
        if (input.isBlank() || input.trim() == model.query) return@LaunchedEffect
        delay(420)
        if (model.searching && input.trim() != model.query) model.search(input)
    }
    Column(Modifier.fillMaxSize().semantics { paneTitle = "搜索文件" }) {
        if (model.selected.isNotEmpty()) FileSelectionTopBar(model, windowInsets = WindowInsets(0))
        else Column(Modifier.padding(horizontal = CloudSpacing.lg).padding(top = CloudSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CloudTextField(input, {
                    input = it.take(200)
                    if (input.isBlank()) model.beginSearch()
                }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text("搜索网盘文件") },
                    leadingIcon = { IconAction("search", "搜索", ::submit) },
                    trailingIcon = { if (input.isNotEmpty()) IconAction("clear", "清空关键词", ::clear) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() }))
                TextButton(model::closeSearch) { Text("取消") }
            }
            BrowserFilters(model, search = true)
        }
        DriveWarnings(model, bind)
        if (model.query.isNotBlank()) BrowserContent(model, true, bind, open, action, clearSearch = ::clear)
        else Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(CloudSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            CloudCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(CloudSpacing.lg)) {
                    Text("文件类型", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                        listOf("视频", "图片", "文档", "音频", "其他").forEachIndexed { index, label ->
                            val filter = listOf(1, 3, 5, 2, 4)[index]
                            CloudChip(label, model.filter == filter) { model.filter = if (filter == model.filter) 0 else filter }
                        }
                    }
                }
            }
            if (model.history.isNotEmpty()) CloudCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(CloudSpacing.lg)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton({ historyMode = !historyMode; picked = emptySet() }) { Text(if (historyMode) "完成" else "管理") }
                        IconAction("delete", "清空历史") { model.removeHistory(model.history.toSet()); historyMode = false }
                    }
                    if (historyMode) Row {
                        TextButton({ picked = model.history.toSet() }) { Text("全选") }
                        TextButton({ model.removeHistory(picked); picked = emptySet() }, enabled = picked.isNotEmpty()) { Text("删除 ${picked.size}", color = CloudRed) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                        model.history.forEach { term ->
                            CloudChip(term, term in picked) {
                                if (historyMode) picked = if (term in picked) picked - term else picked + term
                                else { input = term; submit() }
                            }
                        }
                    }
                }
            }
        }
    }
}
