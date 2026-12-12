package dev.jianpan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import dev.jianpan.ui.CloudModel
import dev.jianpan.ui.ProviderIcon

@Composable
internal fun AccountAvatar(
    model: CloudModel,
    size: Dp,
    description: String? = null,
    showBadge: Boolean = false,
) {
    val owner = model.app.session.accountId()
    val avatars by model.app.avatars.images.collectAsState()
    val avatar = avatars[owner]
    val url = model.account?.avatar.orEmpty()
    LaunchedEffect(owner, url) { model.app.loadAvatar(url) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize()
                .clip(CircleShape)
                .background(CloudColors.cardSurface)
                .border(CloudSpacing.thin, CloudColors.cardBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (avatar == null && !showBadge) CloudIcon("account", CloudMuted, size * .8f)
            else if (avatar == null) ProviderIcon(model.app.profile.provider, size * .72f, null)
            else Image(
                bitmap = remember(avatar) { avatar.asImageBitmap() },
                contentDescription = description,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (showBadge && avatar != null) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .size(size * 0.42f)
                    .clip(CircleShape)
                    .background(CloudColors.cardSurface)
                    .border(CloudSpacing.thin, CloudColors.cardBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                ProviderIcon(model.app.profile.provider, size * 0.30f, null)
            }
        }
    }
}

@Composable
internal fun AccountSettingsButton(model: CloudModel, onClick: () -> Unit) {
    IconButton(onClick, Modifier.semantics { contentDescription = "账号设置" }) {
        AccountAvatar(model, CloudSpacing.avatarSmall)
    }
}

@Composable
internal fun AccountSwitcher(model: CloudModel, size: Dp = CloudSpacing.avatarSmall, label: String = "切换网盘") {
    val active = model.app.profile
    var expanded by remember(active.id) { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(size.coerceAtLeast(CloudSpacing.touch)).semantics {
                contentDescription = label
                stateDescription = "${active.provider.label} · ${active.name}"
            },
        ) { AccountAvatar(model, size, showBadge = true) }
        CloudDropdownMenu(
            expanded, { expanded = false },
            modifier = Modifier.semantics { contentDescription = "账号列表" },
        ) {
            CloudMenuNote("账号与网盘")
            if (model.app.profiles.entries.isEmpty()) CloudMenuNote("暂无已添加账号")
            model.app.profiles.entries.forEach { profile ->
                val current = active.id == profile.id
                CloudMenuChoice(profile.name, current, profile.provider.label + if (current) " · 当前" else "") {
                    expanded = false
                    if (!current) model.switchProfile(profile.id)
                    model.fusion.chooseSource(profile.provider)
                }
            }
        }
    }
}
