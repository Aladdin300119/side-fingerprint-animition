package com.example.sidefp.anim

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.example.sidefp.data.EdgeSide
import kotlinx.coroutines.delay

/**
 * Drives animation progress 0..1 from the display's Choreographer (so it follows 60/90/120 Hz
 * automatically). With capFps30 redraws are throttled to ~30 fps. Progress is exposed as
 * State and only read inside the draw phase, so no recomposition happens per frame.
 */
@Composable
fun rememberAnimationProgress(
    playKey: Any,
    durationMs: Int,
    loop: Boolean,
    capFps30: Boolean,
    onFinished: () -> Unit = {}
): State<Float> {
    val progress: MutableFloatState = remember { mutableFloatStateOf(0f) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(playKey, durationMs, loop, capFps30) {
        do {
            progress.floatValue = 0f
            var start = -1L
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                if (start < 0L) { start = now; last = now }
                if (capFps30 && now - last < 33_000_000L) continue
                last = now
                val p = ((now - start) / 1_000_000f / durationMs).coerceAtMost(1f)
                progress.floatValue = p
                if (p >= 1f) break
            }
            if (loop) delay(600)
        } while (loop)
        finished()
    }
    return progress
}

/**
 * Renders one animation anchored on a screen edge.
 * @param anchorY vertical anchor as a fraction of this canvas' height.
 */
@Composable
fun FingerprintCanvas(
    modifier: Modifier,
    style: AnimStyle,
    color: Color,
    radiusPx: Float,
    opacity: Float,
    light: Boolean,
    anchorY: Float,
    side: EdgeSide,
    aimDeg: Float,
    spread: Float,
    progress: State<Float>
) {
    Canvas(modifier) {
        val dir = if (side == EdgeSide.LEFT) 1f else -1f
        val center = Offset(if (side == EdgeSide.LEFT) 0f else size.width, size.height * anchorY)
        Fx.draw(this, style, progress.value, Frame(center, dir, radiusPx, color, opacity, light), aimDeg, spread)
    }
}

/** Base animation radius in dp at scale 1.0. */
const val BASE_RADIUS_DP = 150f
