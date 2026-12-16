package com.example.sidefp.anim

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Base for all painters. Nothing here allocates while drawing: one Paint, one Path and one RectF are
 * reused, gradients come from [UnitShaders] (built once), and colors are plain ints.
 * Aim rotation, spread and size are NOT handled here: they are cheap view/layer transforms
 * (graphicsLayer / View.rotation / View.scaleY) applied by the host.
 */
abstract class BasePainter : AnimationPainter {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    protected val path = Path()
    protected val oval = RectF()
    protected val sh = UnitShaders()

    protected fun fill(color: Int) {
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = color
    }

    protected fun stroke(width: Float, color: Int) {
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        p.color = color
    }

    /** Draws a unit-space gradient as a disc of radius [r] at (cx, cy), faded by [alpha] (0..255). */
    protected fun fillUnit(c: Canvas, shader: Shader, cx: Float, cy: Float, r: Float, alpha: Int) {
        if (r < 0.5f || alpha <= 0) return
        p.style = Paint.Style.FILL
        p.shader = shader
        p.alpha = alpha
        c.save()
        c.translate(cx, cy)
        c.scale(r, r)
        c.drawCircle(0f, 0f, 1f, p)
        c.restore()
        p.shader = null
    }
}

/** 1. Expanding neon rings with a chromatic red/blue split. */
class CyberPulsePainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val env = Fx.fade(t, 0.06f, 0.6f)
        fillUnit(c, sh.fade, f.cx, f.cy, f.radius * 0.4f, f.alpha255(0.7f * env))
        val base = f.radius * 0.022f
        for (k in 0 until 4) {
            val local = Fx.window(t, k * 0.12f, k * 0.12f + 0.62f)
            if (local <= 0f || local >= 1f) continue
            val r = f.radius * 1.2f * Fx.easeOut(local)
            val u = 1f - local
            val alpha = u * sqrt(u) // (1 - local)^1.5
            val sw = base * (1.6f - local)
            if (!f.light) {
                stroke(sw * 5f, f.a(alpha * 0.22f)); c.drawCircle(f.cx, f.cy, r, p)
                val off = sw * 0.8f
                stroke(sw * 0.7f, f.tint(RED, alpha * 0.55f)); c.drawCircle(f.cx, f.cy, r + off, p)
                stroke(sw * 0.7f, f.tint(BLUE, alpha * 0.55f)); c.drawCircle(f.cx, f.cy, r - off, p)
            }
            stroke(sw, f.a(alpha)); c.drawCircle(f.cx, f.cy, r, p)
        }
    }

    private companion object {
        const val RED = 0xFF2E63
        const val BLUE = 0x2E7BFF
    }
}

/** 2. Jagged electric arcs + particles that spiral in and converge into a flash. */
class PlasmaArcPainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val env = Fx.fade(t, 0.1f, 0.8f)
        val conv = Fx.easeIn(Fx.window(t, 0.05f, 0.85f))
        val w = f.radius * 0.012f
        val step = (t * 26f).toInt() // jitter refreshes ~26x/s for a crackling look
        for (i in 0 until f.count(7)) {
            val rel = (Fx.hash(i, 1) - 0.5f) * 2.4f + sin(t * 5f + i) * 0.35f
            val ang = Fx.inward(f.dir, rel)
            val orbit = f.radius * (0.55f + 0.45f * Fx.hash(i, 2)) * (1f - 0.9f * conv)
            val sx = Fx.px(f.cx, orbit, ang)
            val sy = Fx.py(f.cy, orbit, ang)
            val nx = -sin(ang)
            val ny = cos(ang)
            path.rewind()
            path.moveTo(sx, sy)
            for (s in 1..10) {
                val u = s / 10f
                val amp = f.radius * 0.07f * sin(u * PIF) * (Fx.hash(i * 31 + s, step) * 2f - 1f)
                path.lineTo(sx + (f.cx - sx) * u + nx * amp, sy + (f.cy - sy) * u + ny * amp)
            }
            if (!f.light) { stroke(w * 5f, f.a(0.28f * env)); c.drawPath(path, p) }
            stroke(w * 1.8f, f.a(0.9f * env)); c.drawPath(path, p)
            stroke(w * 0.6f, f.white(0.9f * env)); c.drawPath(path, p)
        }
        val pr = f.radius * 0.011f
        for (i in 0 until f.count(30)) {
            val spin = if (i % 2 == 0) 2.2f else -2.2f
            val ang = Fx.inward(f.dir, (Fx.hash(i, 5) - 0.5f) * 3f + t * spin)
            val rr = f.radius * (0.25f + 0.75f * Fx.hash(i, 6)) * (1f - conv)
            fill(f.a(env))
            c.drawCircle(Fx.px(f.cx, rr, ang), Fx.py(f.cy, rr, ang), pr * (1f + Fx.hash(i, 7)), p)
        }
        val flash = sin(PIF * Fx.window(t, 0.75f, 1f))
        if (flash > 0.01f) fillUnit(c, sh.flare, f.cx, f.cy, f.radius * 0.5f * flash, f.alpha255(0.9f * flash))
    }
}

