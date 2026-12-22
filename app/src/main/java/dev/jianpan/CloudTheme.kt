package dev.jianpan

import android.app.Activity
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toDrawable
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.lightColorScheme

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

object CloudRadius {
    val xs = 6.dp
    val sm = 10.dp
    val md = 14.dp
    val task = 16.dp
    val lg = 18.dp
    val xl = 24.dp
    val sheet = 28.dp
    val pill = 999.dp
}

object CloudShape {
    val xs = RoundedCornerShape(CloudRadius.xs)
    val sm = RoundedCornerShape(CloudRadius.sm)
    val md = RoundedCornerShape(CloudRadius.md)
    val task = RoundedCornerShape(CloudRadius.task)
    val lg = RoundedCornerShape(CloudRadius.lg)
    val xl = RoundedCornerShape(CloudRadius.xl)
    val sheet = RoundedCornerShape(topStart = CloudRadius.sheet, topEnd = CloudRadius.sheet)
    val toolbar = RoundedCornerShape(bottomStart = CloudRadius.lg, bottomEnd = CloudRadius.lg)
    val pill = RoundedCornerShape(CloudRadius.pill)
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
val LocalMiuixBackdrop = compositionLocalOf<LayerBackdrop?> { null }
val LocalHasMiuixScaffold = compositionLocalOf { false }

@Composable
fun rememberMiuixBackdrop(): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
}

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
    val canvas = tone(0xFFF5F6F8, 0xFF000000)
    val cardSurface = tone(0xFFFFFFFF, 0xFF1C1D22)
    val cardSurfaceMuted = tone(0xFFF0F2F6, 0xFF262830)
    val cardBorder = tone(0x12000000, 0x18FFFFFF)
    val selectedSurface = tone(0xFFEAF2FF, 0xFF1C2D4D)
    val selectedBorder = tone(0xFF3482FF, 0xFF277AF7)
    val navSurface = tone(0xECFFFFFF, 0xE618191E)
    val navIndicator = tone(0xFFE3EEFF, 0xFF1E345A)
    val sheet = tone(0xFFFFFFFF, 0xFF1E1F24)
    val scrim = tone(0x4D000000, 0x80000000)
    val divider = tone(0xFFE6EAF0, 0xFF2C2E36)
    val primary = tone(0xFF111827, 0xFFF2F4F8)
    val secondary = tone(0xFF6B7280, 0xFF9CA3AF)
    val tertiary = tone(0xFF9CA3AF, 0xFF6B7280)
    val baidu = tone(0xFF1677FF, 0xFF529BFF)
    val baiduContainer = tone(0xFFEBF3FF, 0xFF142642)
    val pan115 = tone(0xFFEA580C, 0xFFFB923C)
    val pan115Container = tone(0xFFFFF3EB, 0xFF3A2012)
    val heroStart = baiduContainer
    val heroEnd = cardSurface
    val heroBaiduStart = tone(0xFFF0F6FF, 0xFF142034)
    val hero115Start = tone(0xFFFFF5EE, 0xFF2C1B12)
    val musicGlowStart = tone(0xFFFCE7F3, 0xFF2B1424)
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
    val danger = tone(0xFFE94634, 0xFFF87171)
    val dangerContainer = tone(0xFFFEF2F2, 0xFF3B1518)
    val shimmer = tone(0x80FFFFFF, 0x1AFFFFFF)
    val toast = tone(0xFF1C1D22, 0xFF34363D)
}

private val LightCloudPalette = CloudPalette(false)
private val DarkCloudPalette = CloudPalette(true)
val LocalCloudPalette = staticCompositionLocalOf { LightCloudPalette }

private val MiuixLightColors = lightColorScheme(
    primary = Color(0xFF3482FF),
    primaryVariant = Color(0xFF3482FF),
    primaryContainer = Color(0xFFEAF2FF),
    onPrimaryContainer = Color(0xFF3482FF),
    tertiaryContainer = Color(0xFFEAF2FF),
    onTertiaryContainer = Color(0xFF3482FF),
    surface = Color(0xFFF5F6F8),
    background = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F2F6),
    surfaceContainerHighest = Color(0xFFE6EAF0),
    secondaryContainer = Color(0xFFF0F2F6),
    secondaryVariant = Color(0xFFEDF0F5),
    dividerLine = Color(0xFFE6EAF0),
    outline = Color(0xFFD6DCE5),
    error = Color(0xFFE94634),
    errorContainer = Color(0xFFFEF2F2),
    onErrorContainer = Color(0xFFE94634),
)

