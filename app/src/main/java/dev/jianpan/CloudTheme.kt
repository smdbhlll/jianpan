package dev.jianpan

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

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
        else R.style.Theme_CloudDrive
    )
}

@Composable
fun CloudTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as CloudApp
    val dark = app.themeMode.dark(isSystemInDarkTheme())
    val scheme =
        if (dark)
            darkColorScheme(
                primary = Color(0xFFA5BCFF),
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
                primary = Color(0xFF2563EB),
                background = Color(0xFFF5F7FB),
                surface = Color.White,
                onSurface = Color(0xFF202938),
                onSurfaceVariant = Color(0xFF647187),
                primaryContainer = Color(0xFFEAF2FF),
                onPrimaryContainer = Color(0xFF193B75),
            )
    SideEffect {
        (context as? Activity)?.let { activity ->
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

val CloudBlue: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val CloudBg: Color
    @Composable get() = MaterialTheme.colorScheme.background
val CloudMuted: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
