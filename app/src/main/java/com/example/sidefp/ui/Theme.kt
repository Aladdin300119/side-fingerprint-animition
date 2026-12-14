package com.example.sidefp.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun FpTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

val AccentPresets: List<Pair<String, Int>> = listOf(
    "Cyan" to 0xFF00E5FF.toInt(),
    "Magenta" to 0xFFFF2D95.toInt(),
    "Lime" to 0xFF76FF03.toInt(),
    "Amber" to 0xFFFFB300.toInt(),
    "Violet" to 0xFF8E6CFF.toInt(),
    "Crimson" to 0xFFFF3B3B.toInt(),
    "Ice" to 0xFFE6F1FF.toInt()
)
