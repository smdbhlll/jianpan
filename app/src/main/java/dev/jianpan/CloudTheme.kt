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

@Immutable
data class CloudPalette(
    val isDark: Boolean,
    val cardSurface: Color,
    val cardSurfaceMuted: Color,
    val cardBorder: Color,
    val selectedSurface: Color,
    val selectedBorder: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val navSurface: Color,
    val folder: Color,
    val folderContainer: Color,
    val video: Color,
    val videoContainer: Color,
    val audio: Color,
    val audioContainer: Color,
    val image: Color,
    val imageContainer: Color,
    val document: Color,
    val documentContainer: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
)

private val LightCloudPalette =
    CloudPalette(
        isDark = false,
        cardSurface = Color(0xFFFFFFFF),
        cardSurfaceMuted = Color(0xFFF7F9FC),
        cardBorder = Color(0xFFE3E9F2),
        selectedSurface = Color(0xFFEDF3FF),
        selectedBorder = Color(0xFF8AA8F8),
        heroStart = Color(0xFFEEF4FF),
        heroEnd = Color(0xFFE3ECFF),
        navSurface = Color(0xFFFCFDFF),
        folder = Color(0xFFD98718),
        folderContainer = Color(0xFFFEF3DF),
        video = Color(0xFFD93F5E),
        videoContainer = Color(0xFFFEECEF),
        audio = Color(0xFF7048E8),
        audioContainer = Color(0xFFF1ECFE),
        image = Color(0xFF0E9082),
        imageContainer = Color(0xFFE6F7F4),
        document = Color(0xFF2558D9),
        documentContainer = Color(0xFFEBF1FF),
        success = Color(0xFF15803D),
        successContainer = Color(0xFFE7F7ED),
        warning = Color(0xFFB45309),
        warningContainer = Color(0xFFFEF3DC),
        danger = Color(0xFFCC2929),
        dangerContainer = Color(0xFFFDECEC),
    )

private val DarkCloudPalette =
    CloudPalette(
        isDark = true,
        cardSurface = Color(0xFF151B24),
        cardSurfaceMuted = Color(0xFF11161F),
        cardBorder = Color(0xFF253042),
        selectedSurface = Color(0xFF1B2B49),
        selectedBorder = Color(0xFF5D85E6),
        heroStart = Color(0xFF1A253A),
        heroEnd = Color(0xFF151E30),
        navSurface = Color(0xFF121821),
        folder = Color(0xFFF3B552),
        folderContainer = Color(0xFF332714),
        video = Color(0xFFFF7A93),
        videoContainer = Color(0xFF351B23),
        audio = Color(0xFFB49BFF),
        audioContainer = Color(0xFF271E3E),
        image = Color(0xFF4FD1C5),
        imageContainer = Color(0xFF132F2E),
        document = Color(0xFF85ACFF),
        documentContainer = Color(0xFF1B2A48),
        success = Color(0xFF4ADE80),
        successContainer = Color(0xFF142E20),
        warning = Color(0xFFFBBF24),
        warningContainer = Color(0xFF332712),
        danger = Color(0xFFF87171),
        dangerContainer = Color(0xFF361A1E),
    )

val LocalCloudPalette = staticCompositionLocalOf { LightCloudPalette }

