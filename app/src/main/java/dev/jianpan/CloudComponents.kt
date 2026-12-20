package dev.jianpan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties


@Composable
fun CloudCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: Shape = CloudShape.lg,
    containerColor: Color = CloudColors.cardSurface,
    borderColor: Color = CloudColors.cardBorder,
    content: @Composable () -> Unit,
) {
    val bg by
        animateColorAsState(
            if (selected) CloudColors.selectedSurface else containerColor,
            Motion.standard(Motion.fast),
            label = "CardBg",
        )
    val border by
        animateColorAsState(
            if (selected) CloudColors.selectedBorder else borderColor,
            Motion.standard(Motion.fast),
            label = "CardBorder",
        )
    Surface(
        modifier = modifier,
        shape = shape,
        color = bg,
        border = BorderStroke(if (selected) CloudSpacing.outline else CloudSpacing.hairline, border),
        content = content,
    )
}

/** Tinted squircle icon badge for file categories, transfer states, and settings headers. */
@Composable
fun CloudIconBadge(
    icon: String,
    tint: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    boxSize: Dp = CloudSpacing.preview,
    iconSize: Dp = CloudSpacing.icon,
    shape: Shape = CloudShape.sm,
) {
    Box(
        modifier.size(boxSize).clip(shape).background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        CloudIcon(icon, tint, iconSize, filled = icon == "folder")
    }
}

/** Compact semantic pill tag for counts, status labels, and metadata badges. */
@Composable
fun CloudPillTag(
    text: String,
    color: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier, color = containerColor, shape = CircleShape) {
        Text(
            text = text,
            color = color,
            style = CloudBadgeStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = CloudSpacing.compact, vertical = CloudSpacing.thin),
        )
    }
}

/** Hairline section divider for stacked rows inside cards. */
@Composable
fun CloudInsetDivider(modifier: Modifier = Modifier, startIndent: Dp = CloudSpacing.row) {
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent, end = CloudSpacing.lg),
        thickness = CloudSpacing.hairline,
        color = CloudColors.divider,
    )
}

/** Shared form controls keep every screen aligned with the same light/dark palette. */
@Composable
fun CloudTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    editing: TextFieldValue? = null,
    onEdit: ((TextFieldValue) -> Unit)? = null,
    monospace: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val stroke = when {
        isError -> CloudRed
        focused -> CloudBlue
        CloudColors.isDark -> CloudColors.cardBorder
        else -> Color.Transparent
    }
    val style = MaterialTheme.typography.bodyMedium.copy(
        color = CloudColors.primary,
        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
    )
    val field = modifier.onFocusChanged { focused = it.isFocused }
    val decoration: @Composable (@Composable () -> Unit) -> Unit = { inner ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
            val labelColor = if (isError) CloudRed else if (focused) CloudBlue else CloudMuted
            ProvideTextStyle(MaterialTheme.typography.bodySmall.copy(color = labelColor)) { label?.invoke() }
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (minLines > 1) CloudSpacing.clearance else CloudSpacing.touch)
                    .background(CloudColors.cardSurfaceMuted, CloudShape.md)
                    .border(if (isError || focused) CloudSpacing.outline else CloudSpacing.hairline, stroke, CloudShape.md)
                    .padding(start = if (leadingIcon == null) CloudSpacing.md else CloudSpacing.xs,
                        end = if (trailingIcon == null) CloudSpacing.md else CloudSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leadingIcon?.invoke()
                Box(Modifier.weight(1f).padding(vertical = CloudSpacing.sm)) {
                    if (value.isEmpty()) ProvideTextStyle(style.copy(color = CloudColors.tertiary)) { placeholder?.invoke() }
                    inner()
                }
                trailingIcon?.invoke()
            }
            ProvideTextStyle(MaterialTheme.typography.bodySmall.copy(color = if (isError) CloudRed else CloudMuted)) {
                supportingText?.invoke()
            }
        }
    }
    if (editing != null && onEdit != null) {
        BasicTextField(editing, onEdit, field, enabled, readOnly, style, keyboardOptions, keyboardActions,
            singleLine, maxLines, minLines, visualTransformation, cursorBrush = SolidColor(CloudBlue), decorationBox = decoration)
    } else {
        BasicTextField(value, onValueChange, field, enabled, readOnly, style, keyboardOptions, keyboardActions,
            singleLine, maxLines, minLines, visualTransformation, cursorBrush = SolidColor(CloudBlue), decorationBox = decoration)
    }
}

