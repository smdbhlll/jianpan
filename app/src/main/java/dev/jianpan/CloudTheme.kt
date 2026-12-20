package dev.jianpan

import android.app.Activity
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.*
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

object CloudSpacing {
    val none = 0.dp
    val thin = 1.dp
    val stroke = 2.dp
    val tiny = 3.dp
    val dot = 4.5.dp
    val track = 5.dp
    val compact = 6.dp
    val insetSmall = 10.dp
    val control = 14.dp
    val smallIcon = 18.dp
    val emphasis = 26.dp
    val largeIcon = 28.dp
    val avatarSmall = 34.dp
    val handle = 36.dp
    val tileIcon = 40.dp
    val toolbar = 52.dp
    val avatar = 54.dp
    val fab = 56.dp
    val navigation = 60.dp
    val rail = 80.dp
    val artwork = 62.dp
    val illustration = 72.dp
    val heroImage = 92.dp
    val skeleton = 120.dp
    val gridCell = 132.dp
    val recent = 168.dp
    val smallPanel = 180.dp
    val mediumPanel = 200.dp
    val menuMin = 232.dp
    val picker = 240.dp
    val dialogBody = 260.dp
    val menuMax = 300.dp
    val playerSide = 336.dp
    val emptyWidth = 360.dp
    val panelMax = 400.dp
    val previewMax = 420.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val inset = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val icon = 22.dp
    val preview = 44.dp
    val touch = 48.dp
    val row = 64.dp
    val clearance = 96.dp
    val contentWidth = 840.dp
    val wide = 600.dp
    val hairline = 0.5.dp
    val outline = 1.5.dp
}

object FixedColor {
    val white = Color.White
    val black = Color.Black
}

