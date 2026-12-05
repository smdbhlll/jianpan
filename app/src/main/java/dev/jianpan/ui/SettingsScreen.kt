package dev.jianpan.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    var logout by remember { mutableStateOf(false) }
    var manageAccounts by rememberSaveable { mutableStateOf(false) }
    var cloudFolder by remember { mutableStateOf(false) }
    var submissionHistory by remember(owner) { mutableStateOf(false) }
    var filterExpanded by rememberSaveable(owner) { mutableStateOf(false) }
    BackHandler(filterExpanded) { filterExpanded = false }
    if (manageAccounts) LocalAccountsDialog(model) { manageAccounts = false }
    if (submissionHistory) CloudSubmissionHistoryDialog(model) { submissionHistory = false }
    LaunchedEffect(Unit) { model.readCacheUsage() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding =
            PaddingValues(
                start = CloudSpacing.lg,
                end = CloudSpacing.lg,
                top = CloudSpacing.sm,
                bottom = CloudSpacing.xl,
            ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item { AccountCard(model, addAccount) }
        item {
            SettingsCard("通用", "外观、默认分类与系统链接接管") {
                SettingChoice(
                    "主题模式",
                    "切换浅色、深色或跟随系统外观",
                    model.app.themeMode.label,
                    ThemeMode.entries,
                    model.app.themeMode,
                    { it.label },
                ) {
                    model.app.setTheme(it)
                }
                CloudInsetDivider()
                SettingChoice(
                    "默认资源搜索",
                    "进入资源搜索页时默认打开的分类",
                    model.defaultResourceTab.label,
                    ResourceTab.entries,
                    model.defaultResourceTab,
                    { it.label },
                    choose = model::updateDefaultResourceTab,
                )
                CloudInsetDivider()
                SettingAction(
                    "外部分享链接跳转",
                    "在系统「默认打开」中允许接管 115 与百度分享链接",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                )
                            )
                        }
                            .onFailure {
                                model.error = "请在系统设置 → 应用 → 简盘 → 默认打开中允许打开 115 和百度网盘链接"
                            }
                    },
                )
            }
        }
        item {
            val accountCount = model.app.profiles.entries.size
            SettingsCard("账号", "多账号管理、登录会话与加密备份") {
                SettingAction(
                    "管理网盘账号",
                    "查看或移除本机保存的百度与 115 账号",
                    value = if (accountCount > 0) "${accountCount} 个" else "未添加",
                    onClick = { manageAccounts = true },
                )
                CloudInsetDivider()
                SettingAction(
                    "登录信息备份",
                    "使用密码加密导入或导出本机账号会话",
                    onClick = { context.startActivity(Intent(context, LoginBackupActivity::class.java)) },
                )
                CloudInsetDivider()
                if (model.is115) {
                    SettingAction(
                        "CK 登录 / 更换账号",
                        "粘贴完整 115 Cookie，仅加密保存在本机",
                        onClick = cookie,
                    )
                } else {
                    SettingAction(
                        "账号密码登录",
                        "通过百度官方页面完成密码与安全验证",
                        onClick = login,
                    )
                    CloudInsetDivider()
                    SettingAction(
                        "CK / Cookie 登录",
                        "手动粘贴百度 Cookie 作为备用登录方式",
                        onClick = cookie,
                    )
                }
                if (model.hasSession) {
                    CloudInsetDivider()
                    SettingAction(
                        "刷新账号信息",
                        "重新同步当前账号的会员状态与空间容量",
                        onClick = { model.verify() },
                    )
                }
            }
        }
        if (model.hasSession)
            item {
                val hasCloudDownload = model.is115 && owner.isNotBlank()
                SettingsCard(
                    if (hasCloudDownload) "网盘与云下载" else "网盘管理",
                    if (hasCloudDownload) "回收站清理与 115 离线下载规则" else "管理当前网盘已删除的文件",
                ) {
                    SettingAction(
                        "回收站管理",
                        "查看、还原或彻底清理当前网盘已删除的文件",
                        onClick = { openManagement(ManagementPage.RECYCLE) },
                    )
                    if (hasCloudDownload) {
                        val default = model.app.cloudDownloadDefaults.get(owner)
                        val filter = model.app.cloudDownloadDefaults.filter(owner)
                        CloudInsetDivider()
                        SettingAction(
                            "离线任务列表",
                            "查看 115 云端离线任务进度与状态",
                            onClick = { openManagement(ManagementPage.OFFLINE) },
                        )
                        CloudInsetDivider()
                        SettingAction(
                            "默认云下载目录",
                            "新提交的 115 云下载默认保存到此目录",
                            value = default?.label ?: "根目录",
                            onClick = { cloudFolder = true },
                        )
                        CloudInsetDivider()
                        SettingAction(
                            "提交记录",
                            "查看本机云下载提交结果并对失败项重试",
                            onClick = { submissionHistory = true },
                        )
                        CloudInsetDivider()
                        SettingAction(
                            "磁力文件过滤",
                            if (filterExpanded) "点击收起过滤规则编辑器"
                            else "按关键词、正则、大小或类型自动过滤磁力文件",
                            value =
                                if (filterExpanded) "收起"
                                else if (filter.enabled) "已启用" else "未启用",
                            valueAccent = filter.enabled && !filterExpanded,
                            onClick = { filterExpanded = !filterExpanded },
                        )
                        if (filterExpanded) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = CloudColors.cardSurfaceMuted,
                                border = BorderStroke(0.75.dp, CloudColors.cardBorder),
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(
                                            start = CloudSpacing.md,
                                            end = CloudSpacing.md,
                                            top = CloudSpacing.xs,
                                            bottom = CloudSpacing.md,
                                        ),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(CloudSpacing.md),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CloudFilterSettings(model) { filterExpanded = false }
                                }
                            }
                        }
                    }
                }
            }
        item {
            SettingsCard("播放", "后台续播、进度同步与高动态范围画质") {
                SettingToggle(
                    title = "默认后台播放",
                    subtitle = "切到后台时继续播放；纯音频模式会自动开启",
                    checked = model.autoBackground,
                    onCheckedChange = model::updateAutoBackground,
                )
                if (model.is115) {
                    CloudInsetDivider()
                    SettingToggle(
                        title = "与 115 同步播放进度",
                        subtitle = "同一账号多端续播；同步失败时保留本机记录",
                        checked = model.app.playbackHistory.sync115,
                        onCheckedChange = model.app.playbackHistory::updateSync115,
                    )
                }
                if (model.is115) {
                    CloudInsetDivider()
                    SettingChoice(
                        "HDR / 杜比视界",
                        "选择原片 HDR 输出或系统 SDR 色彩映射策略",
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
        }
        item {
            SettingsCard("存储与缓存", "本地下载目录、离线缓存与搜索记录") {
                SettingAction(
                    "下载位置",
                    "文件下载到本地设备的保存目录",
                    value = model.downloadFolderName,
                    onClick = chooseDownloadFolder,
                )
                CloudInsetDivider()
                SettingChoice(
                    "缓存大小上限",
                    "超出上限后自动清理较早的缩略图与目录缓存",
                    "${model.app.cacheLimitMb} MB",
                    listOf(64, 128, 256, 512, 1024),
                    model.app.cacheLimitMb,
                    { "$it MB" },
                ) {
                    model.changeCacheLimit(it)
                }
                CloudInsetDivider()
                SettingAction(
                    "清理缓存",
                    "清除头像、缩略图、目录列表与文本预览缓存",
                    value = bytes(model.cacheBytes),
                    onClick = { model.clearCache() },
                )
                CloudInsetDivider()
                SettingAction(
                    "搜索历史",
                    "清空当前账号的全部盘内搜索记录",
                    value = "${model.history.size} 条",
                    onClick = { model.removeHistory(model.history.toSet()) },
                )
            }
        }
        if (model.hasSession)
            item {
                Surface(
                    onClick = { logout = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = CloudColors.dangerContainer,
                    border = BorderStroke(0.75.dp, CloudColors.danger.copy(alpha = 0.25f)),
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "退出登录",
                            color = CloudColors.danger,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        item {
            Text(
                "简盘 · v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = CloudMuted.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
            )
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
        }
    }
    if (logout)
        CloudDialog(
            onDismissRequest = { logout = false },
            title = { Text("退出当前账号？") },
            text = { Text("传输将暂停，当前账号的本机登录状态会被清除，网盘与已下载文件不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        logout = false
                        model.logout()
                    }
                ) {
                    Text("退出", color = CloudRed)
                }
            },
            dismissButton = { TextButton(onClick = { logout = false }) { Text("取消") } },
        )
}

@Composable
private fun AccountCard(model: CloudModel, addAccount: (CloudProvider) -> Unit) {
    val account = model.account
    val palette = CloudColors
    var adding by remember { mutableStateOf(false) }
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.horizontalGradient(listOf(palette.heroStart, palette.heroEnd)))
                .border(1.dp, palette.cardBorder, RoundedCornerShape(24.dp))
    ) {
        Column(Modifier.padding(CloudSpacing.lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            ) {
                AccountAvatar(model, 54.dp, "账号头像", showBadge = true)
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                ) {
                    Text(
                        account?.name ?: "未登录",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        model.app.profile.provider.label +
                            if (account == null) ""
                            else if (account.vip > 0) " · 会员用户" else " · 普通用户",
                        style = MaterialTheme.typography.bodySmall,
                        color = CloudMuted,
                    )
                }
                Box {
                    Surface(
                        onClick = { adding = true },
                        shape = CircleShape,
                        color = palette.cardSurface,
                        border = BorderStroke(0.75.dp, palette.cardBorder),
                    ) {
                        Text(
                            "添加网盘",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = CloudBlue,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                    CloudDropdownMenu(adding, { adding = false }) {
                        CloudProvider.entries.forEach { provider ->
                            DropdownMenuItem(
                                text = { Text("添加${provider.label}账号") },
                                onClick = { adding = false; addAccount(provider) },
                            )
                        }
                    }
                }
            }
            if (account != null) {
                Spacer(Modifier.height(CloudSpacing.lg))
                val ratio =
                    if (account.total > 0) (account.used.toFloat() / account.total).coerceIn(0f, 1f)
                    else null
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.cardSurface.copy(alpha = if (palette.isDark) 0.7f else 0.85f),
                    border = BorderStroke(0.75.dp, palette.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(horizontal = CloudSpacing.md, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                if (account.total > 0) "已用 ${bytes(account.used)} / ${bytes(account.total)}"
                                else "已用 ${bytes(account.used)} · 总容量未知",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (ratio != null) {
                                Text(
                                    "${(ratio * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CloudBlue,
                                )
                            }
                        }
                        if (ratio != null) {
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = CloudBlue,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    description: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = CloudColors
    val (icon, tint, container) =
        when (title) {
            "通用" -> Triple("settings", palette.document, palette.documentContainer)
            "账号" -> Triple("account", palette.audio, palette.audioContainer)
            "网盘与云下载",
            "网盘管理" -> Triple("download", palette.image, palette.imageContainer)
            "播放" -> Triple("video", palette.video, palette.videoContainer)
            "存储与缓存" -> Triple("empty", palette.warning, palette.warningContainer)
            else -> Triple("folder", palette.folder, palette.folderContainer)
        }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
        Row(
            Modifier.padding(start = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            CloudIconBadge(
                icon,
                tint,
                container,
                boxSize = 26.dp,
                iconSize = 14.dp,
                shape = RoundedCornerShape(8.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (description.isNotBlank()) {
                    Text(
                        description,
                        style = MaterialTheme.typography.labelSmall,
                        color = CloudMuted,
                    )
                }
            }
        }
        CloudCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(Modifier.padding(vertical = CloudSpacing.xs), content = content)
        }
    }
}

@Composable
private fun SettingToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 66.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = CloudSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingAction(
    title: String,
    subtitle: String,
    value: String = "",
    valueAccent: Boolean = false,
    onClick: () -> Unit,
) {
    val inlineValue = value.length > 7
    val pillFg: Color =
        if (valueAccent) CloudBlue else MaterialTheme.colorScheme.onSurfaceVariant
    val pillBg: Color =
        if (valueAccent) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 66.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = title }
                .padding(horizontal = CloudSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (value.isNotBlank() && inlineValue) {
                CloudPillTag(value, pillFg, pillBg)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CloudMuted)
        }
        if (value.isNotBlank() && !inlineValue) {
            CloudPillTag(value, pillFg, pillBg)
        }
        CloudIcon("chevron", CloudMuted, 16.dp)
    }
}

@Composable
private fun <T> SettingChoice(
    title: String,
    subtitle: String,
    value: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    note: String = "",
    choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingAction(title, subtitle, value = value, valueAccent = true) { expanded = true }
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