/** 3. Concentric damped ripples with specular glints and a soft watery body. */
class LiquidRipplePainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val bodyR = f.radius * 1.1f * Fx.easeOut(Fx.window(t, 0f, 0.8f))
        fillUnit(c, sh.glow, f.cx, f.cy, bodyR, f.alpha255(0.16f * (1f - t)))
        for (k in 0 until min(5, f.count(5))) {
            val local = Fx.window(t, k * 0.09f, k * 0.09f + 0.75f)
            if (local <= 0f || local >= 1f) continue
            val r = f.radius * 1.15f * Fx.easeOut(local)
            val damp = 1f - local
            val wobble = sin(local * PIF * 5f - k) * damp
            val sw = (f.radius * 0.03f * (1f + 0.6f * wobble)).coerceAtLeast(1.5f)
            val alpha = damp * 0.85f
            stroke(sw * 3.5f, f.a(alpha * 0.2f)); c.drawCircle(f.cx, f.cy, r, p)
            stroke(sw, f.a(alpha)); c.drawCircle(f.cx, f.cy, r, p)
            if (!f.light && r > 4f) {
                oval.set(f.cx - r, f.cy - r, f.cx + r, f.cy + r)
                stroke(sw * 0.7f, f.white(alpha * 0.9f))
                c.drawArc(oval, if (f.dir > 0f) -60f else 210f, 30f, false, p)
            }
        }
    }
}

/** 4. Rotating tick rings that decelerate and lock into alignment, then a hexagon seals. */
class HexOrbitPainter : BasePainter() {
    private val radii = floatArrayOf(0.45f, 0.7f, 0.95f)
    private val ticks = intArrayOf(36, 24, 16)

