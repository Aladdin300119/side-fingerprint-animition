package com.example.sidefp.anim

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.sidefp.data.EdgeSide
import java.util.Locale

/**
 * Plain Android View that renders the SAME painters as the Compose preview, without any Compose
 * composition, and WITHOUT hardware acceleration: the overlay window is software-rendered. In a
 * background process Android tears down the GPU (EGL) context, and the first hardware frame then
 * has to rebuild it and reload shader programs, which measured at 3-4 SECONDS on a real device.
 * A small translucent window is cheap to rasterize on the CPU, so the first frame appears at once.
 * Built to stay visible on a slow or throttled (background) process:
 *  - progress advances by the frame delta, capped at ~34 ms, so a stalled frame never makes the
 *    animation skip ahead and finish unseen; a slow device just plays it a bit longer;
 *  - if 3 frames in a row are slow, the effect switches to the light variant for the rest of the
 *    run (and for the next 90 s), so it degrades gracefully instead of failing;
 *  - the UI thread gets display priority while the overlay is attached.
 */
class OverlayAnimationView(context: Context) : View(context) {
    private val drawScope = CanvasDrawScope()
    private val density = Density(context.resources.displayMetrics.density)

    private var style = AnimStyle.CYBER_PULSE
    private var color = Color.Cyan
    private var radiusPx = 0f
    private var opacity = 1f
    private var light = false
    private var capFps30 = false
    private var aimDeg = 0f
    private var spread = 1f
    private var side = EdgeSide.RIGHT
    private var durationMs = 1000
    private var onFinished: (() -> Unit)? = null

    /** Called once when the run ends, with a one-line frame report (shown as "Last event"). */
    var onStats: ((String) -> Unit)? = null

    private var progress = 0f
    private var lastNanos = 0L
    private var frames = 0
    private var sumDt = 0f
    private var maxDt = 0f
    private var slowStreak = 0
    private var effLight = false
    private var adapted = false
    private var done = false
    private var createdNanos = 0L
    private var firstDrawMs = 0f
    private var savedPriority = Process.THREAD_PRIORITY_DEFAULT

    /**
     * 30 fps cap done on the display's own vsync ticks: wait until >= 29 ms have passed since the
     * last frame, then draw on the very next vsync. (postInvalidateDelayed(33) lands between two
     * vsyncs and really gave ~22 fps.) Gives exactly every 2nd frame at 60 Hz, 3rd at 90, 4th at 120.
     */
    private val pacer = object : Runnable {
        override fun run() {
            if (done) return
            if (System.nanoTime() - lastNanos >= 29_000_000L) invalidate() else postOnAnimation(this)
        }
    }

    fun configure(
        style: AnimStyle, color: Color, radiusPx: Float, opacity: Float,
        light: Boolean, capFps30: Boolean, aimDeg: Float, spread: Float, side: EdgeSide,
        durationMs: Int, onFinished: () -> Unit
    ) {
        this.style = style
        this.color = color
        this.radiusPx = radiusPx
        this.opacity = opacity
        this.light = light
        this.capFps30 = capFps30
        this.aimDeg = aimDeg
        this.spread = spread
        this.side = side
        this.durationMs = durationMs.coerceAtLeast(200)
        this.onFinished = onFinished
        progress = 0f; lastNanos = 0L; frames = 0; sumDt = 0f; maxDt = 0f; slowStreak = 0
        adapted = false; done = false
        createdNanos = System.nanoTime(); firstDrawMs = 0f
        effLight = light || SystemClock.elapsedRealtime() < preferLightUntil
    }

    /** Stops drawing and drops the callbacks (used when the window is removed early). */
    fun cancel() {
        removeCallbacks(pacer)
        done = true
        onFinished = null
        onStats = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        runCatching {
            savedPriority = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(pacer)
        runCatching { Process.setThreadPriority(savedPriority) }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (done) return
        val now = System.nanoTime()
        var dtMs = 0f
        if (frames == 0) firstDrawMs = (now - createdNanos) / 1_000_000f
        if (lastNanos != 0L) {
            dtMs = (now - lastNanos) / 1_000_000f
            sumDt += dtMs
            if (dtMs > maxDt) maxDt = dtMs
            val expected = if (capFps30) 33.3f else 1000f / (display?.refreshRate ?: 60f)
            slowStreak = if (dtMs > expected * 1.7f) slowStreak + 1 else 0
            if (!effLight && slowStreak >= 3) {
                effLight = true
                adapted = true
                preferLightUntil = SystemClock.elapsedRealtime() + 90_000L
            }
        }
        lastNanos = now
        frames++
        progress = (progress + minOf(dtMs, 34f) / durationMs).coerceAtMost(1f)
        val t = progress

        val w = width.toFloat()
        val h = height.toFloat()
        val left = side == EdgeSide.LEFT
        val frame = Frame(
            center = Offset(if (left) 0f else w, h * 0.5f),
            dir = if (left) 1f else -1f,
            radius = radiusPx, color = color, opacity = opacity, light = effLight
        )
        drawScope.draw(density, LayoutDirection.Ltr, Canvas(canvas), Size(w, h)) {
            Fx.draw(this, style, t, frame, aimDeg, spread)
        }

        if (t >= 1f) {
            done = true
            val cb = onFinished
            val stats = onStats
            onFinished = null
            onStats = null
            val n = frames - 1
            val avg = if (n > 0) sumDt / n else 0f
            stats?.invoke(
                "%d frames, avg %.1f ms, worst %.0f ms, first draw %.0f ms%s".format(
                    Locale.US, frames, avg, maxDt, firstDrawMs, if (adapted) ", auto-light" else ""
                )
            )
            post { cb?.invoke() }
        } else if (capFps30) {
            postOnAnimation(pacer) // real 30 fps cap, aligned to vsync
        } else {
            postInvalidateOnAnimation() // display refresh rate (60/90/120 Hz)
        }
    }

    private companion object {
        /** After a slow run, the next runs start in light mode until this time (elapsedRealtime). */
        @Volatile var preferLightUntil = 0L
    }
}
