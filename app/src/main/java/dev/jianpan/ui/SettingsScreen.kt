package dev.jianpan.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.AccountSwitcher
import dev.jianpan.ActionButton
import dev.jianpan.BuildConfig
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudDropdownMenu
import dev.jianpan.CloudIcon
import dev.jianpan.CloudIconBadge
import dev.jianpan.CloudInsetDivider
import dev.jianpan.CloudMenuChoice
import dev.jianpan.CloudMenuNote
import dev.jianpan.CloudMuted
import dev.jianpan.CloudPillTag
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSegmentedControl
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudType
import dev.jianpan.DestinationDialog
import dev.jianpan.LocalClearance
import dev.jianpan.LocalMiuixBackdrop
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.SmoothProgress
import dev.jianpan.ThemeMode
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.bytes
import dev.jianpan.pressable
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun SettingsScreen(
    model: CloudModel,
    login: () -> Unit,
    cookie: () -> Unit,
    chooseDownloadFolder: () -> Unit,
    addAccount: (CloudProvider) -> Unit,
    listState: LazyListState,
    openManagement: (ManagementPage) -> Unit,
) {
    val context = LocalContext.current
    val activity = androidx.activity.compose.LocalActivity.current as? dev.jianpan.PrivacyActivity
    val owner = model.app.session.accountId()
    var logout by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var manageAccounts by rememberSaveable { mutableStateOf(false) }
    var cloudFolder by remember { mutableStateOf(false) }
    var submissionHistory by remember(owner) { mutableStateOf(false) }
    var filterExpanded by rememberSaveable(owner) { mutableStateOf(false) }
    val topPadding = LocalTopBarPadding.current
    BackHandler(filterExpanded) { filterExpanded = false }
    if (manageAccounts) LocalAccountsDialog(model) { manageAccounts = false }
    if (submissionHistory) CloudSubmissionHistoryDialog(model) { submissionHistory = false }
    LaunchedEffect(Unit) { model.readCacheUsage() }
    LazyColumn(
        Modifier.fillMaxSize().cloudScrollPhysics(LocalPageScrollBehavior.current),
        state = listState,
        overscrollEffect = null,
        contentPadding = PaddingValues(
            start = CloudSpacing.lg,
            end = CloudSpacing.lg,
            top = topPadding + CloudSpacing.sm,
            bottom = LocalClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
    ) {
        item(key = "account", contentType = "settings") { AccountCard(model, addAccount) }
        item(key = "privacy", contentType = "settings") {
            SettingsCard("隐私与安全", "lock", CloudColors.archive, CloudColors.archiveContainer) {
                SettingToggle(
                    title = "应用隐私锁",
                    subtitle = "启动和从后台返回时验证指纹等生物识别或锁屏密码，开启后隐藏最近任务预览并禁止截图",
                    checked = model.app.privacyLock.enabled,
                    onCheckedChange = { enable -> activity?.changePrivacyLock(enable, model::showMessage) },
                )
            }
        }
        item(key = "appearance", contentType = "settings") {
            SettingsCard("外观与交互", "appearance", CloudBlue, CloudColors.selectedSurface) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.tiny)) {
                        Text("主题模式", style = CloudType.titleSmall, color = CloudColors.primary)
                        Text("切换浅色、深色或跟随系统外观", style = CloudType.bodySmall, color = CloudMuted)
                    }
                    CloudSegmentedControl(
                        options = ThemeMode.entries,
                        selected = model.app.themeMode,
                        label = { it.label },
                        onSelect = { model.app.setTheme(it) },
                    )
                }
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingChoice(
                    title = "默认资源搜索",
                    subtitle = "进入资源搜索页时默认打开的分类",
                    options = ResourceTab.entries,
                    selected = model.defaultResourceTab,
                    label = { it.label },
                    choose = model::updateDefaultResourceTab,
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingAction(
                    "外部分享链接跳转",
                    "在系统「默认打开」中允许接管 115 与百度分享链接",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                ),
                            )
                        }.onFailure {
                            model.error = "请在系统设置 → 应用 → 简盘 → 默认打开中允许打开 115 和百度网盘链接"
                        }
                    },
                )
            }
        }
        item(key = "identity", contentType = "settings") {
            val accountCount = model.app.profiles.entries.size
            SettingsCard("账号管理", "account", CloudColors.document, CloudColors.documentContainer) {
                SettingAction(
                    "管理网盘账号",
                    "查看或移除本机保存的百度与 115 账号",
                    value = if (accountCount > 0) "${accountCount} 个" else "未添加",
                    onClick = { manageAccounts = true },
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingAction(
                    "登录信息备份",
                    "使用密码加密导入或导出本机账号会话",
                    onClick = { context.startActivity(Intent(context, LoginBackupActivity::class.java)) },
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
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
                    CloudInsetDivider(startIndent = CloudSpacing.lg)
                    SettingAction(
                        "CK / Cookie 登录",
                        "手动粘贴百度 Cookie 作为备用登录方式",
                        onClick = cookie,
                    )
                }
                if (model.hasSession) {
                    CloudInsetDivider(startIndent = CloudSpacing.lg)
                    SettingAction(
                        "刷新账号信息",
                        "重新同步当前账号的会员状态与空间容量",
                        onClick = { model.verify() },
                    )
                }
            }
        }
        if (model.hasSession) {
            item(key = "offline", contentType = "settings") {
                val hasCloudDownload = model.is115 && owner.isNotBlank()
                SettingsCard(
                    if (hasCloudDownload) "网盘与云下载" else "网盘管理",
                    "offline",
                    if (model.is115) CloudColors.pan115 else CloudColors.baidu,
                    if (model.is115) CloudColors.pan115Container else CloudColors.baiduContainer,
                ) {
                    SettingAction(
                        "网盘空间分析",
                        "按类型统计占用，查找大文件、重复文件和空文件夹",
                        onClick = { openManagement(ManagementPage.SPACE) },
                    )
                    CloudInsetDivider(startIndent = CloudSpacing.lg)
                    SettingAction(
                        "回收站管理",
                        "查看、还原或彻底清理当前网盘已删除的文件",
                        onClick = { openManagement(ManagementPage.RECYCLE) },
                    )
                    if (hasCloudDownload) {
                        val default = model.app.cloudDownloadDefaults.get(owner)
                        val filter = model.app.cloudDownloadDefaults.filter(owner)
                        CloudInsetDivider(startIndent = CloudSpacing.lg)
                        SettingAction(
                            "离线任务列表",
                            "查看 115 云端离线任务进度与状态",
                            onClick = { openManagement(ManagementPage.OFFLINE) },
                        )
                        CloudInsetDivider(startIndent = CloudSpacing.lg)
                        SettingAction(
                            "默认云下载目录",
                            "新提交的 115 云下载默认保存到此目录",
                            value = default?.label ?: "根目录",
                            onClick = { cloudFolder = true },
                        )
                        CloudInsetDivider(startIndent = CloudSpacing.lg)
                        SettingAction(
                            "提交记录",
                            "查看本机云下载提交结果并对失败项重试",
                            onClick = { submissionHistory = true },
                        )
                        CloudInsetDivider(startIndent = CloudSpacing.lg)
                        SettingAction(
                            "磁力文件过滤",
                            if (filterExpanded) "点击收起过滤规则编辑器"
                            else "按关键词、正则、大小或类型自动过滤磁力文件",
                            value = if (filterExpanded) "收起" else if (filter.enabled) "已启用" else "未启用",
                            valueAccent = filter.enabled && !filterExpanded,
                            onClick = { filterExpanded = !filterExpanded },
                        )
                        if (filterExpanded) {
                            CloudCard(
                                cornerRadius = CloudRadius.task,
                                containerColor = CloudColors.cardSurfaceMuted,
                                modifier = Modifier.fillMaxWidth().padding(
                                    start = CloudSpacing.md,
                                    end = CloudSpacing.md,
                                    top = CloudSpacing.xs,
                                    bottom = CloudSpacing.md,
                                ),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(CloudSpacing.md),
                                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                                ) {
                                    CloudFilterSettings(model) { filterExpanded = false }
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "playback", contentType = "settings") {
            SettingsCard("播放与高级设置", "video", CloudColors.video, CloudColors.videoContainer) {
                SettingToggle(
                    title = "默认后台播放",
                    subtitle = "视频切到后台时继续播放；音乐和仅音频模式自动开启",
                    checked = model.autoBackground,
                    onCheckedChange = model::updateAutoBackground,
                )
                if (model.is115) {
                    CloudInsetDivider(startIndent = CloudSpacing.lg)
                    SettingToggle(
                        title = "与 115 同步播放进度",
                        subtitle = "同一账号多端续播；同步失败时保留本机记录",
                        checked = model.app.playbackHistory.sync115,
                        onCheckedChange = model.app.playbackHistory::updateSync115,
                    )
                    CloudInsetDivider(startIndent = CloudSpacing.lg)
                    SettingChoice(
                        title = "HDR / 杜比视界",
                        subtitle = "系统 SDR 映射需要 Android 12 及设备支持，切换后重新打开视频生效",
                        options = dev.jianpan.playback.HdrMode.entries,
                        selected = model.hdrMode,
                        label = { it.label },
                        choose = model::updateHdrMode,
                    )
                }
            }
        }
        item(key = "storage", contentType = "settings") {
            SettingsCard("传输与存储", "download", CloudColors.image, CloudColors.imageContainer) {
                SettingAction(
                    "下载位置",
                    "文件下载到本地设备的保存目录",
                    value = model.downloadFolderName,
                    onClick = chooseDownloadFolder,
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingChoice(
                    title = "缓存大小上限",
                    subtitle = "超出上限后自动清理较早的缩略图与目录缓存",
                    options = listOf(64, 128, 256, 512, 1024),
                    selected = model.app.cacheLimitMb,
                    label = { "$it MB" },
                    choose = model::changeCacheLimit,
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingAction(
                    "清理缓存",
                    "清除头像、缩略图、目录列表与文本预览缓存",
                    value = bytes(model.cacheBytes),
                    onClick = {
                        if (model.cacheBytes > 0) confirmClearCache = true
                        else model.showMessage("当前没有可清理的缓存")
                    },
                )
                CloudInsetDivider(startIndent = CloudSpacing.lg)
                SettingAction(
                    "搜索历史",
                    "清空当前账号的全部盘内搜索记录",
                    value = "${model.history.size} 条",
                    onClick = {
                        if (model.history.isNotEmpty()) confirmClearHistory = true
                        else model.showMessage("当前没有搜索历史")
                    },
                )
            }
        }
        if (model.hasSession) {
            item(key = "logout", contentType = "settings") {
                CloudCard(
                    cornerRadius = CloudRadius.task,
                    containerColor = CloudColors.dangerContainer,
                    borderColor = CloudColors.danger.copy(alpha = 0.25f),
                    pressFeedback = PressFeedbackType.Sink,
                    onClick = { logout = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = CloudSpacing.control),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("退出登录", color = CloudColors.danger, style = CloudType.labelLarge)
                    }
                }
            }
        }
        item(key = "version", contentType = "settings") {
            Text(
                "简盘 · v${BuildConfig.VERSION_NAME}",
                style = CloudType.labelSmall,
                color = CloudMuted.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = CloudSpacing.stroke, bottom = CloudSpacing.compact),
            )
        }
    }
    if (cloudFolder) {
        val currentOwner = model.app.session.accountId()
        val default = model.app.cloudDownloadDefaults.get(currentOwner)
        DestinationDialog(
            model,
            "选择默认云下载目录",
            { cloudFolder = false },
            initialPath = default?.path ?: "/",
        ) { path ->
            model.app.cloudDownloadDefaults.set(currentOwner, path, model.api.displayPath(path))
            cloudFolder = false
        }
    }
    if (confirmClearCache) {
        CloudDialog(
            onDismissRequest = { confirmClearCache = false },
            title = { Text("清理本地缓存？", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Text(
                    "将清除约 ${bytes(model.cacheBytes)} 的头像、缩略图、目录与文本预览缓存，不影响网盘文件与已下载内容。",
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        confirmClearCache = false
                        model.clearCache()
                    },
                ) { Text("清理") }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { confirmClearCache = false }) { Text("取消") }
            },
        )
    }
    if (confirmClearHistory) {
        CloudDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("清空搜索历史？", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Text(
                    "将清除当前账号保存的 ${model.history.size} 条盘内搜索记录。",
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    danger = true,
                    onClick = {
                        confirmClearHistory = false
                        model.removeHistory(model.history.toSet())
                    },
                ) { Text("清空", color = CloudRed) }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { confirmClearHistory = false }) { Text("取消") }
            },
        )
    }
    if (logout) {
        CloudDialog(
            onDismissRequest = { logout = false },
            title = { Text("退出当前账号？", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Text(
                    "传输将暂停，当前账号的本机登录状态会被清除，网盘与已下载文件不受影响。",
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    danger = true,
                    onClick = {
                        logout = false
                        model.logout()
                    },
                ) {
                    Text("退出", color = CloudRed)
                }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { logout = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AccountCard(model: CloudModel, addAccount: (CloudProvider) -> Unit) {
    val account = model.account
    val palette = CloudColors
    val active = model.app.profile
    val start = if (model.is115) palette.hero115Start else palette.heroBaiduStart
    var adding by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    CloudCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(start, palette.cardSurface)))
                .padding(CloudSpacing.lg),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            ) {
                AccountSwitcher(model, CloudSpacing.avatar, "账号头像，切换网盘")
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                ) {
                    Text(
                        account?.name ?: "未登录",
                        style = CloudType.titleLarge,
                        color = palette.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        model.app.profile.provider.label +
                            if (account == null) ""
                            else if (account.vip > 0) " · 会员用户" else " · 普通用户",
                        style = CloudType.bodySmall,
                        color = CloudMuted,
                    )
                }
            }
            Spacer(Modifier.height(CloudSpacing.md))
            Row(
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (model.app.profiles.entries.size > 1) {
                    Box {
                        ActionButton(
                            onClick = { switching = true },
                            secondary = true,
                            compact = true,
                        ) {
                            Text("切换账号", style = CloudType.labelMedium)
                            Spacer(Modifier.padding(horizontal = CloudSpacing.thin))
                            CloudIcon("down", CloudMuted, CloudSpacing.lg)
                        }
                        CloudDropdownMenu(switching, { switching = false }) {
                            CloudMenuNote("切换当前账号")
                            model.app.profiles.entries.forEach { profile ->
                                val current = active.id == profile.id
                                CloudMenuChoice(profile.name, current, profile.provider.label + if (current) " · 当前" else "") {
                                    switching = false
                                    if (!current) model.switchProfile(profile.id)
                                    model.fusion.chooseSource(profile.provider)
                                }
                            }
                        }
                    }
                }
                Box {
                    CloudCard(
                        cornerRadius = CloudRadius.pill,
                        containerColor = palette.selectedSurface,
                        borderColor = CloudBlue.copy(alpha = 0.20f),
                        pressFeedback = PressFeedbackType.Sink,
                        onClick = { adding = true },
                    ) {
                        Row(
                            Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
                        ) {
                            CloudIcon("add", CloudBlue, CloudSpacing.lg)
                            Text(
                                "添加网盘",
                                style = CloudType.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = CloudBlue,
                            )
                        }
                    }
                    CloudDropdownMenu(adding, { adding = false }, alignment = PopupPositionProvider.Align.Start) {
                        CloudProvider.entries.forEach { provider ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .pressable {
                                        adding = false
                                        addAccount(provider)
                                    }
                                    .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                            ) {
                                ProviderIcon(provider, CloudSpacing.inset, null)
                                Text("添加${provider.label}账号", style = CloudType.bodyLarge, color = palette.primary)
                            }
                        }
                    }
                }
            }
            if (account != null) {
                Spacer(Modifier.height(CloudSpacing.md))
                val ratio =
                    if (account.total > 0) (account.used.toFloat() / account.total).coerceIn(0f, 1f)
                    else null
                CloudCard(
                    cornerRadius = CloudRadius.task,
                    containerColor = palette.cardSurfaceMuted,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.insetSmall),
                        verticalArrangement = Arrangement.spacedBy(CloudSpacing.compact),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val remainText = if (account.total > 0) {
                                val remain = (account.total - account.used).coerceAtLeast(0L)
                                "已用 ${bytes(account.used)} / ${bytes(account.total)} · 可用 ${bytes(remain)}"
                            } else "已用 ${bytes(account.used)} · 总容量未知"
                            Text(
                                remainText,
                                style = CloudType.bodySmall,
                                color = palette.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (ratio != null) {
                                Text(
                                    "${(ratio * 100).toInt()}%",
                                    style = CloudType.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (model.is115) palette.pan115 else palette.baidu,
                                    modifier = Modifier.padding(start = CloudSpacing.sm),
                                )
                            }
                        }
                        if (ratio != null) {
                            SmoothProgress(
                                ratio,
                                color = if (ratio >= .9f) palette.warning else if (model.is115) palette.pan115 else palette.baidu,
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
    icon: String,
    iconTint: Color,
    iconBg: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
        Row(
            Modifier.padding(start = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            CloudIconBadge(
                icon = icon,
                tint = iconTint,
                containerColor = iconBg,
                boxSize = CloudSpacing.emphasis,
                iconSize = CloudSpacing.lg,
                cornerRadius = CloudRadius.xs,
            )
            SmallTitle(
                text = title,
                insideMargin = PaddingValues(vertical = CloudSpacing.xs),
            )
        }
        CloudCard(Modifier.fillMaxWidth()) {
            Column(content = content)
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
    SwitchPreference(
        title = title,
        summary = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        switchColors = SwitchDefaults.switchColors(checkedTrackColor = CloudBlue),
    )
}

@Composable
private fun SettingAction(
    title: String,
    subtitle: String,
    value: String = "",
    valueAccent: Boolean = false,
    onClick: () -> Unit,
) {
    val pillFg = if (valueAccent) CloudBlue else CloudMuted
    val pillBg = if (valueAccent) MiuixTheme.colorScheme.primaryContainer else MiuixTheme.colorScheme.surfaceContainerHigh
    ArrowPreference(
        title = title,
        summary = subtitle,
        modifier = Modifier.semantics { contentDescription = title },
        endActions = {
            if (value.isNotBlank()) {
                CloudPillTag(
                    text = value,
                    color = pillFg,
                    containerColor = pillBg,
                    modifier = Modifier.padding(end = CloudSpacing.xs),
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun <T> SettingChoice(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    choose: (T) -> Unit,
) {
    val items = remember(options) { options.map(label) }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val backdrop = LocalMiuixBackdrop.current
    if (backdrop != null) {
        GlassDropdownPreference(
            title = title,
            summary = subtitle,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index -> options.getOrNull(index)?.let(choose) },
            backdrop = backdrop,
        )
    } else {
        WindowDropdownPreference(
            title = title,
            summary = subtitle,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index -> options.getOrNull(index)?.let(choose) },
        )
    }
}
