package dev.jianpan.core

import com.google.re2j.Pattern
import java.util.Locale

internal enum class RenameMode(val label: String) {
    REPLACE("替换"), ADD("加首尾"), REMOVE("删首尾"), NUMBER("编号"),
}

internal data class RenameRule(
    val mode: RenameMode = RenameMode.REPLACE,
    val first: String = "",
    val second: String = "",
    val regex: Boolean = false,
    val start: String = "1",
    val digits: String = "3",
)

internal data class RenameRow(val node: Node, val name: String, val problem: String = "") {
    val changed get() = node.name != name
}

/** Retain the original extension, including its case. A leading dot alone is part of the stem. */
internal fun planRenames(nodes: List<Node>, rule: RenameRule, siblings: Map<String, List<Node>>): List<RenameRow> {
    val pattern = if (rule.mode == RenameMode.REPLACE && rule.regex && rule.first.isNotEmpty()) {
        runCatching { Pattern.compile(rule.first) }.getOrElse { error("正则表达式无效") }
    } else null
    val start = rule.start.toLongOrNull() ?: -1
    val digits = rule.digits.toIntOrNull() ?: 0
    if (rule.mode == RenameMode.NUMBER) require(start in 0..999999999L && digits in 1..9) {
        "起始编号应为 0 至 999999999，位数应为 1 至 9"
    }
    val numbers = mutableMapOf<Pair<String, String>, Long>()
    val rows = nodes.map { node ->
        val dot = node.name.lastIndexOf('.').takeIf { !node.directory && it > 0 } ?: node.name.length
        val stem = node.name.substring(0, dot)
        val extension = node.name.substring(dot)
        val replacement = when (rule.mode) {
            RenameMode.REPLACE -> when {
                rule.first.isEmpty() -> stem
                pattern == null -> stem.replace(rule.first, rule.second)
                else -> runCatching { pattern.matcher(stem).replaceAll(rule.second) }
                    .getOrElse { error("替换内容中的分组无效") }
            }
            RenameMode.ADD -> rule.first + stem + rule.second
            RenameMode.REMOVE -> stem.removePrefix(rule.first).removeSuffix(rule.second)
            RenameMode.NUMBER -> {
                // A selected recording and its sidecars keep matching filenames.
                val key = parentPath(node.path) to if (node.directory) stem + "/" else stem
                val number = numbers.getOrPut(key) { start + numbers.size }
                rule.first + number.toString().padStart(digits, '0') + rule.second
            }
        }
        if (replacement == stem) return@map RenameRow(node, node.name)
        val newStem = replacement.trim()
        val name = newStem + extension
        val invalid = newStem.isEmpty() || runCatching { validName(name) }.isFailure
        val display = if (name.length > 255) name.take(255) + "…" else name
        RenameRow(node, display, if (invalid) "名称为空、过长或含非法字符" else "")
    }
    return checkRenameTargets(rows, siblings)
}

private fun Node.stableId() = remoteId.takeUnless { it.isBlank() || it == "0" }

internal fun checkRenameTargets(rows: List<RenameRow>, siblings: Map<String, List<Node>>): List<RenameRow> {
    val folders = rows.filter { it.node.directory }.mapTo(hashSetOf()) { it.node.path }
    val indexed = siblings.mapValues { (_, files) -> files.associateBy { it.path } }
    val taken = siblings.mapValues { (_, files) -> files.groupBy { it.name.lowercase(Locale.ROOT) } }
    fun key(row: RenameRow) = parentPath(row.node.path) to row.name.lowercase(Locale.ROOT)
    val counts = rows.groupingBy(::key).eachCount()
    return rows.map { row ->
        if (!row.changed || row.problem.isNotEmpty()) return@map row
        val node = row.node
        val (parent, target) = key(row)
        val current = indexed[parent]?.get(node.path)
        val nested = generateSequence(parent) { if (it == "/") null else parentPath(it) }.any { it in folders }
        val problem = when {
            current == null || current.name != node.name || current.stableId() != node.stableId() -> "原文件已变化，请刷新"
            nested -> "请分开重命名父文件夹与子项"
            counts.getValue(parent to target) > 1 -> "与其他新名称重复"
            taken[parent]?.get(target)?.any { it.path != node.path } == true -> "目录中已存在同名项目"
            else -> ""
        }
        row.copy(problem = problem)
    }
}

/** An interrupted request may already have committed on the provider. Reconcile by file ID. */
internal fun confirmedRenames(rows: List<RenameRow>, files: List<Node>): List<RenameRow> {
    val byId = files.associateBy { it.stableId() }
    return rows.filter { row ->
        val id = row.node.stableId()
        if (id != null) byId[id]?.name == row.name
        else files.none { it.path == row.node.path } && files.any { it.name == row.name && it.size == row.node.size }
    }
}
