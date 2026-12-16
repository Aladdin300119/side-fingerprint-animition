package com.example.sidefp.anim

import android.graphics.Bitmap
import android.graphics.Canvas

/**
 * A freshly (re)started process runs every painter in the slow interpreter on its first frames.
 * Drawing each style a few times into a tiny software bitmap, on a background thread right after
 * the service starts, loads the classes and warms the code paths BEFORE the first real wake/unlock.
 * Uses its own painter instances, so it never touches a painter that is on screen.
 */
object PainterWarmUp {
    @Volatile private var done = false

    fun run() {
        if (done) return
        done = true
        runCatching {
            val w = 120
            val h = 240
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val frame = Frame()
            frame.radius = 90f
            frame.cy = h / 2f
            for (light in booleanArrayOf(true, false)) {
                frame.light = light
                for (left in booleanArrayOf(true, false)) {
                    frame.cx = if (left) 0f else w.toFloat()
                    frame.dir = if (left) 1f else -1f
                    for (style in AnimStyle.entries) {
                        val painter = style.newPainter()
                        for (t in floatArrayOf(0.12f, 0.35f, 0.6f, 0.88f)) painter.draw(canvas, t, frame)
                    }
                }
            }
            bmp.recycle()
        }
    }
}
