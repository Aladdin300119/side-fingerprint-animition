package com.example.sidefp.anim

import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Gradients built ONCE per run, in unit space (radius 1 at the origin). A painter draws them with
 * canvas.translate/scale instead of creating a new Brush/Shader for every circle of every frame,
 * and fades them with Paint.alpha. Rebuilt only if the accent color changes.
 */
class UnitShaders {
    private var rgb = -1
    lateinit var fade: Shader      // accent (opaque) in the middle -> transparent edge
    lateinit var glow: Shader      // transparent middle -> accent edge (water body)
    lateinit var flare: Shader     // white -> accent -> transparent
    lateinit var bead: Shader      // white -> accent -> faint accent (water drops)
    lateinit var ring: Shader      // soft band peaking at 87% of the radius (aurora)
    lateinit var ringThin: Shader  // tighter band peaking at 91% (water ripple)
    lateinit var beam: Shader      // vertical: transparent -> accent -> transparent, y in -1..1

    fun ensure(rgb: Int) {
        val color = rgb and 0xFFFFFF
        if (color == this.rgb) return
        this.rgb = color
        val opaque = color or (0xFF shl 24)
        val clear = color
        val white = -1 // 0xFFFFFFFF
        val mid = color or (140 shl 24)
        val faint = color or (38 shl 24)
        val whiteBead = 0xFFFFFF or (242 shl 24)
        val accentBead = color or (153 shl 24)

        fade = radial(intArrayOf(opaque, clear), floatArrayOf(0f, 1f))
        glow = radial(intArrayOf(clear, opaque), floatArrayOf(0f, 1f))
        flare = radial(intArrayOf(white, mid, clear), floatArrayOf(0f, 0.5f, 1f))
        bead = radial(intArrayOf(whiteBead, accentBead, faint), floatArrayOf(0f, 0.5f, 1f))
        ring = radial(intArrayOf(clear, clear, opaque, clear), floatArrayOf(0f, 0.609f, 0.87f, 1f))
        ringThin = radial(intArrayOf(clear, clear, opaque, clear), floatArrayOf(0f, 0.727f, 0.909f, 1f))
        beam = LinearGradient(0f, -1f, 0f, 1f, intArrayOf(clear, opaque, clear), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }

    private fun radial(colors: IntArray, stops: FloatArray): Shader =
        RadialGradient(0f, 0f, 1f, colors, stops, Shader.TileMode.CLAMP)
}
