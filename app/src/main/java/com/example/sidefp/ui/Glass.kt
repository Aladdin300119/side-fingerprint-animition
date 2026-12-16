package com.example.sidefp.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidefp.R

/** True when the glass palette should use its dark variant. Provided once at the screen root. */
val LocalGlassDark = compositionLocalOf { true }

// ---- Brushes are remembered (or top-level constants), never rebuilt on recomposition ----------

@Composable
private fun glassFill(strong: Boolean = false): Brush {
    val dark = LocalGlassDark.current
    return remember(dark, strong) {
        Brush.verticalGradient(
            if (dark) listOf(Color.White.copy(if (strong) 0.22f else 0.15f), Color.White.copy(0.05f))
            else listOf(Color.White.copy(0.78f), Color.White.copy(0.42f))
        )
    }
}

@Composable
private fun glassBorder(): Brush {
    val dark = LocalGlassDark.current
    return remember(dark) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(if (dark) 0.6f else 0.95f),
                Color.White.copy(0.06f),
                Color.White.copy(if (dark) 0.28f else 0.7f)
            )
        )
    }
}

private val ThumbBrush = Brush.verticalGradient(listOf(Color.White, Color(0xFFD9E6F2)))
private val CyanBlob = Color(0xFF00E5FF)
private val VioletBlob = Color(0xFF7C4DFF)
private val MagentaBlob = Color(0xFFFF2D95)

/**
 * Soft color blobs drifting slowly. Each blob is a full-screen layer whose gradient is recorded ONCE
 * (drawWithCache); the drift is a graphicsLayer translation read inside the layer lambda, so the GPU
 * just moves the recorded layer: no recomposition, no re-recording, no per-frame Brush.
 */
@Composable
fun GlassBackground(content: @Composable BoxScope.() -> Unit) {
    val dark = LocalGlassDark.current
    val t = rememberInfiniteTransition(label = "bg").animateFloat(
        0f, 1f, infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Reverse), label = "bgT"
    )
    val a = if (dark) 0.38f else 0.5f
    Box(Modifier.fillMaxSize().background(if (dark) Color(0xFF070B14) else Color(0xFFE9F1FF))) {
        Blob(CyanBlob.copy(alpha = a), 0.15f, 0.12f, 0.9f, 0.30f, 0.10f, t)
        Blob(VioletBlob.copy(alpha = a), 0.90f, 0.50f, 0.9f, -0.30f, 0.10f, t)
        Blob(MagentaBlob.copy(alpha = a * 0.8f), 0.20f, 0.95f, 0.8f, 0.20f, -0.15f, t)
        content()
    }
}

@Composable
private fun Blob(
    color: Color, cx: Float, cy: Float, radiusOfWidth: Float, dx: Float, dy: Float, t: State<Float>
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val v = t.value
                translationX = size.width * dx * v
                translationY = size.height * dy * v
            }
            .drawWithCache {
                val center = Offset(size.width * cx, size.height * cy)
                val r = size.width * radiusOfWidth
                val brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, r)
                onDrawBehind { drawCircle(brush, r, center) }
            }
    )
}

@Composable
fun GlassCard(title: String? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(glassFill())
            .border(1.dp, glassBorder(), shape)
            .drawWithCache {
                // specular highlight along the top edge, rebuilt only when the size changes
                val sheen = Brush.verticalGradient(listOf(Color.White.copy(0.14f), Color.Transparent), 0f, size.height * 0.3f)
                val sheenSize = Size(size.width, size.height * 0.3f)
                onDrawBehind { drawRect(sheen, size = sheenSize) }
            }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

/** Pill button that squishes like a drop of liquid when pressed (animated on the GPU layer). */
@Composable
fun GlassButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    compact: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val p = animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.4f, stiffness = 450f), label = "press")
    val accent = MaterialTheme.colorScheme.primary
    val primaryFill = remember(accent) { Brush.verticalGradient(listOf(accent.copy(0.95f), accent.copy(0.6f))) }
    val fill = if (primary) primaryFill else glassFill(true)
    val border = glassBorder()
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .graphicsLayer {
                val v = p.value // read in the layer phase: no recomposition while it animates
                scaleX = 1f + 0.03f * v
                scaleY = 1f - 0.06f * v
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .drawWithCache {
                val sheen = Brush.verticalGradient(listOf(Color.White.copy(0.32f), Color.Transparent), 0f, size.height * 0.5f)
                val sheenSize = Size(size.width, size.height * 0.5f)
                onDrawWithContent {
                    drawContent()
                    drawRect(sheen, size = sheenSize)
                }
            }
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 22.dp, vertical = if (compact) 8.dp else 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (primary) MaterialTheme.colorScheme.onPrimary else Color.Unspecified,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 13.sp else 15.sp
        )
    }
}

@Composable
fun GlassChip(selected: Boolean, label: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val selectedFill = remember(accent) { Brush.verticalGradient(listOf(accent.copy(0.75f), accent.copy(0.4f))) }
    val idleFill = glassFill()
    val border = glassBorder()
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) selectedFill else idleFill)
            .border(1.dp, border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.Unspecified
        )
    }
}

@Composable
fun GlassSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val onFill = remember(accent) { Brush.verticalGradient(listOf(accent.copy(0.9f), accent.copy(0.6f))) }
    val offFill = glassFill()
    val border = glassBorder()
    val x = animateDpAsState(if (checked) 22.dp else 0.dp, spring(0.5f, 500f), label = "thumb")
    Box(
        Modifier
            .size(width = 52.dp, height = 30.dp)
            .clip(CircleShape)
            .background(if (checked) onFill else offFill)
            .border(1.dp, border, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch
            ) { onChange(!checked) }
            .padding(3.dp)
    ) {
        Box(
            Modifier
                .graphicsLayer { translationX = x.value.toPx() } // thumb slides on the GPU layer
                .size(24.dp)
                .clip(CircleShape)
                .background(ThumbBrush)
        )
    }
}

@Composable
fun GlassSwitchRow(title: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        }
        GlassSwitch(checked, onChange)
    }
}

@Composable
fun GlassSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val colors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = accent,
        inactiveTrackColor = Color.White.copy(0.22f)
    )
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Slider(value, onChange, valueRange = range, colors = colors)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

private val NavItems = listOf(
    "⌂" to R.string.nav_home,
    "✦" to R.string.nav_style,
    "◎" to R.string.nav_position,
    "⚙" to R.string.nav_settings
)

@Composable
fun GlassNavBar(selected: Int, onSelect: (Int) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val selectedBg = remember(accent) { accent.copy(0.35f) }
    val fill = glassFill(true)
    val border = glassBorder()
    val shape = RoundedCornerShape(32.dp)
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        NavItems.forEachIndexed { i, (glyph, res) ->
            val sel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (sel) selectedBg else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(glyph, fontSize = 20.sp)
                    Text(stringResource(res), fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
