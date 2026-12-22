package dev.jianpan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.ActionButton
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudRed
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun LocalAccountsDialog(model: CloudModel, close: () -> Unit) {
    val profiles = model.app.profiles
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }
    val target = profiles.entries.firstOrNull { it.id == removingId }
    if (target != null) {
        CloudDialog(
            onDismissRequest = { removingId = null },
            title = { Text("从本机删除账号？", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Text(
                    "将移除「${target.name}」（${target.provider.label}）的本机登录信息。网盘文件和已下载的文件会保留。",
                    style = CloudType.bodyMedium,
                    color = CloudMuted,
                )
            },
            confirmButton = {
                ActionButton(
                    modifier = Modifier.fillMaxWidth(),
                    danger = true,
                    onClick = {
                        removingId = null
                        model.removeAccount(target.id)
                    },
                ) {
                    Text("确认删除", color = CloudRed)
                }
            },
            dismissButton = {
                ActionButton(modifier = Modifier.fillMaxWidth(), secondary = true, onClick = { removingId = null }) { Text("取消") }
            },
        )
    } else {
        CloudDialog(
            onDismissRequest = close,
            sheet = true,
            title = { Text("管理网盘账号", style = CloudType.titleLarge, color = CloudColors.primary) },
            text = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = CloudSpacing.panelMax)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                ) {
                    if (profiles.entries.isEmpty()) Text("暂无已添加账号", color = CloudMuted, style = CloudType.bodyMedium)
                    profiles.entries.forEach { profile ->
                        val current = profiles.activeId == profile.id
                        CloudCard(
                            selected = current,
                            cornerRadius = CloudRadius.md,
                            containerColor = CloudColors.cardSurfaceMuted,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = CloudSpacing.navigation)
                                    .padding(
                                        start = CloudSpacing.md,
                                        end = CloudSpacing.compact,
                                        top = CloudSpacing.compact,
                                        bottom = CloudSpacing.compact,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                            ) {
                                ProviderIcon(profile.provider, CloudSpacing.xl, null)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        profile.name,
                                        style = CloudType.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = CloudColors.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        profile.provider.label + if (current) " · 当前" else "",
                                        style = CloudType.bodySmall,
                                        color = CloudMuted,
                                    )
                                }
                                CloudTextButton(
                                    onClick = { removingId = profile.id },
                                    color = CloudRed,
                                    modifier = Modifier.semantics {
                                        contentDescription = "删除${profile.provider.label}账号 ${profile.name}"
                                    },
                                ) {
                                    Text("删除", style = CloudType.labelMedium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { ActionButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("完成") } },
        )
    }
}
