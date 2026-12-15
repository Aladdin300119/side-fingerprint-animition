package com.example.sidefp.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.sidefp.data.ThemeMode

@Composable
fun resolveDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Material 3 theme: Dynamic Color on Android 12+ (when enabled), a cyan/violet brand scheme otherwise. */
@Composable
fun FpTheme(mode: ThemeMode = ThemeMode.SYSTEM, dynamic: Boolean = true, content: @Composable () -> Unit) {
    val dark = resolveDark(mode)
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> BrandDark
        else -> BrandLight
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private val BrandDark = darkColorScheme(
    primary = Color(0xFF5CE1E6),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF004F54),
    onPrimaryContainer = Color(0xFF9CF1F5),
    secondary = Color(0xFFB9A7FF),
    tertiary = Color(0xFFFF8AC4),
    background = Color(0xFF0B1114),
    onBackground = Color(0xFFE0E3E4),
    surface = Color(0xFF0B1114),
    onSurface = Color(0xFFE0E3E4),
    surfaceVariant = Color(0xFF3F4849),
    onSurfaceVariant = Color(0xFFBEC8C9),
    outline = Color(0xFF899393)
)

private val BrandLight = lightColorScheme(
    primary = Color(0xFF006970),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9CF1F5),
    onPrimaryContainer = Color(0xFF002022),
    secondary = Color(0xFF5B4FA8),
    tertiary = Color(0xFF9C2F6E),
    background = Color(0xFFF5FAFB),
    onBackground = Color(0xFF171D1E),
    surface = Color(0xFFF5FAFB),
    onSurface = Color(0xFF171D1E),
    surfaceVariant = Color(0xFFDAE4E5),
    onSurfaceVariant = Color(0xFF3F4849),
    outline = Color(0xFF6F797A)
)

val AccentPresets: List<Pair<String, Int>> = listOf(
    "Cyan" to 0xFF00E5FF.toInt(),
    "Magenta" to 0xFFFF2D95.toInt(),
    "Lime" to 0xFF76FF03.toInt(),
    "Amber" to 0xFFFFB300.toInt(),
    "Violet" to 0xFF8E6CFF.toInt(),
    "Crimson" to 0xFFFF3B3B.toInt(),
    "Ice" to 0xFFE6F1FF.toInt()
)
