package dev.jianpan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jianpan.*
import dev.jianpan.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun BatchRenameDialog(model: CloudModel) {
    val targets = model.batchRenameTargets
    val result = model.batchRenameResult
    val finished = result.isNotEmpty()
    val owner = model.app.session.accountId()
    var mode by rememberSaveable { mutableStateOf(RenameMode.REPLACE) }
    var first by rememberSaveable(mode) { mutableStateOf("") }
    var second by rememberSaveable(mode) { mutableStateOf("") }
    var regex by rememberSaveable(mode) { mutableStateOf(false) }
    var start by rememberSaveable { mutableStateOf("1") }
    var digits by rememberSaveable { mutableStateOf("3") }
    var attempt by remember { mutableIntStateOf(0) }
    var siblings by remember(targets, attempt) { mutableStateOf<Map<String, List<Node>>?>(null) }
    var failure by remember(attempt) { mutableStateOf("") }
    LaunchedEffect(targets, attempt) {
        if (finished) return@LaunchedEffect
        val drive = model.app.linkedDrive(model.app.profile)
        try {
            check(drive != null && drive.owner == owner) { "请先登录网盘" }
            siblings = cloudIo {
                targets.map { parentPath(it.path) }.distinct().associateWith {
                    check(drive.valid() && drive.profile.id == model.app.profile.id) { "账号已变化" }
                    drive.api.list(it)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = requestError(e, "无法核对目录")
        }
    }
    val rule = RenameRule(mode, first, second, regex, start, digits)
    var preview by remember(rule, siblings) { mutableStateOf(emptyList<RenameRow>()) }
    var ruleError by remember(rule, siblings) { mutableStateOf("") }
    LaunchedEffect(rule, siblings) {
        val files = siblings ?: return@LaunchedEffect
        delay(120)
        try {
            preview = cloudIo { planRenames(targets, rule, files) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ruleError = e.message ?: "请检查改名规则"
        }
    }
    val rows = if (finished) result else preview
    val conflicts = rows.count { it.problem.isNotEmpty() }
    val changed = rows.count { it.changed }
    val close = { if (!model.busy) model.closeBatchRename() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(CloudBg).safeDrawingPadding().imePadding()
                .wrapContentWidth().widthIn(max = CloudSpacing.contentWidth).fillMaxWidth()
                .padding(horizontal = CloudSpacing.lg),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = CloudSpacing.toolbar), verticalAlignment = Alignment.CenterVertically) {
                Text("批量重命名", Modifier.weight(1f), style = CloudType.titleLarge, color = CloudColors.primary)
                CloudTextButton(onClick = close, enabled = !model.busy) { Text(if (finished) "完成" else "取消") }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().cloudScrollPhysics(),
                verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
                contentPadding = PaddingValues(vertical = CloudSpacing.sm),
            ) {
                if (!finished) item("rule") {
                    Column(verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                        CloudSegmentedControl(RenameMode.entries, mode, { it.label }) { if (!model.busy) mode = it }
                        val replace = mode == RenameMode.REPLACE
                        val remove = mode == RenameMode.REMOVE
                        val firstLabel = when {
                            replace -> if (regex) "正则表达式" else "查找文字"
                            remove -> "要删除的前缀"
                            else -> "前缀"
                        }
                        val secondLabel = when {
                            replace -> "替换为，留空即删除"
                            remove -> "要删除的后缀"
                            else -> "后缀"
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                            RenameField(firstLabel, first, !model.busy, Modifier.weight(1f)) { first = it }
                            RenameField(secondLabel, second, !model.busy, Modifier.weight(1f)) { second = it }
                        }
                        if (replace) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("正则替换", Modifier.weight(1f), style = CloudType.bodyMedium, color = CloudColors.primary)
                            CloudSwitch(regex, enabled = !model.busy) { regex = it }
                        }
                        if (mode == RenameMode.NUMBER) {
                            Row(horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm)) {
                                RenameField("起始编号", start, !model.busy, Modifier.weight(1f), true) { start = it }
                                RenameField("最少位数", digits, !model.busy, Modifier.weight(1f), true) { digits = it }
                            }
                        }
                        Text(
                            if (mode == RenameMode.NUMBER) "按列表顺序编号，同目录同主名的文件共用编号，保留扩展名"
                            else "共选中 ${targets.size} 项，保留文件扩展名",
                            style = CloudType.bodySmall, color = CloudMuted,
                        )
                    }
                }
                if (failure.isNotBlank()) item {
                    Text(failure, color = CloudRed)
                    CloudTextButton(onClick = { attempt++ }) { Text("重新核对") }
                }
                if (ruleError.isNotBlank()) item { Text(ruleError, color = CloudRed) }
                item {
                    val summary = when {
                        finished -> "成功 ${rows.size - conflicts} 项，未完成 $conflicts 项"
                        siblings == null -> if (failure.isBlank()) "正在读取目录…" else ""
                        conflicts > 0 -> "$conflicts 项存在冲突，请修改规则"
                        else -> "名称预览 · $changed 项将更改"
                    }
                    Text(summary, color = if (conflicts > 0) CloudRed else CloudColors.primary, style = CloudType.titleSmall)
                }
                items(rows, key = { it.node.path }) { row ->
                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(CloudSpacing.md), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
                            Text(row.node.name, color = CloudMuted, style = CloudType.bodySmall)
                            Text(row.name, color = if (row.changed) CloudBlue else CloudMuted, style = CloudType.bodyMedium)
                            if (row.problem.isNotBlank()) Text(row.problem, color = CloudRed, style = CloudType.bodySmall)
                        }
                    }
                }
            }
            if (!finished) ActionButton(
                onClick = { model.renameBatch(preview) },
                enabled = !model.busy && conflicts == 0 && changed > 0,
                modifier = Modifier.fillMaxWidth().padding(vertical = CloudSpacing.sm),
            ) { Text(model.fileOperationLabel ?: "确认重命名 $changed 项") }
        }
    }
}

@Composable
private fun RenameField(
    title: String, value: String, enabled: Boolean, modifier: Modifier, numeric: Boolean = false, change: (String) -> Unit,
) {
    CloudTextField(
        value = value, modifier = modifier, singleLine = true, enabled = enabled,
        label = { Text(title, style = CloudType.bodySmall) },
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        onValueChange = { if (it.length <= 255) change(it) },
    )
}
