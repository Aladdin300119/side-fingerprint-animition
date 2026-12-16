package com.example.sidefp.anim

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.sidefp.data.EdgeSide

/**
 * A freshly (re)started process runs every painter in the slow interpreter on its first frames.
 * Drawing each style a few times into a tiny off-screen bitmap, on a background thread right
 * after the service starts, loads the classes and warms the code paths BEFORE the first real
 * wake/unlock, so that first effect is not the slow one.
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
            val canvas = Canvas(android.graphics.Canvas(bmp))
            val scope = CanvasDrawScope()
            val density = Density(2.5f)
            for (light in booleanArrayOf(true, false)) {
                for (side in EdgeSide.entries) {
                    val left = side == EdgeSide.LEFT
                    val frame = Frame(
                        Offset(if (left) 0f else w.toFloat(), h / 2f), if (left) 1f else -1f,
                        90f, Color.Cyan, 1f, light
                    )
                    for (style in AnimStyle.entries) {
                        for (t in floatArrayOf(0.12f, 0.35f, 0.6f, 0.88f)) {
                            scope.draw(density, LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
                                Fx.draw(this, style, t, frame, 0f, 1f)
                                Fx.draw(this, style, t, frame, 30f, 0.8f) // loads the transform path too
                            }
                        }
                    }
                }
            }
            bmp.recycle()
        }
    }
}
