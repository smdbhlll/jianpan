package dev.jianpan.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jianpan.*
import dev.jianpan.core.*

@Composable
internal fun SettingsScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    chooseDownloadFolder: () -> Unit,
    addAccount: (CloudProvider) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    openManagement: (ManagementPage) -> Unit,
) {
    val context = LocalContext.current
    val owner = model.app.session.accountId()
    var accounts by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    var cloudFolder by remember { mutableStateOf(false) }
    var submissionHistory by remember(owner) { mutableStateOf(false) }
    var filterExpanded by rememberSaveable(owner) { mutableStateOf(false) }
    BackHandler(filterExpanded) { filterExpanded = false }
    if (submissionHistory) CloudSubmissionHistoryDialog(model) { submissionHistory = false }
    LaunchedEffect(Unit) { model.readCacheUsage() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(CloudSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.xl),
    ) {
        item {
            Box {
                AccountCard(model) { accounts = true }
                AccountSwitchMenu(
                    model,
                    accounts,
                    { accounts = false },
                    add = { provider ->
                        accounts = false
                        addAccount(provider)
                    },
                    select = { id ->
                        accounts = false
                        model.switchProfile(id)
                    },
                )
            }
        }
        item {
            SettingsCard("外观") {
                SettingChoice(
                    "主题模式",
                    model.app.themeMode.label,
                    ThemeMode.entries,
                    model.app.themeMode,
                    { it.label },
                ) {
                    model.app.setTheme(it)
                }
            }
        }
        item {
            SettingsCard("账号") {
                SettingAction(
                    "登录信息备份",
                    "使用密码加密导入、导出百度与 115 登录信息",
                    { context.startActivity(Intent(context, LoginBackupActivity::class.java)) },
                )
                if (model.is115) SettingAction("CK 登录 / 更换账号", "本机加密保存完整 115 Cookie", cookie)
                else {
                    SettingAction("账号密码登录", "百度官方页面处理密码和安全验证", login)
                    SettingAction("CK / Cookie 登录", "备用登录方式", cookie)
                }
                if (model.hasSession) SettingAction("刷新账号信息", "会员状态和空间使用情况", { model.verify() })
                if (model.hasSession)
                    SettingAction(
                        "回收站管理",
                        "查看、还原及清理已删除的文件",
                        { openManagement(ManagementPage.RECYCLE) },
                    )
            }
        }
        if (model.is115 && model.hasSession && owner.isNotBlank())
            item {
                val default = model.app.cloudDownloadDefaults.get(owner)
                val filter = model.app.cloudDownloadDefaults.filter(owner)
                SettingsCard("云下载") {
                    SettingAction(
                        "离线任务列表",
                        "查看 115 离线任务与状态",
                        { openManagement(ManagementPage.OFFLINE) },
                    )
                    SettingAction(
                        "默认云下载目录",
                        default?.label ?: "根目录",
                        { cloudFolder = true },
                    )
                    SettingAction("提交记录", "查看本机提交结果与重试", { submissionHistory = true })
                    SettingAction(
                        "磁力文件过滤",
                        if (filterExpanded) "收起过滤设置"
                        else if (filter.enabled) "已启用 · 点击编辑规则" else "未启用 · 点击设置规则",
                        { filterExpanded = !filterExpanded },
                    )
                    if (filterExpanded) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            CloudFilterSettings(model) {
                                filterExpanded = false
                                model.message = "过滤设置已保存"
                            }
                        }
                    }
                }
            }
        item {
            SettingsCard("播放") {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = model.autoBackground,
                            role = Role.Switch,
                            onValueChange = model::updateAutoBackground,
                        )
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "默认后台播放",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text("仅音频模式会自动开启后台播放", fontSize = 12.sp, color = CloudMuted)
                    }
                    Switch(
                        model.autoBackground,
                        onCheckedChange = null,
                        modifier = Modifier.padding(start = CloudSpacing.md),
                    )
                }
                if (model.is115)
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(
                                value = model.app.playbackHistory.sync115,
                                role = Role.Switch,
                                onValueChange = model.app.playbackHistory::updateSync115,
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "与 115 同步播放进度",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text("同一账号多端续播；同步失败时保留本机记录", fontSize = 12.sp, color = CloudMuted)
                        }
                        Switch(
                            model.app.playbackHistory.sync115,
                            onCheckedChange = null,
                            modifier = Modifier.padding(start = CloudSpacing.md),
                        )
                    }
                if (model.is115)
                    SettingChoice(
                        "HDR / 杜比视界",
                        model.hdrMode.label,
                        dev.jianpan.playback.HdrMode.entries,
                        model.hdrMode,
                        { it.label },
                        "系统 SDR 映射需要 Android 12 及设备支持。切换会结束当前播放，重新打开视频生效。",
                    ) {
                        model.updateHdrMode(it)
                    }
            }
        }
        item {
            SettingsCard("缓存") {
                SettingChoice(
                    "缓存大小上限",
                    "${model.app.cacheLimitMb} MB",
                    listOf(64, 128, 256, 512, 1024),
                    model.app.cacheLimitMb,
                    { "$it MB" },
                ) {
                    model.changeCacheLimit(it)
                }
                SettingAction(
                    "清理缓存",
                    "已用 ${bytes(model.cacheBytes)} · 头像、缩略图、目录与文本预览",
                    { model.clearCache() },
                )
            }
        }
        item {
            SettingsCard("存储与历史") {
                SettingAction("下载位置", model.downloadFolderName, chooseDownloadFolder)
                val context = LocalContext.current
                SettingAction(
                    "外部分享链接跳转",
                    "在系统中添加并允许打开 115 / 百度分享域名",
                    {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                )
                            )
                        }
                            .onFailure { model.error = "请在系统设置 → 应用 → 简盘 → 默认打开中允许打开 115 和百度网盘链接" }
                    },
                )
                SettingAction(
                    "搜索历史",
                    "清空 ${model.history.size} 条历史记录",
                    {
                        model.removeHistory(model.history.toSet())
                        model.message = "搜索历史已清空"
                    },
                )
            }
        }
        if (model.hasSession)
            item {
                OutlinedButton(onClick = { logout = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("退出登录", color = CloudRed)
                }
            }
    }
    if (cloudFolder) {
        val owner = model.app.session.accountId()
        val default = model.app.cloudDownloadDefaults.get(owner)
        DestinationDialog(
            model,
            "选择默认云下载目录",
            { cloudFolder = false },
            initialPath = default?.path ?: "/",
        ) { path ->
            model.app.cloudDownloadDefaults.set(owner, path, model.api.displayPath(path))
            cloudFolder = false
            model.message = "默认云下载目录已保存"
        }
    }
    if (logout)
        CloudDialog(
            onDismissRequest = { logout = false },
            title = { Text("退出当前账号？") },
            text = { Text("传输将暂停，登录状态会从本机清除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        logout = false
                        model.logout()
                    }
                ) {
                    Text("退出")
                }
            },
            dismissButton = { TextButton(onClick = { logout = false }) { Text("取消") } },
        )
}

