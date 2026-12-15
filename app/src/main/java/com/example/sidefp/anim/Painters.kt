package com.example.sidefp.anim

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** 1. Expanding neon rings with a chromatic red/blue split. */
object CyberPulsePainter : AnimationPainter {
    private val red = Color(0xFFFF2E63)
    private val blue = Color(0xFF2E7BFF)

    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val env = Fx.fade(t, 0.06f, 0.6f)
            val coreR = f.radius * 0.4f
            drawCircle(Brush.radialGradient(listOf(f.a(0.7f * env), Color.Transparent), f.center, coreR), coreR, f.center)
            val stroke = f.radius * 0.022f
            for (k in 0 until 4) {
                val local = Fx.window(t, k * 0.12f, k * 0.12f + 0.62f)
                if (local <= 0f || local >= 1f) continue
                val r = f.radius * 1.2f * Fx.easeOut(local)
                val alpha = (1f - local).pow(1.5f)
                val sw = stroke * (1.6f - local)
                if (!f.light) {
                    drawCircle(f.a(alpha * 0.22f), r, f.center, style = Stroke(sw * 5f))
                    val off = sw * 0.8f
                    drawCircle(red.copy(alpha = alpha * 0.55f * f.opacity), r + off, f.center, style = Stroke(sw * 0.7f))
                    drawCircle(blue.copy(alpha = alpha * 0.55f * f.opacity), r - off, f.center, style = Stroke(sw * 0.7f))
                }
                drawCircle(f.a(alpha), r, f.center, style = Stroke(sw))
            }
        }
    }
}

