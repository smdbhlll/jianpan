package dev.jianpan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.CloudColors
import dev.jianpan.CloudDialog
import dev.jianpan.CloudMuted

@Composable
internal fun LocalAccountsDialog(model: CloudModel, close: () -> Unit) {
    val profiles = model.app.profiles
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }
    val target = profiles.entries.firstOrNull { it.id == removingId }
    if (target != null) {
        CloudDialog(
            onDismissRequest = { removingId = null },
            title = { Text("从本机删除账号？") },
            text = { Text("将移除「${target.name}」（${target.provider.label}）的本机登录信息。网盘文件和已下载的文件会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        removingId = null
                        model.removeAccount(target.id)
                    }
                ) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { removingId = null }) { Text("取消") } },
        )
    } else {
        CloudDialog(
            onDismissRequest = close,
            title = { Text("管理网盘账号") },
            text = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (profiles.entries.isEmpty()) Text("暂无已添加账号", color = CloudMuted)
                    profiles.entries.forEach { profile ->
                        val current = profiles.activeId == profile.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color =
                                if (current) CloudColors.selectedSurface
                                else CloudColors.cardSurfaceMuted,
                            border =
                                BorderStroke(
                                    0.75.dp,
                                    if (current) CloudColors.selectedBorder
                                    else CloudColors.cardBorder,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ProviderIcon(profile.provider, 24.dp, null)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        profile.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        profile.provider.label + if (current) " · 当前" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CloudMuted,
                                    )
                                }
                                TextButton(
                                    onClick = { removingId = profile.id },
                                    modifier =
                                        Modifier.semantics {
                                            contentDescription =
                                                "删除${profile.provider.label}账号 ${profile.name}"
                                        },
                                ) {
                                    Text("删除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("完成") } },
        )
    }
}
