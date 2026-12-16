package com.example.sidefp.anim

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Chooses WHERE an overlay run is rasterized, per run:
 *  - GPU (hardware window) when it is known to be warm: the app UI is visible, a recent GPU run
 *    started fast, or an off-screen warm-up succeeded. Cheapest per frame, best at 90/120 Hz.
 *  - CPU (software window) otherwise. A background process loses its GPU context when Android trims
 *    it; rebuilding it on the first frame cost seconds on a real device, while a small translucent
 *    window rasterizes on the CPU immediately.
 * While the screen is off the GPU is warmed in the background (API 29+), so the next wake can use it.
 */
object RenderPolicy {
    /** Set by MainActivity: with the UI on screen the GPU context is alive. */
    @Volatile var uiVisible = false

    @Volatile private var gpuWarmUntil = 0L
    private val warming = AtomicBoolean(false)
    private const val WARM_MS = 120_000L
    private const val PREFS = "render_policy"
    private const val KEY_RUNNING = "gpu_warmup_running"
    private const val KEY_DISABLED = "gpu_warmup_disabled"

    fun useHardware(): Boolean = uiVisible || SystemClock.elapsedRealtime() < gpuWarmUntil

    /** A hardware run ended: remember whether the GPU really was warm (fast first frame). */
    fun onRunFinished(hardware: Boolean, firstDrawMs: Float) {
        if (!hardware) return
        gpuWarmUntil = if (firstDrawMs <= 300f) SystemClock.elapsedRealtime() + WARM_MS else 0L
    }

    /** Android trims a background process: its GPU context is gone. */
    fun onTrim(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) gpuWarmUntil = 0L
    }

    /** Blocking; call off the main thread. No-op when the GPU is already warm. */
    fun warmGpuIfCold(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || useHardware()) return
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // If a previous warm-up died natively (flag never cleared), never try it again on this device.
        if (prefs.getBoolean(KEY_DISABLED, false)) return
        if (prefs.getBoolean(KEY_RUNNING, false)) {
            prefs.edit().putBoolean(KEY_DISABLED, true).putBoolean(KEY_RUNNING, false).commit()
            return
        }
        if (!warming.compareAndSet(false, true)) return
        try {
            prefs.edit().putBoolean(KEY_RUNNING, true).commit()
            if (GpuWarmUp.run()) gpuWarmUntil = SystemClock.elapsedRealtime() + WARM_MS
        } finally {
            prefs.edit().putBoolean(KEY_RUNNING, false).commit()
            warming.set(false)
        }
    }
}

/** Renders every painter once into an off-screen GPU surface so the GPU context and shaders are ready. */
@RequiresApi(Build.VERSION_CODES.Q)
internal object GpuWarmUp {
    fun run(): Boolean {
        var reader: ImageReader? = null
        var node: RenderNode? = null
        var renderer: HardwareRenderer? = null
        return try {
            val w = 128
            val h = 256
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            node = RenderNode("fpfx-warm")
            node.setPosition(0, 0, w, h)
            val canvas = node.beginRecording()
            val frame = Frame()
            frame.radius = 96f
            frame.cx = w.toFloat()
            frame.cy = h / 2f
            frame.dir = -1f
            for (light in booleanArrayOf(true, false)) {
                frame.light = light
                for (style in AnimStyle.entries) {
                    val painter = style.newPainter()
                    for (t in floatArrayOf(0.2f, 0.55f, 0.85f)) painter.draw(canvas, t, frame)
                }
            }
            node.endRecording()
            renderer = HardwareRenderer()
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().syncAndDraw()
            // wait (max ~3 s) until the GPU has actually produced the frame
            var produced = false
            var tries = 0
            while (!produced && tries < 30) {
                val image = reader.acquireLatestImage()
                if (image != null) { image.close(); produced = true } else { Thread.sleep(100); tries++ }
            }
            produced
        } catch (e: Throwable) {
            false
        } finally {
            runCatching { renderer?.destroy() }
            runCatching { node?.discardDisplayList() }
            runCatching { reader?.close() }
        }
    }
}
