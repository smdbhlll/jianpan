package dev.jianpan.ui

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import dev.jianpan.CloudBg
import dev.jianpan.CloudCard
import dev.jianpan.CloudChip
import dev.jianpan.CloudColors
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudIcon
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTextField
import dev.jianpan.CloudType
import dev.jianpan.FileSelectionTopBar
import dev.jianpan.LocalReduceMotion
import dev.jianpan.Motion
import dev.jianpan.circularReveal
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.PressFeedbackType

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
        fusion.failure.isNotEmpty() && other != null && (!model.searching || model.searchSource != model.app.profile.provider) ->
            "${other.label} · ${fusion.failure}"
        else -> return
    }
    CloudCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
        cornerRadius = CloudRadius.md,
        containerColor = CloudColors.warningContainer,
        borderColor = CloudColors.warning.copy(alpha = 0.25f),
        pressFeedback = PressFeedbackType.Sink,
        onClick = {
            when {
                offline -> model.refresh()
                model.authWarning -> bind(model.app.profile.provider)
                fusion.expired && other != null -> bind(other)
                else -> model.refresh()
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(CloudSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            CloudIcon("warning", CloudColors.warning, CloudSpacing.inset)
            Text(message, style = CloudType.bodySmall, color = CloudColors.warning)
        }
    }
}

@Composable
internal fun SearchReveal(
    model: CloudModel,
    bind: (CloudProvider) -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
    page: @Composable ((Offset) -> Unit) -> Unit,
) {
    val active = model.searching
    val progress = animateFloatAsState(
        if (active) 1f else 0f,
        if (LocalReduceMotion.current) snap() else Motion.standard(if (active) Motion.medium else Motion.search),
        label = "search-reveal",
    )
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
private fun SearchScopePicker(model: CloudModel, input: String) {
    var expanded by remember { mutableStateOf(false) }
    val scope = model.searchScope
    val label = if (scope == SearchScope.DRIVE && model.searchSource != model.currentDrive)
        model.searchSource?.label ?: scope.label else scope.label
    Box {
        Row(
            Modifier.heightIn(min = CloudSpacing.touch)
                .semantics {
                    contentDescription = "搜索范围"
                    stateDescription = label
                }
                .clickable(role = Role.DropdownList) { expanded = true }
                .padding(horizontal = CloudSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
        ) {
            Text(label, style = CloudType.labelMedium, color = CloudColors.primary, maxLines = 1)
            CloudIcon("down", CloudColors.tertiary, CloudSpacing.smallIcon)
        }
        CloudDropdownMenu(expanded, { expanded = false }) {
            SearchScope.entries.forEach { option ->
                val detail = when (option) {
                    SearchScope.ALL -> ""
                    SearchScope.DRIVE -> model.currentDrive.label
                    SearchScope.FOLDER -> "包含子文件夹"
                }
                CloudMenuChoice(option.label, option == scope, detail) {
                    expanded = false
                    model.changeSearchScope(option, input)
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(
    model: CloudModel,
    bind: (CloudProvider) -> Unit,
    open: (Node) -> Unit,
    action: (String, List<Node>) -> Unit,
    expanded: Boolean,
) {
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
        if (model.selected.isNotEmpty()) {
            FileSelectionTopBar(model, defaultWindowInsetsPadding = false)
        } else {
            Column(
                Modifier.statusBarsPadding()
                    .padding(horizontal = CloudSpacing.lg)
                    .padding(top = CloudSpacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                ) {
                    CloudTextField(
                        value = input,
                        onValueChange = {
                            input = it.take(200)
                            if (input.isBlank()) model.beginSearch()
                        },
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        singleLine = true,
                        placeholder = { Text("搜索文件", style = CloudType.bodyMedium, maxLines = 1) },
                        leadingIcon = { SearchScopePicker(model, input) },
                        trailingIcon = {
                            Row {
                                if (input.isNotEmpty()) IconAction("clear", "清空关键词", ::clear)
                                IconAction("search", "搜索", ::submit)
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                    )
                    CloudTextButton(onClick = model::closeSearch) {
                        Text("取消", style = CloudType.labelLarge)
                    }
                }
                BrowserFilters(model, searchInput = input)
            }
        }
        DriveWarnings(model, bind)
        if (model.query.isNotBlank()) {
            BrowserContent(model, true, bind, open, action, clearSearch = ::clear)
        } else {
            Column(
                Modifier.fillMaxSize()
                    .imePadding()
                    .navigationBarsPadding()
                    .cloudScrollPhysics(hapticEnd = false)
                    .verticalScroll(rememberScrollState())
                    .padding(CloudSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            ) {
                CloudCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(CloudSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                    ) {
                        Text("文件类型", style = CloudType.titleMedium, color = CloudColors.primary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                            listOf("视频", "图片", "文档", "音频", "其他").forEachIndexed { index, label ->
                                val filter = listOf(1, 3, 5, 2, 4)[index]
                                CloudChip(label, model.filter == filter) { model.filter = if (filter == model.filter) 0 else filter }
                            }
                        }
                    }
                }
                if (model.history.isNotEmpty()) {
                    CloudCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(CloudSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("搜索历史", Modifier.weight(1f), style = CloudType.titleMedium, color = CloudColors.primary)
                                CloudTextButton(onClick = { historyMode = !historyMode; picked = emptySet() }) {
                                    Text(if (historyMode) "完成" else "管理", style = CloudType.labelMedium)
                                }
                                IconAction("delete", "清空历史") {
                                    model.removeHistory(model.history.toSet())
                                    historyMode = false
                                }
                            }
                            if (historyMode) {
                                Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                                    CloudTextButton(onClick = { picked = model.history.toSet() }) {
                                        Text("全选", style = CloudType.labelMedium)
                                    }
                                    CloudTextButton(
                                        onClick = { model.removeHistory(picked); picked = emptySet() },
                                        enabled = picked.isNotEmpty(),
                                        color = CloudRed,
                                    ) {
                                        Text("删除 ${picked.size}", style = CloudType.labelMedium)
                                    }
                                }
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
    }
}