    override fun draw(c: Canvas, t: Float, f: Frame) {
        val env = Fx.fade(t, 0.1f, 0.82f)
        val lock = Fx.easeOut(Fx.window(t, 0f, 0.7f))
        for (k in 0 until 3) {
            val r = f.radius * radii[k] * (0.88f + 0.12f * lock)
            val rot = (1f - lock) * 2f * PIF * (k + 1) * (if (k % 2 == 0) 1f else -1f)
            val n = if (f.light) ticks[k] / 2 else ticks[k]
            stroke(f.radius * 0.006f + 1f, f.a(0.2f * env)); c.drawCircle(f.cx, f.cy, r, p)
            val majorEvery = (n / 8).coerceAtLeast(1)
            val tickColor = f.a((0.4f + 0.6f * lock) * env)
            for (i in 0 until n) {
                val ang = rot + i * 2f * PIF / n
                val major = i % majorEvery == 0
                val len = f.radius * (if (major) 0.09f else 0.05f)
                stroke(f.radius * (if (major) 0.014f else 0.008f), tickColor)
                val ca = cos(ang)
                val sa = sin(ang)
                c.drawLine(f.cx + r * ca, f.cy + r * sa, f.cx + (r + len) * ca, f.cy + (r + len) * sa, p)
            }
        }
        val settle = Fx.window(t, 0.65f, 1f)
        val hr = f.radius * 0.38f * (1f + 0.15f * sin(PIF * settle))
        path.rewind()
        for (i in 0..5) {
            val a = PIF / 6f + i * PIF / 3f
            val x = Fx.px(f.cx, hr, a)
            val y = Fx.py(f.cy, hr, a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        stroke(f.radius * 0.012f, f.a(env * (0.3f + 0.7f * lock))); c.drawPath(path, p)
        fill(f.a(env * lock)); c.drawCircle(f.cx, f.cy, f.radius * 0.025f, p)
    }
}

/** 5. Biometric scan beam sweeping a tick-marked grid, ending with a success frame. */
class LaserSweepPainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val env = Fx.fade(t, 0.08f, 0.85f)
        val w = f.radius * 0.95f
        val h = f.radius * 0.75f
        val cy = f.cy
        val x0 = f.cx
        val x1 = x0 + f.dir * w
        val left = min(x0, x1)
        val beamY = cy + h * sin(Fx.window(t, 0.05f, 0.85f) * 3f * PIF)

        stroke(1.2f, f.a(0.1f * env))
        for (i in 1..6) {
            val x = x0 + f.dir * w * i / 6f
            c.drawLine(x, cy - h, x, cy + h, p)
        }
        val tc = if (f.light) 8 else 16
        for (j in -tc..tc) {
            val y = cy + h * j / tc
            val major = j % 4 == 0
            val passed = abs(y - beamY) < h * 0.12f
            stroke(if (major) 2.5f else 1.5f, f.a((if (passed) 0.95f else 0.35f) * env))
            c.drawLine(x0, y, x0 + f.dir * w * (if (major) 0.16f else 0.08f), y, p)
        }
        stroke(1.5f, f.a(0.18f * env)); c.drawRect(left, cy - h, left + w, cy + h, p)

        val band = f.radius * 0.13f
        if (!f.light) {
            p.style = Paint.Style.FILL
            p.shader = sh.beam
            p.alpha = f.alpha255(0.4f * env)
            c.save()
            c.translate(left, beamY)
            c.scale(1f, band)
            c.drawRect(0f, -1f, w, 1f, p)
            c.restore()
            p.shader = null
        }
        stroke(f.radius * 0.014f + 1f, f.a(0.9f * env)); c.drawLine(x0, beamY, x1, beamY, p)
        stroke(f.radius * 0.005f + 1f, f.white(0.95f * env)); c.drawLine(x0, beamY, x1, beamY, p)

        val ok = Fx.window(t, 0.85f, 1f)
        if (ok > 0f) { stroke(3f, f.a(0.7f * sin(PIF * ok))); c.drawRect(left, cy - h, left + w, cy + h, p) }
    }
}

/** 6. Flare + shockwave + streaking particles. */
class SupernovaPainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val coreAlpha = (1f - t * 1.3f).coerceAtLeast(0f)
        val coreR = f.radius * (0.25f + 0.55f * Fx.easeOut(Fx.window(t, 0f, 0.4f)))
        if (coreAlpha > 0.01f) fillUnit(c, sh.flare, f.cx, f.cy, coreR, f.alpha255(coreAlpha))

        val sl = Fx.window(t, 0f, 0.5f)
        if (sl > 0.01f && sl < 0.99f) {
            val len = f.radius * 1.1f * sin(PIF * sl)
            stroke(f.radius * 0.015f, f.white(0.8f * (1f - sl)))
            c.drawLine(f.cx, f.cy, f.cx + f.dir * len, f.cy, p)
        }
        val local = Fx.window(t, 0.03f, 0.7f)
        if (local > 0.001f && local < 0.999f) {
            stroke(f.radius * 0.03f * (1f - local) + 1f, f.a(1f - local))
            c.drawCircle(f.cx, f.cy, f.radius * 1.15f * Fx.easeOut(local), p)
        }
        val trav = Fx.easeOut(Fx.window(t, 0f, 0.9f))
        for (i in 0 until f.count(56)) {
            val life = 1f - Fx.window(t, 0.4f + 0.3f * Fx.hash(i, 3), 1f)
            if (life <= 0f) continue
            val ang = Fx.inward(f.dir, (Fx.hash(i, 1) - 0.5f) * PIF * 1.15f)
            val speed = 0.35f + 0.85f * Fx.hash(i, 2)
            val dist = f.radius * speed * trav
            val back = dist - f.radius * 0.14f * speed * (1f - trav) - 2f
            val tail = if (back > 0f) back else 0f
            val size = 1f + Fx.hash(i, 4)
            val hx = Fx.px(f.cx, dist, ang)
            val hy = Fx.py(f.cy, dist, ang)
            stroke(f.radius * 0.011f * size, f.a(life * 0.8f))
            c.drawLine(Fx.px(f.cx, tail, ang), Fx.py(f.cy, tail, ang), hx, hy, p)
            fill(f.white(life)); c.drawCircle(hx, hy, f.radius * 0.006f * size, p)
        }
    }
}

