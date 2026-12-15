package com.example.sidefp.anim

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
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

    fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    /** Maps t from [start,end] to 0..1 (clamped). */
    fun window(t: Float, start: Float, end: Float) = clamp01((t - start) / (end - start))
    fun easeOut(t: Float): Float { val u = 1f - t; return 1f - u * u * u }
    fun easeIn(t: Float) = t * t * t
    /** Fade in over [0,inEnd], hold, fade out over [outStart,1]. */
    fun fade(t: Float, inEnd: Float, outStart: Float) =
        minOf(t / inEnd, (1f - t) / (1f - outStart), 1f).coerceAtLeast(0f)

    /** Deterministic pseudo-random 0..1 so particles need no mutable state. */
    fun hash(i: Int, salt: Int = 0): Float {
        val x = sin(i * 12.9898f + salt * 78.233f) * 43758.547f
        return x - floor(x)
    }

    /**
     * Draws [style] with an optional aim rotation and spread (squash perpendicular to the aim).
     * Mirrors the rotation for the right edge so "up" always means up. The squashed/rotated shape
     * never leaves the radius * EXTENT circle, so the overlay window size stays valid.
     */
    fun draw(scope: DrawScope, style: AnimStyle, t: Float, f: Frame, aimDeg: Float, spread: Float) {
        if (aimDeg == 0f && spread >= 0.999f) {
            style.painter.draw(scope, t, f)
            return
        }
        scope.withTransform({
            rotate(aimDeg * f.dir, f.center)
            scale(1f, spread, f.center)
        }) { style.painter.draw(this, t, f) }
    }

    fun polar(c: Offset, r: Float, a: Float) = Offset(c.x + r * cos(a), c.y + r * sin(a))

    /** Angle measured relative to "into the screen"; mirrored for the right edge. */
    fun inward(dir: Float, rel: Float) = if (dir > 0f) rel else PIF - rel
}

/** Per-frame drawing context handed to painters. */
class Frame(
    val center: Offset,
    /** +1 when anchored on the left edge (effect expands right), -1 on the right edge. */
    val dir: Float,
    val radius: Float,
    val color: Color,
    val opacity: Float,
    val light: Boolean
) {
    fun count(full: Int) = if (light) max(4, (full * 0.4f).roundToInt()) else full
    fun a(alpha: Float) = color.copy(alpha = (alpha * opacity).coerceIn(0f, 1f))
    fun white(alpha: Float) = Color.White.copy(alpha = (alpha * opacity).coerceIn(0f, 1f))
}

interface AnimationPainter {
    fun draw(scope: DrawScope, t: Float, f: Frame)
}
