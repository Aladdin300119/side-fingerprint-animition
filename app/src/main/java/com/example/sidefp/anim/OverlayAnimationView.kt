package com.example.sidefp.anim

import android.content.Context
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.sidefp.data.EdgeSide

/**
 * Plain Android View that renders the SAME painters as the Compose preview, but without any
 * Compose composition / Recomposer / lifecycle owners. That removes the cold-start cost and the
 * frame drops caused by composing inside a freshly created overlay window: the first frame is
 * drawn as soon as the window is attached, and each frame is driven by the Choreographer.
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

    private var startNanos = 0L
    private var done = false

    fun configure(
        style: AnimStyle, color: Color, radiusPx: Float, opacity: Float,
        light: Boolean, capFps30: Boolean, aimDeg: Float, spread: Float, side: EdgeSide, durationMs: Int, onFinished: () -> Unit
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
        startNanos = 0L
        done = false
    }

    /** Stops drawing and drops the callback (used when the window is removed early). */
    fun cancel() {
        done = true
        onFinished = null
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (done) return
        val now = System.nanoTime()
        if (startNanos == 0L) startNanos = now // t = 0 exactly at the first drawn frame
        val t = ((now - startNanos) / 1_000_000f / durationMs).coerceIn(0f, 1f)

        val w = width.toFloat()
        val h = height.toFloat()
        val left = side == EdgeSide.LEFT
        val frame = Frame(
            center = Offset(if (left) 0f else w, h * 0.5f),
            dir = if (left) 1f else -1f,
            radius = radiusPx, color = color, opacity = opacity, light = light
        )
        drawScope.draw(density, LayoutDirection.Ltr, Canvas(canvas), Size(w, h)) {
            Fx.draw(this, style, t, frame, aimDeg, spread)
        }

        if (t >= 1f) {
            done = true
            val cb = onFinished
            onFinished = null
            post { cb?.invoke() }
        } else if (capFps30) {
            postInvalidateDelayed(33L) // ~30 fps cap
        } else {
            postInvalidateOnAnimation() // display refresh rate (60/90/120 Hz)
        }
    }
}