@Composable
private fun AccountCard(model: CloudModel, openAccounts: () -> Unit) {
    val account = model.account
    val avatars by model.app.avatars.images.collectAsState()
    val owner = model.app.session.accountId()
    val avatar = avatars[owner]
    LaunchedEffect(owner, account?.avatar) { model.app.loadAvatar(account?.avatar.orEmpty()) }
    Surface(
        onClick = openAccounts,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "切换账号与网盘" },
    ) {
        Column(Modifier.padding(CloudSpacing.xl)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.lg),
            ) {
                Box(
                    Modifier.size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        account?.name?.take(1) ?: "云",
                        style = MaterialTheme.typography.headlineSmall,
                        color = CloudBlue,
                    )
                    if (avatar != null)
                        Image(
                            bitmap = remember(avatar) { avatar.asImageBitmap() },
                            contentDescription = "账号头像",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                }
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                ) {
                    Text(
                        account?.name ?: "未登录",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        model.app.profile.provider.label +
                            if (account == null) " · 点击管理账号"
                            else if (account.vip > 0) " · 会员用户" else " · 普通用户",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                CloudIcon("chevron", MaterialTheme.colorScheme.onPrimaryContainer, 18.dp)
            }
            if (account != null) {
                Spacer(Modifier.height(CloudSpacing.xl))
                if (account.total > 0)
                    LinearProgressIndicator(
                        progress = { (account.used.toFloat() / account.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = CloudBlue,
                        trackColor =
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .12f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                Text(
                    if (account.total > 0) "已用 ${bytes(account.used)} / ${bytes(account.total)}"
                    else "已用 ${bytes(account.used)} · 总容量未知",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = CloudSpacing.sm),
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
        Row(
            Modifier.padding(start = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            CloudIcon(
                when (title) {
                    "外观" -> "appearance"
                    "账号" -> "account"
                    "云下载" -> "download"
                    "播放" -> "video"
                    "缓存" -> "empty"
                    else -> "folder"
                },
                CloudMuted,
                16.dp,
            )
            Text(title, style = MaterialTheme.typography.titleSmall, color = CloudMuted)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(vertical = CloudSpacing.xs), content = content)
        }
    }
}

@Composable
private fun SettingAction(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 68.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = title }
                .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
        }
        CloudIcon("chevron", CloudMuted, 16.dp)
    }
}

@Composable
private fun <T> SettingChoice(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    note: String = "",
    choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingAction(title, subtitle) { expanded = true }
        CloudDropdownMenu(expanded, { expanded = false }) {
            options.forEach { option ->
                CloudMenuChoice(label(option), option == selected) {
                    expanded = false
                    choose(option)
                }
            }
            if (note.isNotBlank()) CloudMenuNote(note)
        }
    }
}
