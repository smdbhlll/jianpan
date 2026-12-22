package dev.jianpan

import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import dev.jianpan.core.CloudProvider
import dev.jianpan.core.Node
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.SinkFeedback
import top.yukonga.miuix.kmp.utils.pressable as miuixPressable
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
fun CloudCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    cornerRadius: Dp = CloudRadius.lg,
    containerColor: Color = CloudColors.cardSurface,
    borderColor: Color = CloudColors.cardBorder,
    pressFeedback: PressFeedbackType = PressFeedbackType.None,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var animateSelection by remember { mutableStateOf(selected) }
    if (selected && !animateSelection) animateSelection = true
    val targetBg = if (selected) CloudColors.selectedSurface else containerColor
    val targetBorder = if (selected) CloudColors.selectedBorder else borderColor
    val bg = if (animateSelection) {
        animateColorAsState(targetBg, Motion.standard(Motion.fast), label = "CardBg").value
    } else {
        targetBg
    }
    val border = if (animateSelection) {
        animateColorAsState(targetBorder, Motion.standard(Motion.fast), label = "CardBorder").value
    } else {
        targetBorder
    }
    val strokeWidth = if (selected) CloudSpacing.outline else CloudSpacing.hairline
    val borderedModifier = modifier.squircleBorder(strokeWidth, border, cornerRadius)
    val effectiveFeedback = if (LocalReduceMotion.current) PressFeedbackType.None else pressFeedback
    if (onClick != null || onLongPress != null || effectiveFeedback != PressFeedbackType.None) {
        Card(
            modifier = borderedModifier,
            cornerRadius = cornerRadius,
            colors = CardDefaults.defaultColors(color = bg, contentColor = CloudColors.primary),
            pressFeedbackType = effectiveFeedback,
            showIndication = onClick != null || onLongPress != null,
            onClick = onClick,
            onLongPress = onLongPress,
            content = content,
        )
    } else {
        Card(
            modifier = borderedModifier,
            cornerRadius = cornerRadius,
            colors = CardDefaults.defaultColors(color = bg, contentColor = CloudColors.primary),
            content = content,
        )
    }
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
    cornerRadius: Dp = CloudRadius.sm,
) {
    Box(
        modifier.size(boxSize).squircleSurface(color = containerColor, cornerRadius = cornerRadius),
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
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = CloudSpacing.compact, vertical = CloudSpacing.thin),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            style = CloudBadgeStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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

/** Lightweight Miuix flat text action button for headers, inline links, and secondary actions. */
@Composable
fun CloudTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = CloudBlue,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        cornerRadius = CloudRadius.sm,
        minWidth = CloudSpacing.touch,
        minHeight = CloudSpacing.handle,
        colors = ButtonDefaults.buttonColors(
            color = Color.Transparent,
            disabledColor = Color.Transparent,
            contentColor = color,
            disabledContentColor = color.copy(alpha = 0.45f),
        ),
        insideMargin = PaddingValues(horizontal = CloudSpacing.md, vertical = CloudSpacing.sm),
        content = content,
    )
}