@Composable
fun ActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    danger: Boolean = false,
    secondary: Boolean = false,
    compact: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val background = if (danger) CloudColors.dangerContainer else if (secondary) CloudColors.cardSurfaceMuted else CloudBlue
    val foreground = if (danger) CloudRed else if (secondary) CloudColors.primary else FixedColor.white
    val opacity by animateFloatAsState(if (busy) 0f else 1f, Motion.standard(Motion.instant), label = "button")
    Button(onClick, modifier.heightIn(min = if (compact) CloudSpacing.handle else CloudSpacing.touch)
        .alpha(if (enabled || busy) 1f else .38f),
        enabled = enabled && !busy, shape = if (compact) CloudShape.pill else CloudShape.md,
        colors = ButtonDefaults.buttonColors(background, foreground, background, foreground),
        contentPadding = if (compact) PaddingValues(horizontal = CloudSpacing.md, vertical = CloudSpacing.compact)
            else PaddingValues(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm)) {
        Box(contentAlignment = Alignment.Center) {
            Row(Modifier.alpha(opacity), verticalAlignment = Alignment.CenterVertically, content = content)
            if (busy) PulseDots(color = foreground)
        }
    }
}

@Composable
fun CloudDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    sheet: Boolean = false,
    sheetHeight: Float? = null,
) {
    val body: @Composable () -> Unit = {
        Column(modifier.fillMaxWidth().then(if (sheetHeight == null) Modifier else Modifier.fillMaxHeight(sheetHeight))
            .padding(horizontal = CloudSpacing.inset).padding(top = if (sheet) CloudSpacing.xs else CloudSpacing.inset, bottom = CloudSpacing.inset),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.lg)) {
            ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(color = CloudColors.primary)) { title?.invoke() }
            Box(Modifier.weight(1f, fill = sheetHeight != null)) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = CloudMuted)) { text?.invoke() }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                if (dismissButton != null) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { dismissButton() }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { confirmButton() }
            }
        }
    }
    if (sheet) {
        CloudSheet(onDismissRequest) { body() }
    } else {
        Dialog(onDismissRequest, DialogProperties(properties.dismissOnBackPress, properties.dismissOnClickOutside,
            properties.securePolicy, usePlatformDefaultWidth = false)) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val dim = CloudColors.scrim.alpha
            val reduced = LocalReduceMotion.current
            val origin = LocalRevealOrigin.current
            SideEffect {
                window?.setDimAmount(dim)
                window?.setWindowAnimations(if (reduced || origin != null) 0 else R.style.CloudDialogMotion)
            }
            Surface(Modifier.widthIn(max = CloudSpacing.wide).padding(CloudSpacing.xl).expandFrom(origin),
                shape = CloudShape.xl, color = CloudColors.sheet, content = body)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, modifier = Modifier.expandFrom(LocalRevealOrigin.current),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CloudColors.sheet, scrimColor = CloudColors.scrim, shape = CloudShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = CloudSpacing.handle, height = CloudSpacing.xs, color = CloudColors.tertiary) },
        content = content)
}

fun Modifier.pressable(enabled: Boolean = true, longClick: (() -> Unit)? = null, click: () -> Unit): Modifier = composed {
    val actions = remember { MutableInteractionSource() }
    val pressed by actions.collectIsPressedAsState()
    val shrink = pressed && !LocalReduceMotion.current
    val scale = animateFloatAsState(if (shrink) Motion.pressed else 1f,
        if (shrink) Motion.standard(Motion.instant) else Motion.snappy(), label = "press")
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .combinedClickable(interactionSource = actions, indication = ripple(), enabled = enabled, onLongClick = longClick, onClick = click)
}

