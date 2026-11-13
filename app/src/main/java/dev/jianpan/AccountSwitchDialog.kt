package dev.jianpan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jianpan.core.CloudProvider
import dev.jianpan.ui.CloudModel

@Composable
fun AccountSwitchDialog(
    model: CloudModel,
    close: () -> Unit,
    add: (CloudProvider) -> Unit,
    select: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("账号与网盘") },
        text = {
            Column {
                Text("各账号独立保存登录状态，切换后可继续使用。", fontSize = 13.sp)
                LazyColumn(
                    Modifier.heightIn(max = 300.dp).padding(vertical = 12.dp).semantics {
                        contentDescription = "账号列表"
                    }
                ) {
                    items(model.app.profiles.entries, key = { it.id }) { profile ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { select(profile.id) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = model.app.profile.id == profile.id,
                                onClick = null,
                            )
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(profile.provider.label)
                                Text(
                                    profile.name,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                )
                            }
                            if (model.app.profile.id == profile.id)
                                Text(
                                    "当前",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                )
                        }
                    }
                }
                CloudProvider.entries.forEach { provider ->
                    TextButton(onClick = { add(provider) }, modifier = Modifier.fillMaxWidth()) {
                        Text("添加${provider.label}账号")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}