/** Shared form controls keep every screen aligned with the Miuix light/dark palette. */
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
    val stroke by animateColorAsState(
        when {
            isError -> CloudRed
            focused -> CloudBlue
            CloudColors.isDark -> CloudColors.cardBorder
            else -> Color.Transparent
        },
        Motion.standard(Motion.fast),
        label = "FieldStroke",
    )
    val style = CloudType.bodyMedium.copy(
        color = CloudColors.primary,
        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
    )
    val field = modifier.onFocusChanged { focused = it.isFocused }
    val decoration: @Composable (@Composable () -> Unit) -> Unit = { inner ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CloudSpacing.xs)) {
            val labelColor = if (isError) CloudRed else if (focused) CloudBlue else CloudMuted
            if (label != null) {
                CompositionLocalProvider(LocalContentColor provides labelColor) {
                    label()
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = if (minLines > 1) CloudSpacing.clearance else CloudSpacing.touch)
                    .cloudSquircle(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        cornerRadius = CloudRadius.task,
                        borderColor = stroke,
                        borderWidth = if (isError || focused) CloudSpacing.stroke else CloudSpacing.hairline,
                    )
                    .padding(
                        start = if (leadingIcon == null) CloudSpacing.lg else CloudSpacing.xs,
                        end = if (trailingIcon == null) CloudSpacing.lg else CloudSpacing.xs,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leadingIcon?.invoke()
                Box(Modifier.weight(1f).padding(vertical = CloudSpacing.md)) {
                    if (value.isEmpty() && placeholder != null) {
                        CompositionLocalProvider(LocalContentColor provides CloudColors.tertiary) {
                            placeholder()
                        }
                    }
                    inner()
                }
                trailingIcon?.invoke()
            }
            if (supportingText != null) {
                CompositionLocalProvider(LocalContentColor provides if (isError) CloudRed else CloudMuted) {
                    supportingText()
                }
            }
        }
    }
    if (editing != null && onEdit != null) {
        BasicTextField(
            value = editing,
            onValueChange = onEdit,
            modifier = field,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = style,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(CloudBlue),
            decorationBox = decoration,
        )
    } else {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = field,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = style,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(CloudBlue),
            decorationBox = decoration,
        )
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
    val background = when {
        danger -> CloudColors.dangerContainer
        secondary -> MiuixTheme.colorScheme.secondaryVariant
        else -> MiuixTheme.colorScheme.primary
    }
    val foreground = when {
        danger -> CloudRed
        secondary -> MiuixTheme.colorScheme.onSecondaryVariant
        else -> MiuixTheme.colorScheme.onPrimary
    }
    val opacity by animateFloatAsState(if (busy) 0f else 1f, Motion.standard(Motion.instant), label = "button")
    val radius = if (compact) CloudRadius.pill else CloudRadius.task
    Button(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = if (compact) CloudSpacing.handle else CloudSpacing.touch)
            .alpha(if (enabled || busy) 1f else .38f),
        enabled = enabled && !busy,
        cornerRadius = radius,
        minHeight = if (compact) CloudSpacing.handle else CloudSpacing.touch,
        colors = ButtonDefaults.buttonColors(
            color = background,
            disabledColor = background,
            contentColor = foreground,
            disabledContentColor = foreground,
        ),
        insideMargin = if (compact) {
            PaddingValues(horizontal = CloudSpacing.md, vertical = CloudSpacing.compact)
        } else {
            PaddingValues(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md)
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(Modifier.alpha(opacity), verticalAlignment = Alignment.CenterVertically, content = content)
            if (busy) InfiniteProgressIndicator(color = foreground, size = CloudSpacing.smallIcon)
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
        Column(
            modifier.fillMaxWidth()
                .then(if (sheetHeight == null) Modifier else Modifier.fillMaxHeight(sheetHeight)),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.lg),
        ) {
            if (title != null) {
                CompositionLocalProvider(LocalContentColor provides CloudColors.primary) {
                    Box(Modifier.fillMaxWidth()) { title() }
                }
            }
            if (text != null) {
                Box(Modifier.weight(1f, fill = sheetHeight != null)) {
                    CompositionLocalProvider(LocalContentColor provides CloudMuted) {
                        text()
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dismissButton != null) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { dismissButton() }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { confirmButton() }
            }
        }
    }
    if (sheet) {
        CloudSheet(onDismissRequest) {
            Box(
                Modifier.fillMaxWidth()
                    .padding(horizontal = CloudSpacing.xs)
                    .padding(bottom = CloudSpacing.md),
            ) {
                body()
            }
        }
        return
    }
    if (properties.securePolicy == SecureFlagPolicy.SecureOn) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                dismissOnBackPress = properties.dismissOnBackPress,
                dismissOnClickOutside = properties.dismissOnClickOutside,
                securePolicy = SecureFlagPolicy.SecureOn,
                usePlatformDefaultWidth = false,
            ),
        ) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val dim = MiuixTheme.colorScheme.windowDimming.alpha
            val origin = LocalRevealOrigin.current
            SideEffect {
                window?.setDimAmount(dim)
                window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            Box(
                Modifier.widthIn(max = CloudSpacing.wide)
                    .padding(CloudSpacing.lg)
                    .expandFrom(origin)
                    .cloudSquircle(MiuixTheme.colorScheme.background, CloudRadius.sheet, CloudColors.cardBorder)
                    .padding(CloudSpacing.xl),
            ) {
                body()
            }
        }
        return
    }
    var visible by remember { mutableStateOf(true) }
    val backdrop = LocalMiuixBackdrop.current
    val hasScaffold = LocalHasMiuixScaffold.current
    if (hasScaffold && backdrop != null) {
        GlassDialog(
            show = visible,
            onDismissRequest = { visible = false },
            onDismissFinished = onDismissRequest,
            backdrop = backdrop,
            insideMargin = DpSize(CloudSpacing.xl, CloudSpacing.xl),
        ) {
            body()
        }
    } else {
        WindowDialog(
            show = visible,
            onDismissRequest = { visible = false },
            onDismissFinished = onDismissRequest,
            insideMargin = DpSize(CloudSpacing.xl, CloudSpacing.xl),
        ) {
            body()
        }
    }
}

