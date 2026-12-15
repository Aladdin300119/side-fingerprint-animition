package com.example.sidefp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.sidefp.R
import com.example.sidefp.anim.BASE_RADIUS_DP
import com.example.sidefp.anim.FingerprintCanvas
import com.example.sidefp.anim.rememberAnimationProgress
import com.example.sidefp.data.EdgeSide
import com.example.sidefp.data.FpSettings
import kotlin.math.roundToInt

private fun calibrate(o: Offset, size: IntSize, update: ((FpSettings) -> FpSettings) -> Unit) {
    if (size.width == 0 || size.height == 0) return
    val y = (o.y / size.height).coerceIn(0.02f, 0.98f)
    val side = if (o.x < size.width / 2f) EdgeSide.LEFT else EdgeSide.RIGHT
    update { it.copy(yFraction = y, side = side) }
}

/**
 * Phone silhouette with a looping live preview. When [interactive], drag or tap anywhere: Y follows
 * the finger and the marker snaps to whichever edge is closer.
 */
@Composable
fun PhoneCalibrator(
    s: FpSettings,
    onChange: ((FpSettings) -> FpSettings) -> Unit,
    height: Dp = 400.dp,
    interactive: Boolean = true
) {
    val cfg = LocalConfiguration.current
    val density = LocalDensity.current
    val realHeightPx = LocalContext.current.resources.displayMetrics.heightPixels
    val shape = RoundedCornerShape(28.dp)
    val accent = Color(s.colorArgb)
    val update by rememberUpdatedState(onChange)
    val progress = rememberAnimationProgress(
        playKey = s.style to s.speed,
        durationMs = (s.style.baseDurationMs / s.speed).roundToInt(),
        loop = true,
        capFps30 = s.capFps30
    )
    val gestures = if (interactive) {
        Modifier
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { calibrate(it, size, update) },
                    onDrag = { change, _ -> change.consume(); calibrate(change.position, size, update) }
                )
            }
            .pointerInput(Unit) { detectTapGestures { calibrate(it, size, update) } }
    } else Modifier

    Column {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(
                Modifier
                    .height(height)
                    .aspectRatio(9f / 19.5f)
                    .clip(shape)
                    .background(Color(0xFF080B10))
                    .border(
                        1.5.dp,
                        Brush.linearGradient(listOf(Color.White.copy(0.7f), Color.White.copy(0.08f), Color.White.copy(0.35f))),
                        shape
                    )
                    .then(gestures)
            ) {
                // Scale the effect by (mock width / real screen width) so it looks like the real thing.
                val radiusPx = with(density) {
                    (BASE_RADIUS_DP.dp * s.scale * (maxWidth.value / cfg.screenWidthDp)).toPx()
                }
                FingerprintCanvas(
                    Modifier.fillMaxSize(), s.style, accent, radiusPx,
                    s.opacity, s.lightEffects, s.yFraction, s.side, s.aimDeg, s.spread, progress
                )
                Canvas(Modifier.fillMaxSize()) {
                    val y = size.height * s.yFraction
                    val w = 5.dp.toPx()
                    val len = 44.dp.toPx()
                    val x = if (s.side == EdgeSide.LEFT) 0f else size.width - w
                    drawLine(
                        accent.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f))
                    )
                    drawRoundRect(accent, Offset(x, y - len / 2f), Size(w, len), CornerRadius(w / 2f))
                }
            }
        }
        if (interactive) {
            Text(
                stringResource(
                    R.string.pos_readout,
                    "%.1f%%".format(s.yFraction * 100),
                    (s.yFraction * realHeightPx).roundToInt(),
                    stringResource(s.side.labelRes)
                ),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
        }
    }
}
