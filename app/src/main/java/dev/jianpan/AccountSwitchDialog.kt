package dev.jianpan

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.jianpan.core.CloudProvider
import dev.jianpan.ui.CloudModel

@Composable
fun AccountSwitchMenu(
    model: CloudModel,
    expanded: Boolean,
    close: () -> Unit,
    add: (CloudProvider) -> Unit,
    select: (String) -> Unit,
) {
    CloudDropdownMenu(
        expanded,
        close,
        modifier = Modifier.semantics { contentDescription = "账号列表" },
    ) {
        CloudMenuNote("账号与网盘")
        model.app.profiles.entries.forEach { profile ->
            CloudMenuChoice(
                profile.name,
                model.app.profile.id == profile.id,
                profile.provider.label + if (model.app.profile.id == profile.id) " · 当前" else "",
            ) {
                select(profile.id)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CloudProvider.entries.forEach { provider ->
            DropdownMenuItem(text = { Text("添加${provider.label}账号") }, onClick = { add(provider) })
        }
    }
}