@Composable
fun CloudSheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val backdrop = LocalMiuixBackdrop.current
    val hasScaffold = LocalHasMiuixScaffold.current
    if (hasScaffold && backdrop != null) {
        GlassBottomSheet(
            show = visible,
            onDismissRequest = { visible = false },
            onDismissFinished = close,
            backdrop = backdrop,
            insideMargin = DpSize(CloudSpacing.lg, CloudSpacing.none),
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding(),
                content = content,
            )
        }
    } else {
        WindowBottomSheet(
            show = visible,
            onDismissRequest = { visible = false },
            onDismissFinished = close,
            insideMargin = DpSize(CloudSpacing.lg, CloudSpacing.none),
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding(),
                content = content,
            )
        }
    }
}

fun Modifier.pressable(enabled: Boolean = true, longClick: (() -> Unit)? = null, click: () -> Unit): Modifier = composed {
    val reduced = LocalReduceMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val sink = remember(reduced) { if (reduced) null else SinkFeedback() }
    this
        .miuixPressable(
            interactionSource = interactionSource,
            indication = sink,
            delay = null,
        )
        .combinedClickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onLongClick = longClick,
            onClick = click,
        )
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
        Motion.standard(Motion.fast),
        label = "chip",
    )
    val border by animateColorAsState(
        if (selected) CloudBlue.copy(alpha = 0.30f) else CloudColors.cardBorder,
        Motion.standard(Motion.fast),
        label = "chipBorder",
    )
    val color by animateColorAsState(
        if (selected) CloudBlue else CloudMuted,
        Motion.standard(Motion.fast),
        label = "label",
    )
    Box(
        modifier.sizeIn(minWidth = CloudSpacing.touch, minHeight = CloudSpacing.touch)
            .semantics { this.selected = selected }
            .clip(CloudShape.pill)
            .pressable(click = click),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = CloudSpacing.xxl)
                .cloudSquircle(
                    color = background,
                    cornerRadius = CloudRadius.pill,
                    borderColor = border,
                    borderWidth = if (selected) CloudSpacing.thin else CloudSpacing.hairline,
                )
                .padding(horizontal = CloudSpacing.md, vertical = CloudSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CloudSpacing.xs),
        ) {
            if (leadingIcon != null) CloudIcon(leadingIcon, color, CloudSpacing.lg)
            Text(
                label,
                style = CloudType.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count != null && count > 0) {
                Text(
                    count.toString(),
                    style = CloudBadgeStyle,
                    color = if (selected) CloudBlue else CloudMuted,
                    modifier = Modifier
                        .background(
                            if (selected) CloudBlue.copy(alpha = 0.14f) else CloudColors.cardSurfaceMuted,
                            CircleShape,
                        )
                        .padding(horizontal = CloudSpacing.compact, vertical = CloudSpacing.thin),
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
    val tabs = remember(options) { options.map(label) }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    TabRowWithContour(
        tabs = tabs,
        selectedTabIndex = selectedIndex,
        onTabSelected = { index -> options.getOrNull(index)?.let(onSelect) },
        modifier = modifier.fillMaxWidth(),
        height = 42.dp,
        cornerRadius = CloudRadius.sm,
        colors = TabRowDefaults.tabRowColors(
            backgroundColor = CloudColors.cardSurfaceMuted,
            contentColor = CloudMuted,
            selectedBackgroundColor = CloudColors.cardSurface,
            selectedContentColor = CloudColors.primary,
        ),
    )
}

@Composable
fun CloudSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: ((Boolean) -> Unit)? = null) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.switchColors(
            checkedTrackColor = CloudBlue,
        ),
    )
}

