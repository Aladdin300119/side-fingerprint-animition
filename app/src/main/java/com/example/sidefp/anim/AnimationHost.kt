package com.example.sidefp.anim

import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.example.sidefp.data.EdgeSide
import kotlinx.coroutines.delay

/**
 * Drives animation progress 0..1 from the display's Choreographer (so it follows 60/90/120 Hz
 * automatically). With capFps30 redraws are throttled to ~30 fps. Progress is exposed as State and
 * only read inside the draw phase, so nothing recomposes while it moves.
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
                if (capFps30 && now - last < 29_000_000L) continue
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
 * Preview renderer anchored on a screen edge, using the same painters as the real overlay.
 *  - Aim rotation and spread run on the GPU as graphicsLayer transforms (no offscreen buffer);
 *  - opacity is applied per paint inside the painters: a layer alpha < 1 would force a full
 *    offscreen render of the area every frame, which costs more than it saves;
 *  - everything constant (anchor, radius, color) is computed in drawWithCache, not per frame.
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
    val painter = remember(style) { style.newPainter() }
    val frame = remember { Frame() }
    val left = side == EdgeSide.LEFT
    val rgb = color.toArgb() and 0xFFFFFF
    Spacer(
        modifier
            .graphicsLayer {
                transformOrigin = TransformOrigin(if (left) 0f else 1f, anchorY)
                rotationZ = aimDeg * (if (left) 1f else -1f)
                scaleY = spread
            }
            .drawWithCache {
                frame.cx = if (left) 0f else size.width
                frame.cy = size.height * anchorY
                frame.dir = if (left) 1f else -1f
                frame.radius = radiusPx
                frame.rgb = rgb
                frame.opacity = opacity
                frame.light = light
                onDrawBehind {
                    drawIntoCanvas { painter.draw(it.nativeCanvas, progress.value, frame) }
                }
            }
    )
}

/** Base animation radius in dp at scale 1.0. */
const val BASE_RADIUS_DP = 150f
