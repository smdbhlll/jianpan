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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    BackHandler { if (canGoBack) close() }
    Scaffold(
        modifier = Modifier.fillMaxSize().semantics { contentDescription = "独立管理页面" },
        containerColor = CloudBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        fontSize = 20.sp,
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
                expandedHeight = 52.dp,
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
            Modifier.fillMaxSize().padding(padding).cloudLoadingEdge(refreshing),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.widthIn(max = CloudSpacing.contentWidth).fillMaxSize(), content = content)
        }
    }
}
