package dev.jianpan

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toDrawable

/** Shared layout scale for screens and controls; all text still follows system font scaling. */
object CloudSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val contentWidth = 840.dp
}

private val CloudTypography =
    Typography(
        headlineLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                lineHeight = 40.sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                lineHeight = 36.sp,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 23.sp,
                lineHeight = 32.sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                lineHeight = 28.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            ),
        bodyLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            ),
        labelLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 14.sp,
            ),
    )

enum class ThemeMode(val label: String) {
    LIGHT("白"),
    DARK("暗"),
    SYSTEM("跟随系统");

    fun dark(systemDark: Boolean) = this == DARK || this == SYSTEM && systemDark

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

fun Activity.applyCloudWindowTheme() {
    val app = application as CloudApp
    val systemDark =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    setTheme(
        if (app.themeMode.dark(systemDark)) R.style.Theme_CloudDrive_Dark
        else R.style.Theme_CloudDrive_Light
    )
}

@Composable
fun CloudTheme(
    mode: ThemeMode? = null,
    transparentWindow: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as CloudApp
    val dark = (mode ?: app.themeMode).dark(isSystemInDarkTheme())
    val scheme =
        if (dark)
            darkColorScheme(
                primary = Color(0xFFADC1FF),
                onPrimary = Color(0xFF102D68),
                secondary = Color(0xFFA5BCFF),
                onSecondary = Color(0xFF102D68),
                secondaryContainer = Color(0xFF253856),
                onSecondaryContainer = Color(0xFFD9E5FF),
                tertiary = Color(0xFFEAC16A),
                onTertiary = Color(0xFF412D06),
                tertiaryContainer = Color(0xFF3E3220),
                onTertiaryContainer = Color(0xFFFFE0A3),
                onBackground = Color(0xFFE4E7EF),
                surfaceDim = Color(0xFF101318),
                surfaceBright = Color(0xFF333A46),
                surfaceContainerLowest = Color(0xFF141820),
                surfaceContainerLow = Color(0xFF1A1E26),
                surfaceContainer = Color(0xFF202630),
                surfaceContainerHigh = Color(0xFF292F3A),
                surfaceContainerHighest = Color(0xFF333B48),
                outline = Color(0xFF8492A8),
                outlineVariant = Color(0xFF394352),
                inverseSurface = Color(0xFFE4E7EF),
                inverseOnSurface = Color(0xFF202938),
                inversePrimary = Color(0xFF2563EB),
                surfaceTint = Color(0xFFADC1FF),
                error = Color(0xFFFFB4AB),
                onError = Color(0xFF690005),
                errorContainer = Color(0xFF93000A),
                onErrorContainer = Color(0xFFFFDAD6),
                background = Color(0xFF101318),
                surface = Color(0xFF1A1E26),
                surfaceVariant = Color(0xFF292F3A),
                onSurface = Color(0xFFE4E7EF),
                onSurfaceVariant = Color(0xFFADB6C6),
                primaryContainer = Color(0xFF253856),
                onPrimaryContainer = Color(0xFFD9E5FF),
            )
        else
            lightColorScheme(
                primary = Color(0xFF3155D9),
                onPrimary = Color.White,
                secondary = Color(0xFF365F9B),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFE9EFF6),
                onSecondaryContainer = Color(0xFF193B75),
                tertiary = Color(0xFF976417),
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFFFF1D5),
                onTertiaryContainer = Color(0xFF4D3309),
                onBackground = Color(0xFF202938),
                surfaceVariant = Color(0xFFEDF1F7),
                surfaceDim = Color(0xFFDDE3ED),
                surfaceBright = Color.White,
                surfaceContainerLowest = Color(0xFFF8FAFD),
                surfaceContainerLow = Color(0xFFF3F6FB),
                surfaceContainer = Color(0xFFEDF1F7),
                surfaceContainerHigh = Color(0xFFE7EDF5),
                surfaceContainerHighest = Color(0xFFE0E7F0),
                outline = Color(0xFF7B8BA2),
                outlineVariant = Color(0xFFDCE3ED),
                inverseSurface = Color(0xFF293341),
                inverseOnSurface = Color(0xFFF3F6FB),
                inversePrimary = Color(0xFFA5BCFF),
                surfaceTint = Color(0xFF3155D9),
                error = Color(0xFFB3261E),
                onError = Color.White,
                errorContainer = Color(0xFFFCE8E6),
                onErrorContainer = Color(0xFF601410),
                background = Color(0xFFF5F7FB),
                surface = Color.White,
                onSurface = Color(0xFF202938),
                onSurfaceVariant = Color(0xFF647187),
                primaryContainer = Color(0xFFE9EEFF),
                onPrimaryContainer = Color(0xFF243C8F),
            )
    SideEffect {
        (context as? Activity)?.let { activity ->
            activity.applyCloudSystemBars(dark)
            if (!transparentWindow) {
                activity.window.setBackgroundDrawable(scheme.background.toArgb().toDrawable())
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = CloudTypography,
        shapes =
            Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(20.dp),
                extraLarge = RoundedCornerShape(24.dp),
            ),
        content = content,
    )
}

val CloudBlue: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val CloudBg: Color
    @Composable get() = MaterialTheme.colorScheme.background
val CloudMuted: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

val CloudRed: Color
    @Composable get() = MaterialTheme.colorScheme.error
