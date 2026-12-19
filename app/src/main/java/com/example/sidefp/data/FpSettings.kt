package com.example.sidefp.data

import androidx.annotation.StringRes
import com.example.sidefp.R
import com.example.sidefp.anim.AnimStyle

enum class EdgeSide(@StringRes val labelRes: Int) {
    LEFT(R.string.side_left),
    RIGHT(R.string.side_right)
}

enum class TriggerMode(@StringRes val labelRes: Int) {
    SCREEN_ON(R.string.trig_wake),
    UNLOCK(R.string.trig_unlock),
    BOTH(R.string.trig_both)
}

enum class ThemeMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark)
}

/** Immutable snapshot of every user preference. */
data class FpSettings(
    val style: AnimStyle = AnimStyle.CYBER_PULSE,
    val side: EdgeSide = EdgeSide.RIGHT,
    /** Vertical anchor as a fraction (0..1) of the physical screen height in portrait. */
    val yFraction: Float = 0.30f,
    val colorArgb: Int = 0xFF00E5FF.toInt(),
    val scale: Float = 1f,
    val speed: Float = 1f,
    val opacity: Float = 0.9f,
    /** Aim of the effect relative to "straight into the screen": negative = up, positive = down. */
    val aimDeg: Float = 0f,
    /** 1.0 = full round effect, lower = narrower beam (squashed perpendicular to the aim). */
    val spread: Float = 1f,
    /** Default: play on unlock (the moment the effect is actually visible behind a lock screen). */
    val trigger: TriggerMode = TriggerMode.UNLOCK,
    /** Fewer particles, no glow/chromatic/gradient passes. Default OFF = full, normal effects. */
    val lightEffects: Boolean = false,
    /** Limit redraws to ~30 fps. */
    val capFps30: Boolean = true,
    /** Auto-lighten effects when Battery Saver is on or the battery is low and not charging. */
    val smartPower: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Play the selected short UI sound after the first animation frame is drawn. */
    val soundEnabled: Boolean = false,
    /** Master switch: when off, wake/unlock never plays an effect (test buttons still work). */
    val enabled: Boolean = true,
    /** The foreground service should run (alternative to the accessibility service). */
    val serviceEnabled: Boolean = false
)
