package dev.jianpan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.jianpan.*

enum class ManagementPage {
    RECYCLE,
    OFFLINE,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagementScaffold(
    title: String,
    close: () -> Unit,
    refresh: () -> Unit,
    refreshing: Boolean,
    canGoBack: Boolean = true,
    embedded: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    BackHandler { if (canGoBack) close() }
    Scaffold(
        modifier = Modifier.fillMaxSize().semantics { contentDescription = "独立管理页面" },
        contentWindowInsets = WindowInsets(0),
        containerColor = CloudBg,
        topBar = {
            if (!embedded) TopAppBar(
                title = {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = close,
                        enabled = canGoBack,
                        modifier = Modifier.semantics { contentDescription = "返回设置" },
                    ) {
                        CloudIcon("back")
                    }
                },
                actions = {
                    actions()
                    TextButton(onClick = refresh, enabled = !refreshing) { Text("刷新") }
                },
                windowInsets = WindowInsets(0),
                expandedHeight = CloudSpacing.row,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = CloudBg,
                        scrolledContainerColor = CloudBg,
                    ),
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).loadingPulse(refreshing && !embedded),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (embedded) CloudRefresh(refreshing, refresh, content = content)
            else Box(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize(), content = content)
        }
    }
}
