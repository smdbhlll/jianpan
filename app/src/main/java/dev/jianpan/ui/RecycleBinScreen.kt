package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.ActionButton
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudIcon
import dev.jianpan.CloudIconBadge
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudTextField
import dev.jianpan.CloudType
import dev.jianpan.EmptyContent
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.cloudSquircle
import dev.jianpan.core.Node
import dev.jianpan.core.RecycleEntry
import dev.jianpan.core.bytes
import dev.jianpan.core.cloudIo
import dev.jianpan.core.date
import dev.jianpan.core.requestError
import dev.jianpan.fileBadge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RecycleBinScreen(model: CloudModel, close: () -> Unit) {
    val api = remember { model.api }
    val owner = remember { model.app.session.accountId() }
    val profile = remember { model.app.profile.id }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<RecycleEntry>>(emptyList()) }
    var selected by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) {
        mutableStateOf(emptySet())
    }
    var next by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var mutating by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    fun checkAccount() {
        check(
            model.app.profile.id == profile &&
                model.app.session.accountId() == owner &&
                model.hasSession,
        ) {
            "账号已变化，请重新打开回收站"
        }
    }
    suspend fun load(offset: Int) {
        checkAccount()
        val page = cloudIo { api.recycleList(offset) }
        checkAccount()
        val combined = if (offset == 0) page.entries else entries + page.entries
        if (offset > 0 && page.entries.any { item -> entries.any { it.id == item.id } }) {
            error("回收站内容已变化，请刷新后重试")
        }
        entries = combined
        next = page.nextOffset
        selected = selected.intersect(entries.map { it.id }.toSet())
        loaded = true
    }
    fun refresh(offset: Int = 0) {
        if (loading) return
        loading = true
        error = ""
        status = ""
        scope.launch {
            try {
                load(offset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = requestError(e, "回收站加载失败")
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }
    val selection = selected
    ManagementScaffold(
        title = "回收站管理",
        close = close,
        refresh = { refresh() },
        refreshing = loading,
        canGoBack = !mutating,
        actions = {
            CloudTextButton(
                onClick = { confirm = "clear" },
                enabled = !loading && loaded && entries.isNotEmpty(),
                color = CloudRed,
            ) {
                Text("清空回收站", style = CloudType.labelMedium)
            }
        },
        bottomBar = {
            if (entries.isNotEmpty()) {
                Surface(color = CloudColors.cardSurface) {
                    Column {
                        HorizontalDivider(thickness = CloudSpacing.hairline, color = CloudColors.divider)
                        Row(
                            Modifier.fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CloudTextButton(
                                onClick = {
                                    selected =
                                        if (selection.size == entries.size) emptySet()
                                        else entries.map { it.id }.toSet()
                                },
                                enabled = !loading,
                            ) {
                                Text(
                                    if (selection.size == entries.size) "取消全选"
                                    else if (next != null) "全选已加载" else "全选",
                                    style = CloudType.labelMedium,
                                )
                            }
                            CloudTextButton(
                                onClick = { confirm = "restore" },
                                enabled = !loading && selection.isNotEmpty(),
                            ) {
                                Text("还原 (${selection.size})", style = CloudType.labelMedium)
                            }
                            CloudTextButton(
                                onClick = { confirm = "delete" },
                                enabled = !loading && selection.isNotEmpty(),
                                color = CloudRed,
                            ) {
                                Text("彻底删除", style = CloudType.labelMedium)
                            }
                        }
                    }
                }
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().cloudScrollPhysics(LocalPageScrollBehavior.current),
            state = rememberLazyListState(),
            overscrollEffect = null,
            contentPadding = PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            item("overview", "overview") {
                Text(
                    "${model.app.profile.provider.label} · ${entries.size} 项  ·  文件到期后将自动清除，保留期限以网盘为准",
                    style = CloudType.bodySmall,
                    color = CloudMuted,
                )
            }
            if (error.isNotBlank()) {
                item("error", "error") {
                    Text(
                        error,
                        color = CloudColors.danger,
                        style = CloudType.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                            .cloudSquircle(CloudColors.dangerContainer, CloudRadius.md)
                            .padding(CloudSpacing.md),
                    )
                }
            }
            if (status.isNotBlank()) {
                item("status", "status") {
                    Text(
                        status,
                        color = MiuixTheme.colorScheme.onPrimaryContainer,
                        style = CloudType.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                            .cloudSquircle(MiuixTheme.colorScheme.primaryContainer, CloudRadius.md)
                            .padding(CloudSpacing.md),
                    )
                }
            }
            if (loaded && entries.isEmpty()) {
                item("empty", "empty") {
                    Box(Modifier.fillParentMaxHeight(.7f).fillMaxWidth()) {
                        EmptyContent("回收站为空", "已删除的文件会暂存在这里")
                    }
                }
            }
            items(entries, key = { it.id }, contentType = { "entry" }) { entry ->
                CloudCard(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    selected = entry.id in selection,
                    cornerRadius = CloudRadius.lg,
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(
                                value = entry.id in selection,
                                enabled = !loading,
                                role = Role.Checkbox,
                                onValueChange = {
                                    selected = if (it) selection + entry.id else selection - entry.id
                                },
                            )
                            .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val (icon, tint, background) = CloudColors.fileBadge(Node(0, "", entry.name, entry.directory))
                        CloudIconBadge(icon, tint, background, modifier = Modifier.padding(end = CloudSpacing.md))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                        ) {
                            Text(
                                entry.name,
                                style = CloudType.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = CloudColors.primary,
                            )
                            Text(
                                if (entry.directory) "文件夹" else bytes(entry.size),
                                style = CloudType.bodySmall,
                                color = CloudMuted,
                            )
                            if (entry.deletedAt > 0) {
                                Text("删除时间：${date(entry.deletedAt)}", style = CloudType.bodySmall, color = CloudMuted)
                            }
                            if (entry.originalLocation.isNotBlank()) {
                                Text(
                                    "原位置：${entry.originalLocation}",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                )
                            }
                        }
                        val checked = entry.id in selection
                        CloudIcon(if (checked) "select" else "selectoff", if (checked) CloudBlue else CloudMuted, CloudSpacing.icon, checked)
                    }
                }
            }
            if (next != null) {
                item("next", "next") {
                    CloudTextButton(
                        onClick = { next?.let { refresh(it) } },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("加载更多", style = CloudType.labelMedium)
                    }
                }
            }
        }
    }
    confirm?.let { operation ->
        var password by remember(operation) { mutableStateOf("") }
        val destructive = operation != "restore"
        val needsPassword = model.is115 && destructive
        val targets = entries.filter { it.id in selected }
        CloudDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(
                    when (operation) {
                        "restore" -> "还原所选项目？"
                        "clear" -> "清空回收站？"
                        else -> "彻底删除所选项目？"
                    },
                    style = CloudType.titleLarge,
                    color = CloudColors.primary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                    Text(
                        if (operation == "restore") "将 ${targets.size} 个项目还原到原位置。"
                        else if (operation == "clear") "将永久删除当前账号回收站中的全部项目，包含尚未加载的内容。此操作无法撤销。"
                        else "将永久删除选中的 ${targets.size} 个项目。此操作无法撤销。",
                        style = CloudType.bodyMedium,
                        color = CloudMuted,
                    )
                    if (needsPassword) {
                        CloudTextField(
                            password,
                            { password = it.filter(Char::isDigit).take(6) },
                            label = { Text("115 安全密钥（6 位）", style = CloudType.bodySmall) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !needsPassword || password.matches(Regex("[0-9]{6}")),
                    danger = destructive,
                    onClick = {
                        confirm = null
                        loading = true
                        mutating = true
                        error = ""
                        status = ""
                        scope.launch {
                            try {
                                checkAccount()
                                cloudIo {
                                    when (operation) {
                                        "restore" -> api.recycleRestore(targets)
                                        "delete" -> api.recycleDelete(targets, password)
                                        else -> api.recycleClear(password)
                                    }
                                }
                                checkAccount()
                                if (operation == "restore") {
                                    cloudIo { model.app.cache.clear() }
                                    checkAccount()
                                    model.app.directoryCache.invalidate()
                                    model.app.searchCache.invalidate()
                                    model.refresh()
                                }
                                selected = emptySet()
                                if (operation == "delete" && targets.size > 1) {
                                    status = "已删除 ${targets.size} 个项目"
                                }
                                entries = if (operation == "clear") emptyList() else entries.filterNot { it in targets }
                                try {
                                    load(0)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = "操作已完成，刷新失败：${requestError(e, "请重试刷新")}"
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                currentCoroutineContext().ensureActive()
                                error = requestError(e, "操作未确认，请刷新检查后再试")
                            } finally {
                                password = ""
                                loading = false
                                mutating = false
                            }
                        }
                    },
                ) {
                    Text(if (destructive) "确认删除" else "还原")
                }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { confirm = null }) { Text("取消") }
            },
        )
    }
}