/** 2. Jagged electric arcs + particles that spiral in and converge into a flash. */
object PlasmaArcPainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val env = Fx.fade(t, 0.1f, 0.8f)
            val conv = Fx.easeIn(Fx.window(t, 0.05f, 0.85f))
            val w = f.radius * 0.012f
            val step = floor(t * 26f).toInt() // jitter refreshes ~26x/s for a crackling look
            for (i in 0 until f.count(7)) {
                val rel = (Fx.hash(i, 1) - 0.5f) * 2.4f + sin(t * 5f + i) * 0.35f
                val ang = Fx.inward(f.dir, rel)
                val orbit = f.radius * (0.55f + 0.45f * Fx.hash(i, 2)) * (1f - 0.9f * conv)
                val start = Fx.polar(f.center, orbit, ang)
                val nx = -sin(ang)
                val ny = cos(ang)
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    for (s in 1..10) {
                        val u = s / 10f
                        val amp = f.radius * 0.07f * sin(u * PIF) * (Fx.hash(i * 31 + s, step) * 2f - 1f)
                        lineTo(
                            start.x + (f.center.x - start.x) * u + nx * amp,
                            start.y + (f.center.y - start.y) * u + ny * amp
                        )
                    }
                }
                if (!f.light) {
                    drawPath(path, f.a(0.28f * env), style = Stroke(w * 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                drawPath(path, f.a(0.9f * env), style = Stroke(w * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, f.white(0.9f * env), style = Stroke(w * 0.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (i in 0 until f.count(30)) {
                val spin = if (i % 2 == 0) 2.2f else -2.2f
                val ang = Fx.inward(f.dir, (Fx.hash(i, 5) - 0.5f) * 3f + t * spin)
                val rr = f.radius * (0.25f + 0.75f * Fx.hash(i, 6)) * (1f - conv)
                drawCircle(f.a(env), f.radius * 0.011f * (1f + Fx.hash(i, 7)), Fx.polar(f.center, rr, ang))
            }
            val flash = sin(PIF * Fx.window(t, 0.75f, 1f))
            if (flash > 0.01f) {
                val r = f.radius * 0.5f * flash
                drawCircle(
                    Brush.radialGradient(listOf(f.white(0.9f * flash), f.a(0.5f * flash), Color.Transparent), f.center, r),
                    r, f.center
                )
            }
        }
    }
}

/** 3. Concentric damped ripples with specular glints and a soft watery body. */
object LiquidRipplePainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val bodyR = f.radius * 1.1f * Fx.easeOut(Fx.window(t, 0f, 0.8f))
            if (bodyR > 1f) {
                drawCircle(
                    Brush.radialGradient(listOf(Color.Transparent, f.a(0.16f * (1f - t))), f.center, bodyR),
                    bodyR, f.center
                )
            }
            for (k in 0 until min(5, f.count(5))) {
                val local = Fx.window(t, k * 0.09f, k * 0.09f + 0.75f)
                if (local <= 0f || local >= 1f) continue
                val r = f.radius * 1.15f * Fx.easeOut(local)
                val damp = 1f - local
                val wobble = sin(local * PIF * 5f - k) * damp
                val sw = (f.radius * 0.03f * (1f + 0.6f * wobble)).coerceAtLeast(1.5f)
                val alpha = damp * 0.85f
                drawCircle(f.a(alpha * 0.2f), r, f.center, style = Stroke(sw * 3.5f))
                drawCircle(f.a(alpha), r, f.center, style = Stroke(sw))
                if (!f.light && r > 4f) {
                    drawArc(
                        color = f.white(alpha * 0.9f),
                        startAngle = if (f.dir > 0f) -60f else 210f,
                        sweepAngle = 30f,
                        useCenter = false,
                        topLeft = Offset(f.center.x - r, f.center.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(sw * 0.7f, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

/** 4. Rotating tick rings that decelerate and lock into alignment, then a hexagon seals. */
object HexOrbitPainter : AnimationPainter {
    private val radii = floatArrayOf(0.45f, 0.7f, 0.95f)
    private val ticks = intArrayOf(36, 24, 16)

    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val env = Fx.fade(t, 0.1f, 0.82f)
            val lock = Fx.easeOut(Fx.window(t, 0f, 0.7f))
            for (k in 0 until 3) {
                val r = f.radius * radii[k] * (0.88f + 0.12f * lock)
                val rot = (1f - lock) * 2f * PIF * (k + 1) * (if (k % 2 == 0) 1f else -1f)
                val n = if (f.light) ticks[k] / 2 else ticks[k]
                drawCircle(f.a(0.2f * env), r, f.center, style = Stroke(f.radius * 0.006f + 1f))
                for (i in 0 until n) {
                    val a = rot + i * 2f * PIF / n
                    val major = i % (n / 8).coerceAtLeast(1) == 0
                    val len = f.radius * (if (major) 0.09f else 0.05f)
                    drawLine(
                        f.a((0.4f + 0.6f * lock) * env),
                        Fx.polar(f.center, r, a), Fx.polar(f.center, r + len, a),
                        strokeWidth = f.radius * (if (major) 0.014f else 0.008f),
                        cap = StrokeCap.Round
                    )
                }
            }
            val settle = Fx.window(t, 0.65f, 1f)
            val hr = f.radius * 0.38f * (1f + 0.15f * sin(PIF * settle))
            val hex = Path().apply {
                for (i in 0..5) {
                    val p = Fx.polar(f.center, hr, PIF / 6f + i * PIF / 3f)
                    if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            }
            drawPath(hex, f.a(env * (0.3f + 0.7f * lock)), style = Stroke(f.radius * 0.012f, join = StrokeJoin.Round))
            drawCircle(f.a(env * lock), f.radius * 0.025f, f.center)
        }
    }
}

/** 5. Biometric scan beam sweeping a tick-marked grid, ending with a success frame. */
object LaserSweepPainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val env = Fx.fade(t, 0.08f, 0.85f)
            val w = f.radius * 0.95f
            val h = f.radius * 0.75f
            val cy = f.center.y
            val x0 = f.center.x
            val x1 = x0 + f.dir * w
            val left = min(x0, x1)
            val beamY = cy + h * sin(Fx.window(t, 0.05f, 0.85f) * 3f * PIF)

            for (i in 1..6) {
                val x = x0 + f.dir * w * i / 6f
                drawLine(f.a(0.1f * env), Offset(x, cy - h), Offset(x, cy + h), strokeWidth = 1.2f)
            }
            val tc = if (f.light) 8 else 16
            for (j in -tc..tc) {
                val y = cy + h * j / tc
                val major = j % 4 == 0
                val passed = abs(y - beamY) < h * 0.12f
                drawLine(
                    f.a((if (passed) 0.95f else 0.35f) * env),
                    Offset(x0, y), Offset(x0 + f.dir * w * (if (major) 0.16f else 0.08f), y),
                    strokeWidth = if (major) 2.5f else 1.5f
                )
            }
            drawRect(f.a(0.18f * env), Offset(left, cy - h), Size(w, 2f * h), style = Stroke(1.5f))

            val band = f.radius * 0.13f
            if (!f.light) {
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, f.a(0.4f * env), Color.Transparent), beamY - band, beamY + band),
                    Offset(left, beamY - band), Size(w, band * 2f)
                )
            }
            drawLine(f.a(0.9f * env), Offset(x0, beamY), Offset(x1, beamY), strokeWidth = f.radius * 0.014f + 1f, cap = StrokeCap.Round)
            drawLine(f.white(0.95f * env), Offset(x0, beamY), Offset(x1, beamY), strokeWidth = f.radius * 0.005f + 1f, cap = StrokeCap.Round)

            val ok = Fx.window(t, 0.85f, 1f)
            if (ok > 0f) {
                drawRect(f.a(0.7f * sin(PIF * ok)), Offset(left, cy - h), Size(w, 2f * h), style = Stroke(3f))
            }
        }
    }
}

/** 6. Flare + shockwave + streaking particles. */
object SupernovaPainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val coreAlpha = (1f - t * 1.3f).coerceAtLeast(0f)
            val coreR = f.radius * (0.25f + 0.55f * Fx.easeOut(Fx.window(t, 0f, 0.4f)))
            if (coreAlpha > 0.01f) {
                drawCircle(
                    Brush.radialGradient(listOf(f.white(coreAlpha), f.a(coreAlpha * 0.55f), Color.Transparent), f.center, coreR),
                    coreR, f.center
                )
            }
            val sl = Fx.window(t, 0f, 0.5f)
            if (sl > 0.01f && sl < 0.99f) {
                val len = f.radius * 1.1f * sin(PIF * sl)
                drawLine(
                    f.white(0.8f * (1f - sl)), f.center, Offset(f.center.x + f.dir * len, f.center.y),
                    strokeWidth = f.radius * 0.015f, cap = StrokeCap.Round
                )
            }
            val local = Fx.window(t, 0.03f, 0.7f)
            if (local > 0.001f && local < 0.999f) {
                drawCircle(
                    f.a(1f - local), f.radius * 1.15f * Fx.easeOut(local), f.center,
                    style = Stroke(f.radius * 0.03f * (1f - local) + 1f)
                )
            }
            val trav = Fx.easeOut(Fx.window(t, 0f, 0.9f))
            for (i in 0 until f.count(56)) {
                val life = 1f - Fx.window(t, 0.4f + 0.3f * Fx.hash(i, 3), 1f)
                if (life <= 0f) continue
                val ang = Fx.inward(f.dir, (Fx.hash(i, 1) - 0.5f) * PIF * 1.15f)
                val speed = 0.35f + 0.85f * Fx.hash(i, 2)
                val dist = f.radius * speed * trav
                val head = Fx.polar(f.center, dist, ang)
                val tail = Fx.polar(f.center, max(0f, dist - f.radius * 0.14f * speed * (1f - trav) - 2f), ang)
                val size = 1f + Fx.hash(i, 4)
                drawLine(f.a(life * 0.8f), tail, head, strokeWidth = f.radius * 0.011f * size, cap = StrokeCap.Round)
                drawCircle(f.white(life), f.radius * 0.006f * size, head)
            }
        }
    }
}

