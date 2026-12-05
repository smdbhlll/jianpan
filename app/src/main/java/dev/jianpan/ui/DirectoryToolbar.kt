package dev.jianpan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import dev.jianpan.core.parentPath

private val fileTypes = listOf("全部", "视频", "音频", "图片", "其他")
private val sortLabels = listOf("按名称", "按修改时间", "按大小")

@Composable
internal fun DirectoryToolbar(
    model: CloudModel,
    count: Int,
    createFolder: () -> Unit,
    upload: () -> Unit,
) {
    val enabled = model.selected.isEmpty()
    var destinations by remember(model.path, enabled) { mutableStateOf(false) }
    var adding by remember(model.path, enabled) { mutableStateOf(false) }
    val root = model.path == "/"
    Column(Modifier.fillMaxWidth().background(CloudBg).padding(top = 6.dp, bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            if (!root) {
                IconButton(
                    enabled = enabled,
                    onClick = { model.browse(parentPath(model.path)) },
                    modifier = Modifier.semantics { contentDescription = "返回上级文件夹" },
                ) { CloudIcon("back", LocalContentColor.current, 22.dp) }
            }
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .then(
                            if (root) Modifier
                            else Modifier.clickable(enabled, role = Role.Button) { destinations = true }
                                .semantics { contentDescription = "跳转目录" },
                        ),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (root) "全部文件" else model.api.displayPath(model.path).substringAfterLast('/'),
                            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!root) CloudIcon("down", CloudMuted, 18.dp)
                    }
                    Text(
                        if (root || parentPath(model.path) == "/") model.app.profile.provider.label
                        else model.api.displayPath(parentPath(model.path)),
                        style = MaterialTheme.typography.labelMedium,
                        color = CloudMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CloudDropdownMenu(destinations, { destinations = false }) {
                    CloudMenuNote("跳转到上级目录")
                    val ancestors = generateSequence(parentPath(model.path)) {
                        if (it == "/") null else parentPath(it)
                    }.toList().asReversed()
                    ancestors.forEach { path ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (path == "/") "全部文件" else model.api.displayPath(path),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { CloudIcon("folder", CloudMuted, 20.dp) },
                            onClick = {
                                destinations = false
                                model.browse(path)
                            },
                        )
                    }
                }
            }
            Box {
                Button(
                    onClick = { adding = true },
                    enabled = enabled && !model.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = CloudSpacing.md),
                ) {
                    CloudIcon("add", LocalContentColor.current, 20.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("添加", maxLines = 1)
                }
                CloudDropdownMenu(adding, { adding = false }) {
                    DropdownMenuItem(
                        text = { Text("上传文件") },
                        leadingIcon = { CloudIcon("upload", CloudMuted, 20.dp) },
                        onClick = {
                            adding = false
                            upload()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("新建文件夹") },
                        leadingIcon = { CloudIcon("folder", CloudMuted, 20.dp) },
                        onClick = {
                            adding = false
                            createFolder()
                        },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypePicker(model, enabled)
            FileSortPicker(model, enabled)
            Text(
                if (model.listingLoading && count == 0) "" else "$count 项",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = CloudMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun FileTypePicker(model: CloudModel, enabled: Boolean) {
    var expanded by remember(model.path, enabled) { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = model.filter != 0,
            onClick = { expanded = true },
            enabled = enabled,
            shape = CircleShape,
            modifier = Modifier.semantics {
                contentDescription = "筛选文件类型"
                stateDescription = fileTypes[model.filter]
            },
            leadingIcon = { CloudIcon("filter", LocalContentColor.current, 16.dp) },
            label = { Text(if (model.filter == 0) "筛选" else fileTypes[model.filter], maxLines = 1) },
        )
        CloudDropdownMenu(expanded, { expanded = false }) {
            CloudMenuNote("文件类型")
            fileTypes.forEachIndexed { index, label ->
                CloudMenuChoice(label, model.filter == index) {
                    model.filter = index
                    expanded = false
                }
            }
        }
    }
}

@Composable
private fun FileSortPicker(model: CloudModel, enabled: Boolean) {
    var expanded by remember(model.path, enabled) { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { expanded = true },
            enabled = enabled,
            shape = CircleShape,
            leadingIcon = { CloudIcon("sort", LocalContentColor.current, 16.dp) },
            label = { Text("排序", maxLines = 1) },
            colors = AssistChipDefaults.assistChipColors(labelColor = CloudMuted),
            modifier = Modifier.semantics {
                contentDescription = "排序方式"
                stateDescription = "${sortLabels[model.sort]}，${if (model.sortDescending) "降序" else "升序"}"
            },
        )
        CloudDropdownMenu(expanded, { expanded = false }) {
            CloudMenuNote("排序方式")
            sortLabels.forEachIndexed { index, label ->
                val selected = model.sort == index
                val direction = if (model.sortDescending) " ↓" else " ↑"
                CloudMenuChoice(if (selected) label + direction else label, selected) {
                    model.changeSort(index)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SortSwitch("降序排列", model.sortDescending) { model.changeSort(model.sort) }
            SortSwitch("文件夹靠前", model.foldersFirst, model::updateFoldersFirst)
            SortSwitch("仅当前文件夹", model.onlyCurrentFolderSort, model::setOnlyCurrentFolderSort)
            if (model.onlyCurrentFolderSort) {
                SortSwitch("同时应用于子文件夹", model.sortIncludesChildren, model::setSortIncludesChildren)
            }
            CloudMenuNote(model.sortSourceDescription)
        }
    }
}

@Composable
private fun SortSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null)
    }
}