object CloudShape {
    val xs = RoundedCornerShape(6.dp)
    val sm = RoundedCornerShape(10.dp)
    val md = RoundedCornerShape(14.dp)
    val task = RoundedCornerShape(16.dp)
    val lg = RoundedCornerShape(18.dp)
    val xl = RoundedCornerShape(24.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val toolbar = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
    val pill = RoundedCornerShape(999.dp)
    val material = Shapes(xs, sm, md, lg, xl)
}

object Motion {
    const val instant = 100
    const val fast = 180
    const val normal = 260
    const val medium = 320
    const val image = 150
    const val reveal = 200
    const val search = 220
    const val directory = 240
    const val sweep = 1200
    const val pressed = 0.985f
    val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    fun <Type> snappy() = spring<Type>(dampingRatio = .78f, stiffness = 500f)
    fun <Type> gentle() = spring<Type>(dampingRatio = .85f, stiffness = 350f)
    fun <Type> trailingEdge() = spring<Type>(dampingRatio = .88f, stiffness = 170f)
    fun <Type> standard(duration: Int = normal) = tween<Type>(duration, easing = easing)
}

val LocalReduceMotion = compositionLocalOf { false }

@Composable
private fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun disabled() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember(resolver) { mutableStateOf(disabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = disabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

@Immutable
class CloudPalette(val isDark: Boolean) {
    private fun tone(light: Long, dark: Long) = Color(if (isDark) dark else light)
    val canvas = tone(0xFFF4F6FA, 0xFF000000)
    val cardSurface = tone(0xFFFFFFFF, 0xFF17181C)
    val cardSurfaceMuted = tone(0xFFEEF1F6, 0xFF22242A)
    val cardBorder = tone(0x14000000, 0x18FFFFFF)
    val selectedSurface = tone(0xFFEBF2FF, 0xFF1B2B4B)
    val selectedBorder = tone(0xFF2563EB, 0xFF4B83FF)
    val navSurface = tone(0xECFFFFFF, 0xE614161A)
    val navIndicator = tone(0xFFE1EBFF, 0xFF1E345A)
    val sheet = tone(0xFFFFFFFF, 0xFF1B1D22)
    val scrim = tone(0x52000000, 0x73000000)
    val divider = tone(0xFFE7ECF3, 0xFF272A32)
    val primary = tone(0xFF111827, 0xFFF3F4F6)
    val secondary = tone(0xFF6B7280, 0xFF9CA3AF)
    val tertiary = tone(0xFF9CA3AF, 0xFF6B7280)
    val baidu = tone(0xFF1677FF, 0xFF529BFF)
    val baiduContainer = tone(0xFFEBF3FF, 0xFF142642)
    val pan115 = tone(0xFFEA580C, 0xFFFB923C)
    val pan115Container = tone(0xFFFFF3EB, 0xFF3A2012)
    val heroStart = baiduContainer
    val heroEnd = cardSurface
    val heroBaiduStart = tone(0xFFF2F7FF, 0xFF162033)
    val hero115Start = tone(0xFFFFF6F0, 0xFF2B1C13)
    val musicGlowStart = tone(0xFFFCE7F3, 0xFF2A1424)
    val musicGlowEnd = tone(0xFFEEF2FF, 0xFF111629)
    val folder = tone(0xFFF59E0B, 0xFFFBBF24)
    val folderContainer = tone(0xFFFFF7E6, 0xFF332611)
    val video = tone(0xFF6366F1, 0xFF818CF8)
    val videoContainer = tone(0xFFEEF2FF, 0xFF1E2040)
    val audio = tone(0xFFEC4899, 0xFFF472B6)
    val audioContainer = tone(0xFFFDF2F8, 0xFF361728)
    val image = tone(0xFF10B981, 0xFF34D399)
    val imageContainer = tone(0xFFECFDF5, 0xFF122E24)
    val document = tone(0xFF3B82F6, 0xFF60A5FA)
    val documentContainer = tone(0xFFEFF6FF, 0xFF172540)
    val archive = tone(0xFF8B5CF6, 0xFFA78BFA)
    val archiveContainer = tone(0xFFF5F3FF, 0xFF261E3D)
    val installer = tone(0xFF22C55E, 0xFF4ADE80)
    val installerContainer = tone(0xFFF0FDF4, 0xFF14301E)
    val torrent = tone(0xFFF97316, 0xFFFB923C)
    val torrentContainer = tone(0xFFFFF7ED, 0xFF382012)
    val unknown = tone(0xFF6B7280, 0xFF9CA3AF)
    val unknownContainer = tone(0xFFF3F4F6, 0xFF272930)
    val success = tone(0xFF16A34A, 0xFF4ADE80)
    val successContainer = installerContainer
    val warning = tone(0xFFD97706, 0xFFFBBF24)
    val warningContainer = folderContainer
    val danger = tone(0xFFDC2626, 0xFFF87171)
    val dangerContainer = tone(0xFFFEF2F2, 0xFF3B1518)
    val shimmer = tone(0x80FFFFFF, 0x1AFFFFFF)
    val toast = tone(0xFF1A1B1E, 0xFF34363D)
    val scheme = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = selectedBorder, onPrimary = Color.White, secondary = selectedBorder,
        primaryContainer = selectedSurface, onPrimaryContainer = selectedBorder,
        secondaryContainer = cardSurfaceMuted, onSecondaryContainer = primary,
        tertiary = warning, tertiaryContainer = warningContainer, onTertiaryContainer = primary,
        background = canvas, onBackground = primary, surface = cardSurface, onSurface = primary,
        surfaceVariant = cardSurfaceMuted, onSurfaceVariant = secondary, outline = tertiary,
        outlineVariant = divider, surfaceTint = Color.Transparent, surfaceDim = canvas,
        surfaceContainerLowest = canvas, surfaceContainerLow = cardSurface,
        surfaceContainer = cardSurfaceMuted, surfaceContainerHigh = sheet, surfaceContainerHighest = cardSurfaceMuted,
        inverseSurface = toast, inverseOnSurface = Color.White, inversePrimary = Color.White,
        error = danger, errorContainer = dangerContainer, onError = Color.White, onErrorContainer = danger,
        scrim = scrim,
    )
}

private val LightCloudPalette = CloudPalette(false)
private val DarkCloudPalette = CloudPalette(true)
val LocalCloudPalette = staticCompositionLocalOf { LightCloudPalette }

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = FontFamily.SansSerif, fontSize = size.sp, lineHeight = line.sp,
    fontWeight = weight, fontFeatureSettings = "tnum",
)

val CloudBadgeStyle = type(10, 14, FontWeight.Medium)
private val CloudTypography = Typography(
    headlineLarge = type(26, 34, FontWeight.Bold),
    headlineMedium = type(22, 30, FontWeight.Bold),
    headlineSmall = type(19, 26, FontWeight.SemiBold),
    titleLarge = type(17, 24, FontWeight.SemiBold),
    titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(15, 20, FontWeight.Medium),
    bodyLarge = type(15, 22, FontWeight.Normal),
    bodyMedium = type(14, 20, FontWeight.Normal),
    bodySmall = type(12, 17, FontWeight.Normal),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 16, FontWeight.Medium),
    labelSmall = type(11, 14, FontWeight.Medium),
)

enum class ThemeMode(val label: String) {
    LIGHT("浅色"),
    DARK("深色"),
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
    val scheme = palette.scheme
    SideEffect {
        (context as? Activity)?.let { activity ->
            activity.applyCloudSystemBars(dark)
            if (!transparentWindow) {
                activity.window.setBackgroundDrawable(scheme.background.toArgb().toDrawable())
            }
        }
    }
    CompositionLocalProvider(LocalCloudPalette provides palette, LocalReduceMotion provides reducedMotion(),
        LocalContentColor provides palette.primary) {
        MaterialTheme(
            colorScheme = scheme,
            typography = CloudTypography,
            shapes = CloudShape.material,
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