@Composable
fun CloudChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    leadingIcon: String? = null,
    trailingIcon: String? = null,
    count: Int? = null,
    click: () -> Unit,
) {
    val background by animateColorAsState(
        if (selected) CloudColors.selectedSurface else CloudColors.cardSurface,
        Motion.standard(Motion.fast), label = "chip",
    )
    val border by animateColorAsState(
        if (selected) CloudBlue.copy(alpha = 0.28f) else CloudColors.cardBorder,
        Motion.standard(Motion.fast), label = "chipBorder",
    )
    val color by animateColorAsState(if (selected) CloudBlue else CloudMuted, Motion.standard(Motion.fast), label = "label")
    Box(modifier.sizeIn(minWidth = CloudSpacing.touch, minHeight = CloudSpacing.touch).semantics { this.selected = selected }
        .clip(CloudShape.pill).pressable(click = click), contentAlignment = Alignment.Center) {
        Row(
            Modifier.heightIn(min = CloudSpacing.xxl)
                .background(background, CloudShape.pill)
                .border(if (selected) CloudSpacing.thin else CloudSpacing.hairline, border, CloudShape.pill)
                .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
        ) {
            if (leadingIcon != null) CloudIcon(leadingIcon, color, CloudSpacing.lg)
            Text(label, style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null && count > 0) {
                Text(
                    count.toString(),
                    style = CloudBadgeStyle,
                    color = if (selected) CloudBlue else CloudMuted,
                    modifier = Modifier.background(
                        if (selected) CloudBlue.copy(alpha = 0.14f) else CloudColors.cardSurfaceMuted,
                        CircleShape,
                    ).padding(horizontal = CloudSpacing.compact, vertical = CloudSpacing.thin),
                )
            }
            if (trailingIcon != null) CloudIcon(trailingIcon, color, CloudSpacing.lg)
        }
    }
}

@Composable
fun <T> CloudSegmentedControl(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier.fillMaxWidth()
            .background(CloudColors.cardSurfaceMuted, CloudShape.md)
            .border(CloudSpacing.hairline, CloudColors.cardBorder, CloudShape.md)
            .padding(CloudSpacing.tiny),
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.tiny),
    ) {
        options.forEach { option ->
            val active = option == selected
            val bg by animateColorAsState(
                if (active) CloudColors.cardSurface else Color.Transparent,
                Motion.standard(Motion.fast), label = "segBg",
            )
            val fg by animateColorAsState(
                if (active) CloudColors.primary else CloudMuted,
                Motion.standard(Motion.fast), label = "segFg",
            )
            Box(
                Modifier.weight(1f)
                    .heightIn(min = CloudSpacing.handle)
                    .clip(CloudShape.sm)
                    .background(bg, CloudShape.sm)
                    .then(if (active) Modifier.border(CloudSpacing.hairline, CloudColors.cardBorder, CloudShape.sm) else Modifier)
                    .clickable { onSelect(option) }
                    .semantics { this.selected = active }
                    .padding(horizontal = CloudSpacing.sm, vertical = CloudSpacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun CloudSwitch(checked: Boolean, enabled: Boolean = true) {
    val shift = animateFloatAsState(if (checked) 1f else 0f, Motion.snappy(), label = "switch")
    val track by animateColorAsState(if (checked) CloudBlue else CloudColors.tertiary.copy(.42f),
        Motion.standard(Motion.fast), label = "track")
    Box(Modifier.alpha(if (enabled) 1f else .38f).size(CloudSpacing.touch, CloudSpacing.largeIcon)
        .background(track, CloudShape.pill).padding(CloudSpacing.tiny)) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((CloudSpacing.inset.toPx() * shift.value).toInt(), 0) }
            .size(CloudSpacing.icon).background(FixedColor.white, CloudShape.pill))
    }
}

@Composable
fun ProviderBadge(provider: CloudProvider, modifier: Modifier = Modifier) {
    val baidu = provider == CloudProvider.BAIDU
    CloudPillTag(if (baidu) "百度" else "115", if (baidu) CloudColors.baidu else CloudColors.pan115,
        if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container, modifier)
}

fun CloudPalette.fileBadge(node: Node) = when {
    node.directory -> Triple("folder", folder, folderContainer)
    node.video -> Triple("video", video, videoContainer)
    node.image -> Triple("image", image, imageContainer)
    node.audio -> Triple("audio", audio, audioContainer)
    node.text || node.extension in setOf("pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub") -> Triple("document", document, documentContainer)
    node.extension in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz") -> Triple("archive", archive, archiveContainer)
    node.extension in setOf("apk", "xapk", "apks") -> Triple("installer", installer, installerContainer)
    node.extension in setOf("torrent", "magnet") -> Triple("torrent", torrent, torrentContainer)
    else -> Triple("file", unknown, unknownContainer)
}

@Composable
fun CloudDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    pageKey: Any? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(expanded, pageKey) { if (expanded) scrollState.scrollTo(0) }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = CloudSpacing.menuMin, max = CloudSpacing.menuMax),
        scrollState = scrollState,
        shape = MaterialTheme.shapes.large,
        containerColor = CloudColors.cardSurface,
        tonalElevation = CloudSpacing.none,
        shadowElevation = CloudSpacing.insetSmall,
        border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
        content = content,
    )
}