@Composable
fun ProviderBadge(provider: CloudProvider, modifier: Modifier = Modifier) {
    val baidu = provider == CloudProvider.BAIDU
    CloudPillTag(
        if (baidu) "百度" else "115",
        if (baidu) CloudColors.baidu else CloudColors.pan115,
        if (baidu) CloudColors.baiduContainer else CloudColors.pan115Container,
        modifier,
    )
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
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    WindowListPopup(
        show = expanded,
        alignment = alignment,
        onDismissRequest = onDismissRequest,
        minWidth = CloudSpacing.menuMin,
        popupModifier = modifier,
    ) {
        ListPopupColumn {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun CloudMenuBack(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = CloudSpacing.touch)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "返回上级菜单" }
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        CloudIcon("back", CloudMuted, CloudSpacing.inset)
        Text(title, style = CloudType.titleSmall, color = CloudColors.primary)
    }
    HorizontalDivider(thickness = CloudSpacing.hairline, color = CloudColors.divider)
}

@Composable
fun CloudMenuLink(title: String, detail: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = CloudSpacing.touch)
            .clickable(onClick = onClick)
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
            Text(title, style = CloudType.bodyLarge, color = CloudColors.primary)
            if (detail.isNotBlank()) {
                Text(detail, style = CloudType.bodySmall, color = CloudMuted)
            }
        }
        CloudIcon("chevron", CloudMuted, CloudSpacing.smallIcon)
    }
}

@Composable
fun CloudMenuChoice(
    label: String,
    chosen: Boolean,
    detail: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = if (chosen && enabled) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent
    val fg = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSurface
        chosen -> MiuixTheme.colorScheme.onTertiaryContainer
        else -> CloudColors.primary
    }
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = CloudSpacing.touch)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CloudSpacing.thin)) {
            Text(
                label,
                style = CloudType.bodyLarge,
                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                color = fg,
            )
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    style = CloudType.bodySmall,
                    color = if (chosen && enabled) fg.copy(alpha = 0.8f) else CloudMuted,
                )
            }
        }
        if (chosen) CloudIcon("check", fg, CloudSpacing.inset)
        else Spacer(Modifier.size(CloudSpacing.inset))
    }
}

@Composable
fun CloudMenuNote(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = CloudSpacing.lg, vertical = CloudSpacing.sm),
        style = CloudType.bodySmall,
        color = CloudMuted,
    )
}

@Composable
fun CloudFolderField(label: String, path: String, enabled: Boolean = true, onClick: () -> Unit) {
    CloudCard(
        modifier = Modifier.fillMaxWidth()
            .padding(vertical = CloudSpacing.sm)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = "$label：$path" },
        cornerRadius = CloudRadius.md,
        containerColor = CloudColors.cardSurfaceMuted,
        pressFeedback = if (enabled) PressFeedbackType.Sink else PressFeedbackType.None,
        onClick = if (enabled) onClick else null,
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
                cornerRadius = CloudRadius.sm,
            )
            Column(Modifier.weight(1f)) {
                Text(label, style = CloudType.labelMedium, color = CloudMuted)
                Text(path, style = CloudType.bodyMedium, color = CloudColors.primary)
            }
            CloudIcon("chevron", CloudMuted, CloudSpacing.smallIcon)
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
            CloudIconBadge(
                "empty",
                CloudBlue,
                CloudColors.selectedSurface,
                boxSize = CloudSpacing.fab,
                iconSize = CloudSpacing.xxl,
                cornerRadius = CloudRadius.lg,
            )
            Text(
                title,
                style = CloudType.titleMedium,
                color = CloudColors.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                subtitle,
                style = CloudType.bodyMedium,
                color = CloudMuted,
                textAlign = TextAlign.Center,
            )
            if (action != null) ActionButton(click) { Text(action) }
        }
    }
}
