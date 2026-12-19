package com.example.sidefp.anim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import com.example.sidefp.data.EdgeSide
import java.util.Locale

/**
 * Window root. The animated child sits inside a plain FrameLayout because a window's ROOT view does
 * not get its own rotation/scale applied in the software path; a child always does, on both paths.
 */
class OverlayRoot(context: Context) : FrameLayout(context) {
    private val anim = OverlayAnimationView(context)

    init {
        addView(anim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Called once when a run ends, with a one-line frame report (shown as "Last event"). */
    var onStats: ((String) -> Unit)?
        get() = anim.onStats
        set(value) { anim.onStats = value }

    var onFirstFrameDrawn: (() -> Unit)?
        get() = anim.onFirstFrameDrawn
        set(value) { anim.onFirstFrameDrawn = value }

    val firstDrawMs: Float get() = anim.firstDrawMs
    /** 0..1, advances only while frames are really being drawn. */
    val progress: Float get() = anim.progressNow
    /** Frames drawn so far in this run: 0 means the window is not being drawn (hidden / not shown yet). */
    val framesDrawn: Int get() = anim.framesDrawn

    fun configure(
        style: AnimStyle, colorArgb: Int, radiusPx: Float, opacity: Float,
        light: Boolean, capFps30: Boolean, aimDeg: Float, spread: Float, side: EdgeSide,
        durationMs: Int, hardware: Boolean, onFinished: () -> Unit
    ) = anim.configure(style, colorArgb, radiusPx, opacity, light, capFps30, aimDeg, spread, side, durationMs, hardware, onFinished)

    /** Replays the current run from the start inside the SAME window. False if the run already ended. */
    fun restart(): Boolean = anim.restart()

    /** Milliseconds since the last drawn frame (or since this run started, if none was drawn yet). */
    fun idleMs(): Long = anim.idleMs()

    /** True only while frames flow normally: at least 3 drawn, and no recent gap. */
    fun isHealthy(): Boolean = anim.isHealthy()

    /** Builds the painter and its shaders ahead of time (call while idle, never during an event). */
    fun prewarm(style: AnimStyle, colorArgb: Int) = anim.prewarm(style, colorArgb)

    fun cancel() = anim.cancel()
}

/**
 * Draws one run of a painter straight onto the view's Canvas: no Compose, no per-frame allocation.
 *  - Aim and spread are View transforms (rotation / scaleY around the edge anchor): the GPU applies
 *    them on a hardware window, a cheap canvas matrix on a software one.
 *  - Progress advances by the frame delta (capped at ~34 ms) so a stalled frame never makes the
 *    animation skip ahead; 3 slow frames in a row switch to the light variant (for 90 s).
 *  - The UI thread gets display priority while the overlay is attached.
 */
class OverlayAnimationView(context: Context) : View(context) {
    private val frame = Frame()
    private var painter: AnimationPainter? = null
    private var painterStyle: AnimStyle? = null

    private var capFps30 = false
    private var aimDeg = 0f
    private var spread = 1f
    private var side = EdgeSide.RIGHT
    private var durationMs = 1000
    private var hardware = false
    private var onFinished: (() -> Unit)? = null

    var onStats: ((String) -> Unit)? = null
    /** One-shot callback fired after the first frame has actually been rendered. */
    var onFirstFrameDrawn: (() -> Unit)? = null
    var firstDrawMs = 0f
        private set
    val progressNow: Float get() = progress
    val framesDrawn: Int get() = frames

    private var progress = 0f
    private var lastNanos = 0L
    private var lastDtMs = 0f
    private var createdNanos = 0L
    private var frames = 0
    private var sumDt = 0f
    private var maxDt = 0f
    private var slowStreak = 0
    private var adapted = false
    private var done = false
    private var savedPriority = Process.THREAD_PRIORITY_DEFAULT

    /**
     * The ONLY thing that schedules the next frame, in both fps modes, so it can always be cancelled
     * (removeCallbacks) and a stale callback can never keep or revive a removed window.
     * With the 30 fps cap it waits on the display's own vsync ticks until >= 29 ms have passed
     * (every 2nd frame at 60 Hz, 3rd at 90, 4th at 120).
     */
    private val tick = object : Runnable {
        override fun run() {
            if (done) return
            if (capFps30 && System.nanoTime() - lastNanos < 29_000_000L) postOnAnimation(this) else invalidate()
        }
    }

    fun configure(
        style: AnimStyle, colorArgb: Int, radiusPx: Float, opacity: Float,
        light: Boolean, capFps30: Boolean, aimDeg: Float, spread: Float, side: EdgeSide,
        durationMs: Int, hardware: Boolean, onFinished: () -> Unit
    ) {
        // Reuse the painter (and its already-built shaders) when the style did not change.
        if (painter == null || painterStyle != style) {
            painter = style.newPainter()
            painterStyle = style
        }
        frame.rgb = colorArgb and 0xFFFFFF
        frame.radius = radiusPx
        frame.opacity = opacity
        frame.light = light || SystemClock.elapsedRealtime() < preferLightUntil
        this.capFps30 = capFps30
        this.aimDeg = aimDeg
        this.spread = spread
        this.side = side
        this.durationMs = durationMs.coerceAtLeast(200)
        this.hardware = hardware
        this.onFinished = onFinished
        resetRun()
        applyGeometry()
    }

    private fun resetRun() {
        // Start slightly into the timeline: t = 0 is fully transparent in most styles, so the very
        // first frame would be blank. START_T makes the first drawn frame already visible.
        progress = START_T; lastNanos = 0L; lastDtMs = 0f; frames = 0; sumDt = 0f; maxDt = 0f; slowStreak = 0
        adapted = false; done = false; firstDrawMs = 0f
        createdNanos = System.nanoTime()
    }

    /** Replays from t = 0 in the same window; callbacks stay attached. Returns false if the run is over. */
    fun restart(): Boolean {
        if (done || painter == null) return false
        removeCallbacks(tick)
        resetRun()
        invalidate()
        return true
    }

    /** Pre-builds painter + shaders by drawing one tiny frame off-screen. Idle-time only. */
    fun prewarm(style: AnimStyle, colorArgb: Int) {
        if (painter != null && painterStyle == style && frame.rgb == (colorArgb and 0xFFFFFF)) return
        val p = style.newPainter()
        painter = p
        painterStyle = style
        frame.rgb = colorArgb and 0xFFFFFF
        frame.radius = 24f
        frame.cx = 0f
        frame.cy = 24f
        frame.dir = 1f
        frame.light = false
        frame.opacity = 1f
        runCatching {
            val bmp = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888)
            p.draw(Canvas(bmp), 0.5f, frame) // builds the unit shaders for this color
            bmp.recycle()
        }
    }

    /** Milliseconds since the last drawn frame (or since this run started, if none was drawn yet). */
    fun idleMs(): Long {
        val ref = if (frames == 0) createdNanos else lastNanos
        return (System.nanoTime() - ref) / 1_000_000L
    }

    /** True only while frames flow normally: not finished, >= 3 frames drawn, no recent gap. */
    fun isHealthy(): Boolean = !done && frames >= 3 && idleMs() < 120L && lastDtMs < 80f

    /** Stops drawing and drops the callbacks (used when the window is removed early). */
    fun cancel() {
        removeCallbacks(tick)
        done = true
        onFinished = null
        onStats = null
        onFirstFrameDrawn = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyGeometry()
    }

    /** Everything that depends only on size/side/aim is computed here, once, not per frame. */
    private fun applyGeometry() {
        if (width == 0 || height == 0) return
        val left = side == EdgeSide.LEFT
        frame.cx = if (left) 0f else width.toFloat()
        frame.cy = height / 2f
        frame.dir = if (left) 1f else -1f
        pivotX = frame.cx
        pivotY = frame.cy
        rotation = aimDeg * frame.dir
        scaleY = spread
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        runCatching {
            savedPriority = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        runCatching { Process.setThreadPriority(savedPriority) }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val painter = painter
        if (done || painter == null) return
        val now = System.nanoTime()
        var dtMs = 0f
        if (frames == 0) firstDrawMs = (now - createdNanos) / 1_000_000f
        if (lastNanos != 0L) {
            dtMs = (now - lastNanos) / 1_000_000f
            lastDtMs = dtMs
            sumDt += dtMs
            if (dtMs > maxDt) maxDt = dtMs
            val expected = if (capFps30) 33.3f else 1000f / (display?.refreshRate ?: 60f)
            slowStreak = if (dtMs > expected * 1.7f) slowStreak + 1 else 0
            if (!frame.light && slowStreak >= 3) {
                frame.light = true
                adapted = true
                preferLightUntil = SystemClock.elapsedRealtime() + 90_000L
            }
        }
        lastNanos = now
        frames++
        progress = (progress + minOf(dtMs, 34f) / durationMs).coerceAtMost(1f)
        val t = progress

        painter.draw(canvas, t, frame)
        if (frames == 1) {
            val firstFrame = onFirstFrameDrawn
            onFirstFrameDrawn = null
            firstFrame?.invoke()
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
                "%d frames, avg %.1f ms, worst %.0f ms, first draw %.0f ms, %s%s".format(
                    Locale.US, frames, avg, maxDt, firstDrawMs,
                    if (hardware) "gpu" else "cpu", if (adapted) ", auto-light" else ""
                )
            )
            post { cb?.invoke() }
        } else {
            postOnAnimation(tick)
        }
    }

    private companion object {
        const val START_T = 0.05f

        /** After a slow run, the next runs start in light mode until this time (elapsedRealtime). */
        @Volatile var preferLightUntil = 0L
    }
}
