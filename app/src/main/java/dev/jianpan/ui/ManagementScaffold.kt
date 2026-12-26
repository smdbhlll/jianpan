package dev.jianpan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.jianpan.CloudBg
import dev.jianpan.CloudColors
import dev.jianpan.CloudIcon
import dev.jianpan.CloudRefresh
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextButton
import dev.jianpan.CloudType
import dev.jianpan.LocalPageScrollBehavior
import dev.jianpan.LocalTopBarPadding
import dev.jianpan.loadingPulse
import dev.jianpan.rememberMiuixBackdrop
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults

enum class ManagementPage {
    SPACE,
    RECYCLE,
    OFFLINE,
}

@Composable
fun ManagementScaffold(
    title: String,
    close: () -> Unit,
    refresh: () -> Unit,
    refreshing: Boolean,
    refreshLabel: String = "刷新",
    canGoBack: Boolean = true,
    embedded: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    BackHandler { if (canGoBack) close() }
    if (embedded) {
        CloudRefresh(refreshing, refresh, inset = LocalTopBarPadding.current, content = content)
        return
    }
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState(initialHeightOffsetLimit = 0f))
    val backdrop = rememberMiuixBackdrop()
    val surfaceColor = CloudBg
    val bandBrush = remember(surfaceColor) { GlassTopAppBarDefaults.bandBrush(surfaceColor) }
    Scaffold(
        modifier = Modifier.fillMaxSize().semantics { contentDescription = "独立管理页面" },
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
        containerColor = CloudBg,
        topBar = {
            GlassTopAppBar(
                title = title,
                largeTitle = title,
                expandable = false,
                progressiveBlur = backdrop != null,
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
                bandBrush = bandBrush,
                defaultWindowInsetsPadding = false,
                navigationIcon = {
                    GlassIconButton(
                        onClick = { if (canGoBack) close() },
                        modifier = Modifier.semantics { contentDescription = "返回设置" },
                    ) {
                        CloudIcon("back", CloudColors.primary, CloudSpacing.icon)
                    }
                },
                actions = {
                    actions()
                    CloudTextButton(onClick = refresh, enabled = !refreshing) {
                        Text(refreshLabel, style = CloudType.labelMedium)
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        CompositionLocalProvider(LocalPageScrollBehavior provides scrollBehavior) {
            Box(
                Modifier.fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .background(CloudBg)
                    .padding(padding)
                    .loadingPulse(refreshing),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize(), content = content)
            }
        }
    }
}