private val CloudTypography =
    Typography(
        headlineLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                lineHeight = 38.sp,
                letterSpacing = (-0.4).sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 25.sp,
                lineHeight = 34.sp,
                letterSpacing = (-0.3).sp,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                letterSpacing = (-0.2).sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                letterSpacing = (-0.15).sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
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
                lineHeight = 21.sp,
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
                fontWeight = FontWeight.SemiBold,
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
    val palette = if (dark) DarkCloudPalette else LightCloudPalette
    val scheme =
        if (dark)
            darkColorScheme(
                primary = Color(0xFF85ACFF),
                onPrimary = Color(0xFF0A2457),
                secondary = Color(0xFF94B5F8),
                onSecondary = Color(0xFF0F2752),
                secondaryContainer = Color(0xFF1E2D47),
                onSecondaryContainer = Color(0xFFD8E5FF),
                tertiary = Color(0xFFF3B552),
                onTertiary = Color(0xFF3F2804),
                tertiaryContainer = Color(0xFF352815),
                onTertiaryContainer = Color(0xFFFFE1AD),
                onBackground = Color(0xFFE8EDF6),
                surfaceDim = Color(0xFF0D1117),
                surfaceBright = Color(0xFF2A3444),
                surfaceContainerLowest = Color(0xFF11161F),
                surfaceContainerLow = Color(0xFF151B24),
                surfaceContainer = Color(0xFF1B2330),
                surfaceContainerHigh = Color(0xFF222C3C),
                surfaceContainerHighest = Color(0xFF2B374A),
                outline = Color(0xFF7F90AA),
                outlineVariant = Color(0xFF2B3648),
                inverseSurface = Color(0xFFE8EDF6),
                inverseOnSurface = Color(0xFF17202E),
                inversePrimary = Color(0xFF2558D9),
                surfaceTint = Color(0xFF85ACFF),
                error = Color(0xFFF87171),
                onError = Color(0xFF5B0B0B),
                errorContainer = Color(0xFF47181B),
                onErrorContainer = Color(0xFFFFD8D6),
                background = Color(0xFF0D1117),
                surface = Color(0xFF151B24),
                surfaceVariant = Color(0xFF222C3C),
                onSurface = Color(0xFFE8EDF6),
                onSurfaceVariant = Color(0xFF9AA8BE),
                primaryContainer = Color(0xFF1D2E4F),
                onPrimaryContainer = Color(0xFFDCE8FF),
            )
        else
            lightColorScheme(
                primary = Color(0xFF2558D9),
                onPrimary = Color.White,
                secondary = Color(0xFF3B63A8),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFE9F0FA),
                onSecondaryContainer = Color(0xFF18366B),
                tertiary = Color(0xFFB36B12),
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFFEF2DB),
                onTertiaryContainer = Color(0xFF4D3309),
                onBackground = Color(0xFF161F2E),
                surfaceVariant = Color(0xFFECF1F8),
                surfaceDim = Color(0xFFDCE3EE),
                surfaceBright = Color.White,
                surfaceContainerLowest = Color(0xFFFFFFFF),
                surfaceContainerLow = Color(0xFFF6F8FC),
                surfaceContainer = Color(0xFFEEF2F8),
                surfaceContainerHigh = Color(0xFFE6ECF5),
                surfaceContainerHighest = Color(0xFFDCE4F0),
                outline = Color(0xFF7A8BA3),
                outlineVariant = Color(0xFFDCE3EE),
                inverseSurface = Color(0xFF1E2838),
                inverseOnSurface = Color(0xFFF4F6FA),
                inversePrimary = Color(0xFF85ACFF),
                surfaceTint = Color(0xFF2558D9),
                error = Color(0xFFCC2929),
                onError = Color.White,
                errorContainer = Color(0xFFFDECEC),
                onErrorContainer = Color(0xFF6A1414),
                background = Color(0xFFF4F6FA),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF161F2E),
                onSurfaceVariant = Color(0xFF5D6B82),
                primaryContainer = Color(0xFFE6EEFF),
                onPrimaryContainer = Color(0xFF143487),
            )
    SideEffect {
        (context as? Activity)?.let { activity ->
            activity.applyCloudSystemBars(dark)
            if (!transparentWindow) {
                activity.window.setBackgroundDrawable(scheme.background.toArgb().toDrawable())
            }
        }
    }
    CompositionLocalProvider(LocalCloudPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = CloudTypography,
            shapes =
                Shapes(
                    extraSmall = RoundedCornerShape(8.dp),
                    small = RoundedCornerShape(12.dp),
                    medium = RoundedCornerShape(16.dp),
                    large = RoundedCornerShape(20.dp),
                    extraLarge = RoundedCornerShape(26.dp),
                ),
            content = content,
        )
    }
}

val CloudColors: CloudPalette
    @Composable get() = LocalCloudPalette.current
val CloudBlue: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val CloudBg: Color
    @Composable get() = MaterialTheme.colorScheme.background
val CloudMuted: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

val CloudRed: Color
    @Composable get() = MaterialTheme.colorScheme.error