@Composable
fun CloudMenuBack(title: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, style = MaterialTheme.typography.titleSmall) },
        leadingIcon = { CloudIcon("back", MaterialTheme.colorScheme.onSurfaceVariant, CloudSpacing.inset) },
        modifier = Modifier.semantics { contentDescription = "返回上级菜单" },
        onClick = onClick,
    )
    CloudInsetDivider()
}

@Composable
fun CloudMenuLink(title: String, detail: String = "", onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Text(title)
                if (detail.isNotBlank())
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
            }
        },
        trailingIcon = { CloudIcon("chevron", MaterialTheme.colorScheme.onSurfaceVariant, CloudSpacing.smallIcon) },
        onClick = onClick,
    )
}

@Composable
fun CloudMenuChoice(
    label: String,
    chosen: Boolean,
    detail: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    label,
                    color =
                        if (chosen && enabled) MaterialTheme.colorScheme.primary
                        else LocalContentColor.current,
                )
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        },
        trailingIcon = {
            if (chosen) CloudIcon("check", MaterialTheme.colorScheme.primary, CloudSpacing.inset)
            else Spacer(Modifier.size(CloudSpacing.inset))
        },
        // Keep selected sorting items clickable so a second click can reverse direction.
        modifier = Modifier.semantics { selected = chosen },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
fun CloudMenuNote(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun CloudFolderField(label: String, path: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier.fillMaxWidth().padding(vertical = CloudSpacing.sm).semantics {
                contentDescription = "$label：$path"
            },
        shape = CloudShape.md,
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = CloudColors.cardSurfaceMuted
            ),
        border = BorderStroke(CloudSpacing.hairline, CloudColors.cardBorder),
    ) {
        Row(
            Modifier.padding(CloudSpacing.control),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
        ) {
            CloudIconBadge(
                "folder",
                CloudColors.folder,
                CloudColors.folderContainer,
                boxSize = CloudSpacing.handle,
                iconSize = CloudSpacing.smallIcon,
                shape = CloudShape.sm,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    path,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            CloudIcon("chevron", MaterialTheme.colorScheme.onSurfaceVariant, CloudSpacing.smallIcon)
        }
    }
}

@Composable
internal fun EmptyContent(title: String, subtitle: String, action: String? = null, click: () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = CloudSpacing.emptyWidth).padding(CloudSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            CloudIconBadge("empty", CloudBlue, CloudColors.selectedSurface, boxSize = CloudSpacing.fab, iconSize = CloudSpacing.xxl, shape = CloudShape.lg)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = CloudMuted,
                textAlign = TextAlign.Center,
            )
            if (action != null) ActionButton(click) { Text(action) }
        }
    }
}
