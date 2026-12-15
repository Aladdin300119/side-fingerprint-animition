package com.example.sidefp.data

import com.example.sidefp.anim.AnimStyle

enum class EdgeSide(val label: String) { LEFT("Left edge"), RIGHT("Right edge") }

enum class TriggerMode(val label: String) {
    SCREEN_ON("Screen wake"),
    UNLOCK("Unlock"),
    BOTH("Wake + unlock")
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
    val trigger: TriggerMode = TriggerMode.BOTH,
    /** Fewer particles, no glow/chromatic/gradient passes: cheaper frames, still full refresh rate. */
    val lightEffects: Boolean = false,
    /** Limit redraws to ~30 fps (saves the most battery, looks less smooth). */
    val capFps30: Boolean = false,
    val serviceEnabled: Boolean = false
)