/** 7. Soft aurora bands (gradient rings, no strokes or blur) with a few twinkling sparks. Very light. */
object AuroraWavePainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            val env = Fx.fade(t, 0.1f, 0.55f)
            val glowR = f.radius * 0.35f
            drawCircle(
                Brush.radialGradient(listOf(f.a(0.55f * env), f.a(0f)), f.center, glowR),
                glowR, f.center
            )
            for (k in 0 until 3) {
                val local = Fx.window(t, k * 0.14f, k * 0.14f + 0.7f)
                if (local <= 0f || local >= 1f) continue
                val r = f.radius * 1.2f * Fx.easeOut(local)
                val band = f.radius * 0.28f
                val outer = r + band * 0.5f
                val s1 = ((r - band) / outer).coerceIn(0f, 0.98f)
                val s2 = (r / outer).coerceIn(s1, 0.99f)
                val peak = f.a((1f - local) * (if (k == 1) 0.9f else 0.7f))
                drawCircle(
                    Brush.radialGradient(
                        0f to f.a(0f), s1 to f.a(0f), s2 to peak, 1f to f.a(0f),
                        center = f.center, radius = outer
                    ),
                    outer, f.center
                )
            }
            for (i in 0 until f.count(16)) {
                val ang = Fx.inward(f.dir, (Fx.hash(i, 1) - 0.5f) * 2.6f)
                val dist = f.radius * (0.2f + 0.95f * Fx.hash(i, 2)) * Fx.easeOut(Fx.window(t, 0f, 0.8f))
                val twinkle = (sin((t * 3f + Fx.hash(i, 4)) * 2f * PIF) * 0.5f + 0.5f) * env
                drawCircle(f.white(twinkle * 0.9f), f.radius * 0.008f * (1f + Fx.hash(i, 3)), Fx.polar(f.center, dist, ang))
            }
        }
    }
}