/** 7. Soft aurora bands (gradient rings, no strokes or blur) with a few twinkling sparks. Very light. */
class AuroraWavePainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        val env = Fx.fade(t, 0.1f, 0.55f)
        fillUnit(c, sh.fade, f.cx, f.cy, f.radius * 0.35f, f.alpha255(0.55f * env))
        for (k in 0 until 3) {
            val local = Fx.window(t, k * 0.14f, k * 0.14f + 0.7f)
            if (local <= 0f || local >= 1f) continue
            val r = f.radius * 1.2f * Fx.easeOut(local)
            // band thickness grows with the ring, so one unit gradient serves every frame
            fillUnit(c, sh.ring, f.cx, f.cy, r * 1.15f, f.alpha255((1f - local) * (if (k == 1) 0.9f else 0.7f)))
        }
        val grow = Fx.easeOut(Fx.window(t, 0f, 0.8f))
        for (i in 0 until f.count(16)) {
            val ang = Fx.inward(f.dir, (Fx.hash(i, 1) - 0.5f) * 2.6f)
            val dist = f.radius * (0.2f + 0.95f * Fx.hash(i, 2)) * grow
            val twinkle = (sin((t * 3f + Fx.hash(i, 4)) * 2f * PIF) * 0.5f + 0.5f) * env
            fill(f.white(twinkle * 0.9f))
            c.drawCircle(Fx.px(f.cx, dist, ang), Fx.py(f.cy, dist, ang), f.radius * 0.008f * (1f + Fx.hash(i, 3)), p)
        }
    }
}

/**
 * 8. Water drop: a bead swells at the button, bursts into glassy ripples with bright crests and
 * glints, and throws ballistic splash droplets that fall with a little gravity.
 */
class WaterDropPainter : BasePainter() {
    override fun draw(c: Canvas, t: Float, f: Frame) {
        sh.ensure(f.rgb)
        // 1. bead
        if (t < 0.3f) {
            val beadIn = Fx.window(t, 0f, 0.16f)
            val beadOut = 1f - Fx.window(t, 0.16f, 0.3f)
            fillUnit(c, sh.bead, f.cx, f.cy, f.radius * (0.03f + 0.07f * Fx.easeOut(beadIn)) * beadOut, f.alpha255(1f))
        }
        // 2. ripples
        for (k in 0 until 3) {
            val start = 0.12f + k * 0.12f
            val local = Fx.window(t, start, start + 0.72f)
            if (local <= 0f || local >= 1f) continue
            val r = f.radius * 1.15f * Fx.easeOut(local)
            val damp = 1f - local
            if (!f.light) {
                fillUnit(c, sh.ringThin, f.cx, f.cy, r * 1.1f, f.alpha255(0.35f * damp))
                if (r > 4f) {
                    oval.set(f.cx - r, f.cy - r, f.cx + r, f.cy + r)
                    stroke(f.radius * 0.012f + 1f, f.white(0.8f * damp))
                    c.drawArc(oval, if (f.dir > 0f) -55f else 205f, 26f, false, p)
                }
            }
            stroke(f.radius * 0.006f + 1f, f.white(0.7f * damp)); c.drawCircle(f.cx, f.cy, r, p)
        }
        // 3. splash droplets (ballistic arcs)
        val tau = Fx.window(t, 0.12f, 1f)
        if (tau > 0f) {
            val e = Fx.easeOut(tau)
            for (i in 0 until f.count(14)) {
                val life = 1f - Fx.window(t, 0.55f + 0.3f * Fx.hash(i, 3), 1f)
                if (life <= 0f) continue
                val rel = (Fx.hash(i, 1) - 0.5f) * PIF * 1.1f
                val sp = 0.35f + 0.6f * Fx.hash(i, 2)
                val x = f.cx + f.dir * cos(rel) * sp * f.radius * e
                val y = f.cy + sin(rel) * sp * f.radius * e + 0.22f * f.radius * tau * tau
                val r = f.radius * 0.022f * (0.6f + Fx.hash(i, 4)) * (1f - 0.5f * tau)
                fillUnit(c, sh.bead, x, y, r, f.alpha255(life))
            }
        }
    }
}
