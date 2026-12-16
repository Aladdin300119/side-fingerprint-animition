package com.example.sidefp.anim

import android.graphics.Canvas
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

const val PIF = 3.1415927f

/** Stateless math helpers. Every animation is a pure function of progress t in 0..1. */
object Fx {
    /** All painters stay within radius * EXTENT of the anchor; the overlay window is sized from this. */
    const val EXTENT = 1.3f

    fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v
    /** Maps t from [start,end] to 0..1 (clamped). */
    fun window(t: Float, start: Float, end: Float) = clamp01((t - start) / (end - start))
    fun easeOut(t: Float): Float { val u = 1f - t; return 1f - u * u * u }
    fun easeIn(t: Float) = t * t * t
    /** Fade in over [0,inEnd], hold, fade out over [outStart,1]. */
    fun fade(t: Float, inEnd: Float, outStart: Float): Float {
        val v = minOf(t / inEnd, (1f - t) / (1f - outStart), 1f)
        return if (v < 0f) 0f else v
    }

    /** Deterministic pseudo-random 0..1 so particles need no mutable state. */
    fun hash(i: Int, salt: Int = 0): Float {
        val x = sin(i * 12.9898f + salt * 78.233f) * 43758.547f
        return x - floor(x)
    }

    fun px(cx: Float, r: Float, a: Float) = cx + r * cos(a)
    fun py(cy: Float, r: Float, a: Float) = cy + r * sin(a)

    /** Angle measured relative to "into the screen"; mirrored for the right edge. */
    fun inward(dir: Float, rel: Float) = if (dir > 0f) rel else PIF - rel
}

/**
 * Per-run drawing context, REUSED for every frame (no per-frame allocation). Constant fields are
 * filled once when the run starts / the view is laid out; painters only read from it.
 * Colors are plain ARGB ints so no Color/Brush objects are created while drawing.
 */
class Frame {
    var cx = 0f
    var cy = 0f
    /** +1 when anchored on the left edge (effect expands right), -1 on the right edge. */
    var dir = 1f
    var radius = 1f
    /** Accent color without alpha (0xRRGGBB). */
    var rgb = 0x00E5FF
    var opacity = 1f
    var light = false

    fun count(full: Int) = if (light) max(4, (full * 0.4f).roundToInt()) else full

    /** Accent color with alpha*opacity applied. */
    fun a(alpha: Float): Int = (rgb and 0xFFFFFF) or (byte(alpha * opacity) shl 24)
    fun white(alpha: Float): Int = 0xFFFFFF or (byte(alpha * opacity) shl 24)
    fun tint(color: Int, alpha: Float): Int = (color and 0xFFFFFF) or (byte(alpha * opacity) shl 24)
    /** 0..255 alpha for paints that carry a shader (the shader's own alpha is multiplied by it). */
    fun alpha255(alpha: Float): Int = byte(alpha * opacity)

    private fun byte(v: Float): Int {
        val x = if (v < 0f) 0f else if (v > 1f) 1f else v
        return (x * 255f + 0.5f).toInt()
    }
}

/** Painters own their Paint/Path/shader objects, so each view/composable gets its OWN instance. */
interface AnimationPainter {
    fun draw(c: Canvas, t: Float, f: Frame)
}
