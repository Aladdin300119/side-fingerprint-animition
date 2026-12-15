package com.example.sidefp.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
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

@Composable
private fun glassFill(strong: Boolean = false): Brush {
    val dark = LocalGlassDark.current
    return Brush.verticalGradient(
        if (dark) listOf(Color.White.copy(if (strong) 0.22f else 0.15f), Color.White.copy(0.05f))
        else listOf(Color.White.copy(0.78f), Color.White.copy(0.42f))
    )
}

@Composable
private fun glassBorder(): Brush {
    val dark = LocalGlassDark.current
    return Brush.linearGradient(
        listOf(
            Color.White.copy(if (dark) 0.6f else 0.95f),
            Color.White.copy(0.06f),
            Color.White.copy(if (dark) 0.28f else 0.7f)
        )
    )
}

/** Slowly drifting soft color blobs; everything glass sits on top of this. */
@Composable
fun GlassBackground(content: @Composable BoxScope.() -> Unit) {
    val dark = LocalGlassDark.current
    val t by rememberInfiniteTransition(label = "bg").animateFloat(
        0f, 1f, infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Reverse), label = "bgT"
    )
    Box(Modifier.fillMaxSize().background(if (dark) Color(0xFF070B14) else Color(0xFFE9F1FF))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val a = if (dark) 0.38f else 0.5f
            fun blob(cx: Float, cy: Float, r: Float, c: Color) =
                drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
            blob(w * (0.15f + 0.3f * t), h * (0.12f + 0.1f * t), w * 0.9f, Color(0xFF00E5FF).copy(alpha = a))
            blob(w * (0.9f - 0.3f * t), h * (0.5f + 0.1f * t), w * 0.9f, Color(0xFF7C4DFF).copy(alpha = a))
            blob(w * (0.2f + 0.2f * t), h * (0.95f - 0.15f * t), w * 0.8f, Color(0xFFFF2D95).copy(alpha = a * 0.8f))
        }
        content()
    }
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
            .drawBehind {
                // specular highlight along the top edge
                drawRect(
                    Brush.verticalGradient(listOf(Color.White.copy(0.14f), Color.Transparent), 0f, size.height * 0.3f),
                    size = Size(size.width, size.height * 0.3f)
                )
            }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

/** Pill button that squishes like a drop of liquid when pressed. */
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
    val p by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.4f, stiffness = 450f), label = "press")
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(50)
    val fill = if (primary) Brush.verticalGradient(listOf(accent.copy(0.95f), accent.copy(0.6f))) else glassFill(true)
    Box(
        modifier
            .graphicsLayer {
                scaleX = 1f + 0.03f * p
                scaleY = 1f - 0.06f * p
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(shape)
            .background(fill)
            .border(1.dp, glassBorder(), shape)
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(listOf(Color.White.copy(0.32f), Color.Transparent), 0f, size.height * 0.5f),
                    size = Size(size.width, size.height * 0.5f)
                )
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
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) Brush.verticalGradient(listOf(accent.copy(0.75f), accent.copy(0.4f))) else glassFill())
            .border(1.dp, glassBorder(), shape)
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
    val x by animateDpAsState(if (checked) 22.dp else 0.dp, spring(0.5f, 500f), label = "thumb")
    Box(
        Modifier
            .size(width = 52.dp, height = 30.dp)
            .clip(CircleShape)
            .background(if (checked) Brush.verticalGradient(listOf(accent.copy(0.9f), accent.copy(0.6f))) else glassFill())
            .border(1.dp, glassBorder(), CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch
            ) { onChange(!checked) }
            .padding(3.dp)
    ) {
        Box(
            Modifier
                .offset(x = x)
                .size(24.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFD9E6F2))))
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
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value, onChange, valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(0.22f)
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
fun GlassNavBar(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        "⌂" to R.string.nav_home,
        "✦" to R.string.nav_style,
        "◎" to R.string.nav_position,
        "⚙" to R.string.nav_settings
    )
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(32.dp)
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(glassFill(true))
            .border(1.dp, glassBorder(), shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEachIndexed { i, (glyph, res) ->
            val sel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (sel) accent.copy(0.35f) else Color.Transparent)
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