private val MiuixDarkColors = darkColorScheme(
    primary = Color(0xFF277AF7),
    primaryVariant = Color(0xFF3C8BFF),
    primaryContainer = Color(0xFF1C2D4D),
    onPrimaryContainer = Color(0xFF6BA8FF),
    tertiaryContainer = Color(0xFF1C2D4D),
    onTertiaryContainer = Color(0xFF6BA8FF),
    surface = Color(0xFF000000),
    background = Color(0xFF1C1D22),
    surfaceContainer = Color(0xFF1C1D22),
    surfaceContainerHigh = Color(0xFF262830),
    surfaceContainerHighest = Color(0xFF30333D),
    secondaryContainer = Color(0xFF262830),
    secondaryVariant = Color(0xFF2A2C34),
    dividerLine = Color(0xFF2C2E36),
    outline = Color(0xFF3B3E48),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF3B1518),
    onErrorContainer = Color(0xFFF87171),
)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    fontFeatureSettings = "tnum",
)

val CloudBadgeStyle = type(10, 14, FontWeight.Medium)

private val CloudMiuixTextStyles = defaultTextStyles(
    main = type(15, 22, FontWeight.Normal),
    paragraph = type(15, 22, FontWeight.Normal),
    body1 = type(15, 22, FontWeight.Normal),
    body2 = type(13, 19, FontWeight.Normal),
    button = type(15, 20, FontWeight.SemiBold),
    footnote1 = type(12, 17, FontWeight.Normal),
    footnote2 = type(11, 14, FontWeight.Medium),
    headline1 = type(16, 22, FontWeight.SemiBold),
    headline2 = type(15, 20, FontWeight.Medium),
    subtitle = type(13, 18, FontWeight.SemiBold),
    title1 = type(28, 36, FontWeight.Bold),
    title2 = type(22, 30, FontWeight.Bold),
    title3 = type(19, 26, FontWeight.SemiBold),
    title4 = type(17, 24, FontWeight.SemiBold),
)

object CloudType {
    val headlineLarge: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.title1
    val headlineMedium: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.title2
    val headlineSmall: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.title3
    val titleLarge: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.title4
    val titleMedium: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.headline1
    val titleSmall: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.headline2
    val bodyLarge: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.body1
    val bodyMedium: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.body2
    val bodySmall: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.footnote1
    val labelLarge: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.button
    val labelMedium: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.subtitle
    val labelSmall: TextStyle @Composable @ReadOnlyComposable get() = MiuixTheme.textStyles.footnote2
}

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
    val colors = if (dark) MiuixDarkColors else MiuixLightColors
    val reduced = reducedMotion()
    SideEffect {
        (context as? Activity)?.let { activity ->
            activity.applyCloudSystemBars(dark)
            if (!transparentWindow) {
                activity.window.setBackgroundDrawable(colors.surface.toArgb().toDrawable())
            }
        }
    }
    MiuixTheme(colors = colors, textStyles = CloudMiuixTextStyles) {
        val providers = buildList {
            add(LocalCloudPalette provides palette)
            add(LocalReduceMotion provides reduced)
            add(LocalContentColor provides palette.primary)
            if (reduced) add(LocalOverscrollFactory provides null)
        }
        CompositionLocalProvider(*providers.toTypedArray(), content = content)
    }
}

val CloudColors: CloudPalette
    @Composable @ReadOnlyComposable get() = LocalCloudPalette.current
val CloudBlue: Color
    @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.primary
val CloudBg: Color
    @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.surface
val CloudMuted: Color
    @Composable @ReadOnlyComposable get() = LocalCloudPalette.current.secondary
val CloudRed: Color
    @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme.error
