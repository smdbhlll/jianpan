package dev.jianpan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** Elevated tonal card with hairline border and animated selection state. */
@Composable
fun CloudCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: Shape = MaterialTheme.shapes.medium,
    containerColor: Color = CloudColors.cardSurface,
    borderColor: Color = CloudColors.cardBorder,
    content: @Composable () -> Unit,
) {
    val bg by
        animateColorAsState(
            if (selected) CloudColors.selectedSurface else containerColor,
            tween(180),
            label = "CardBg",
        )
    val border by
        animateColorAsState(
            if (selected) CloudColors.selectedBorder else borderColor,
            tween(180),
            label = "CardBorder",
        )
    Surface(
        modifier = modifier,
        shape = shape,
        color = bg,
        border = BorderStroke(if (selected) 1.25.dp else 0.75.dp, border),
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
    boxSize: Dp = 42.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = RoundedCornerShape(13.dp),
) {
    Box(
        modifier.size(boxSize).clip(shape).background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        CloudIcon(icon, tint, iconSize)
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
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Hairline section divider for stacked rows inside cards. */
@Composable
fun CloudInsetDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = CloudSpacing.lg),
        thickness = 0.75.dp,
        color = CloudColors.cardBorder.copy(alpha = 0.75f),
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
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        shape = RoundedCornerShape(16.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = CloudColors.cardSurface,
                focusedContainerColor = CloudColors.cardSurface,
                unfocusedBorderColor = CloudColors.cardBorder,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                errorContainerColor = CloudColors.cardSurface,
            ),
    )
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
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
        properties = properties,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = CloudColors.cardSurface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        tonalElevation = 0.dp,
    )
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
        modifier = modifier.widthIn(min = 232.dp, max = 300.dp),
        scrollState = scrollState,
        shape = MaterialTheme.shapes.large,
        containerColor = CloudColors.cardSurface,
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(0.85.dp, CloudColors.cardBorder),
        content = content,
    )
}

@Composable
fun CloudMenuBack(title: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, style = MaterialTheme.typography.titleSmall) },
        leadingIcon = { CloudIcon("back", MaterialTheme.colorScheme.onSurfaceVariant, 20.dp) },
        modifier = Modifier.semantics { contentDescription = "返回上级菜单" },
        onClick = onClick,
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
        trailingIcon = { CloudIcon("chevron", MaterialTheme.colorScheme.onSurfaceVariant, 18.dp) },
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
            if (chosen) CloudIcon("check", MaterialTheme.colorScheme.primary, 20.dp)
            else Spacer(Modifier.size(20.dp))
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
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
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
            Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics {
                contentDescription = "$label：$path"
            },
        shape = RoundedCornerShape(14.dp),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = CloudColors.cardSurfaceMuted
            ),
        border = BorderStroke(0.85.dp, CloudColors.cardBorder),
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CloudIconBadge(
                "folder",
                CloudColors.folder,
                CloudColors.folderContainer,
                boxSize = 36.dp,
                iconSize = 18.dp,
                shape = RoundedCornerShape(10.dp),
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
            CloudIcon("chevron", MaterialTheme.colorScheme.onSurfaceVariant, 18.dp)
        }
    }
}

@Composable
internal fun EmptyContent(title: String, subtitle: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 360.dp).padding(CloudSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.sm),
        ) {
            Box(
                Modifier.padding(bottom = CloudSpacing.sm)
                    .size(84.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(CloudColors.cardSurface)
                    .border(1.dp, CloudColors.cardBorder, RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center,
            ) {
                CloudIconBadge(
                    "empty",
                    CloudBlue,
                    MaterialTheme.colorScheme.primaryContainer,
                    boxSize = 54.dp,
                    iconSize = 26.dp,
                    shape = RoundedCornerShape(18.dp),
                )
            }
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
        }
    }
}