/**
 * 8. Water drop: a bead swells at the button, bursts into glassy ripples with bright crests and
 * glints, and throws ballistic splash droplets that fall with a little gravity.
 */
object WaterDropPainter : AnimationPainter {
    override fun draw(scope: DrawScope, t: Float, f: Frame) {
        with(scope) {
            // 1. bead
            val beadIn = Fx.window(t, 0f, 0.16f)
            val beadOut = 1f - Fx.window(t, 0.16f, 0.3f)
            val br = f.radius * (0.03f + 0.07f * Fx.easeOut(beadIn)) * beadOut
            if (t < 0.3f && br > 1f) {
                drawCircle(
                    Brush.radialGradient(listOf(f.white(0.95f), f.a(0.6f), f.a(0.15f)), f.center, br),
                    br, f.center
                )
            }
            // 2. ripples
            for (k in 0 until 3) {
                val start = 0.12f + k * 0.12f
                val local = Fx.window(t, start, start + 0.72f)
                if (local <= 0f || local >= 1f) continue
                val r = f.radius * 1.15f * Fx.easeOut(local)
                val damp = 1f - local
                if (!f.light) {
                    val band = f.radius * 0.16f
                    val outer = r + band * 0.5f
                    val s1 = ((r - band) / outer).coerceIn(0f, 0.98f)
                    val s2 = (r / outer).coerceIn(s1, 0.99f)
                    drawCircle(
                        Brush.radialGradient(
                            0f to f.a(0f), s1 to f.a(0f), s2 to f.a(0.35f * damp), 1f to f.a(0f),
                            center = f.center, radius = outer
                        ),
                        outer, f.center
                    )
                    if (r > 4f) {
                        drawArc(
                            color = f.white(0.8f * damp),
                            startAngle = if (f.dir > 0f) -55f else 205f,
                            sweepAngle = 26f,
                            useCenter = false,
                            topLeft = Offset(f.center.x - r, f.center.y - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(f.radius * 0.012f + 1f, cap = StrokeCap.Round)
                        )
                    }
                }
                drawCircle(f.white(0.7f * damp), r, f.center, style = Stroke(f.radius * 0.006f + 1f))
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
                    val pos = Offset(
                        f.center.x + f.dir * cos(rel) * sp * f.radius * e,
                        f.center.y + sin(rel) * sp * f.radius * e + 0.22f * f.radius * tau * tau
                    )
                    val r = f.radius * 0.022f * (0.6f + Fx.hash(i, 4)) * (1f - 0.5f * tau)
                    drawCircle(
                        Brush.radialGradient(listOf(f.white(0.95f * life), f.a(0.6f * life), f.a(0.1f * life)), pos, r),
                        r, pos
                    )
                }
            }
        }
    }
}
