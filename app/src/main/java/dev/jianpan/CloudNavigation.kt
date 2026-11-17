package dev.jianpan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class CloudDestination(val page: Int, val label: String, val icon: String)

/** Compact tabs retain full 48dp touch targets and expose their selection to accessibility. */
@Composable
internal fun CloudNavigation(page: Int, is115: Boolean, select: (Int) -> Unit) {
    val destinations =
        listOf(CloudDestination(0, "首页", "home")) +
            (if (is115) listOf(CloudDestination(3, "磁力搜索", "search")) else emptyList()) +
            listOf(CloudDestination(1, "传输", "transfer"), CloudDestination(2, "设置", "settings"))
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = CloudSpacing.contentWidth)
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("compactBottomBar")
                ) {
                    destinations.forEach { destination ->
                        val selected = page == destination.page
                        val color = if (selected) CloudBlue else CloudMuted
                        Column(
                            Modifier.weight(1f).fillMaxHeight().selectable(
                                selected,
                                role = Role.Tab,
                            ) {
                                select(destination.page)
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier.width(52.dp)
                                    .height(27.dp)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else androidx.compose.ui.graphics.Color.Transparent,
                                        MaterialTheme.shapes.medium,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                CloudIcon(destination.icon, color, 20.dp)
                            }
                            Text(
                                destination.label,
                                color = color,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight =
                                    if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
