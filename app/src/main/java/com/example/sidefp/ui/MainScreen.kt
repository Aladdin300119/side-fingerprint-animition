package com.example.sidefp.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sidefp.anim.AnimStyle
import com.example.sidefp.data.EdgeSide
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.ThemeMode
import com.example.sidefp.data.TriggerMode
import com.example.sidefp.service.Diagnostics
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.service.FxAccessibilityService
import kotlin.math.roundToInt

private typealias Change = ((FpSettings) -> FpSettings) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: SettingsViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cur = state
    val ctx = LocalContext.current
    Scaffold(topBar = { TopAppBar(title = { Text("Side Fingerprint FX") }) }) { pad ->
        if (cur == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val change: Change = { t -> vm.update(t) }
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AccessibilityCard()
            ServiceCard(cur, change)

            SectionCard("Position & live preview") {
                PhoneCalibrator(cur, change)
                Text("Drag on the phone to match your side fingerprint button.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EdgeSide.entries.forEach { side ->
                        FilterChip(cur.side == side, { change { it.copy(side = side) } }, { Text(side.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ change { it.copy(yFraction = (it.yFraction - 0.002f).coerceIn(0.02f, 0.98f)) } }) { Text("▲ Nudge up") }
                    OutlinedButton({ change { it.copy(yFraction = (it.yFraction + 0.002f).coerceIn(0.02f, 0.98f)) } }) { Text("▼ Nudge down") }
                }
                Text("Direction", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Inward" to 0f, "Up" to -60f, "Down" to 60f).forEach { (label, deg) ->
                        FilterChip(cur.aimDeg == deg, { change { it.copy(aimDeg = deg) } }, { Text(label) })
                    }
                }
                LabeledSlider("Aim angle", cur.aimDeg, -90f..90f, "${cur.aimDeg.roundToInt()}°") { v -> change { it.copy(aimDeg = v) } }
                LabeledSlider("Spread", cur.spread, 0.3f..1f, "${(cur.spread * 100).roundToInt()}%") { v -> change { it.copy(spread = v) } }
            }

            SectionCard("Animation style") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimStyle.entries.forEach { st ->
                        FilterChip(cur.style == st, { change { it.copy(style = st) } }, { Text(st.label) })
                    }
                }
            }

            SectionCard("Color") { ColorSection(cur, change) }

            SectionCard("Tuning") {
                LabeledSlider("Size", cur.scale, 0.5f..2f, "${(cur.scale * 100).roundToInt()}%") { v -> change { it.copy(scale = v) } }
                LabeledSlider("Speed", cur.speed, 0.5f..2f, "${"%.1f".format(cur.speed)}×") { v -> change { it.copy(speed = v) } }
                LabeledSlider("Opacity", cur.opacity, 0.2f..1f, "${(cur.opacity * 100).roundToInt()}%") { v -> change { it.copy(opacity = v) } }
            }

            SectionCard("Trigger & power") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TriggerMode.entries.forEach { m ->
                        FilterChip(cur.trigger == m, { change { it.copy(trigger = m) } }, { Text(m.label) })
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Light effects")
                        Text("Fewer particles, no glow passes. Smoother at full refresh rate", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(cur.lightEffects, { v -> change { it.copy(lightEffects = v) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Limit to 30 fps")
                        Text("Saves the most battery, looks less smooth", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(cur.capFps30, { v -> change { it.copy(capFps30 = v) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Smart power")
                        Text("Auto-lighten when Battery Saver is on, or battery is 15% or less and unplugged", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(cur.smartPower, { v -> change { it.copy(smartPower = v) } })
                }
                Button({
                    if (Settings.canDrawOverlays(ctx) || FxAccessibilityService.running) FingerprintOverlayService.preview(ctx)
                    else Toast.makeText(ctx, "Grant the overlay permission first", Toast.LENGTH_SHORT).show()
                }, Modifier.fillMaxWidth()) { Text("Test animation now (real overlay)") }
                OutlinedButton({
                    if (Settings.canDrawOverlays(ctx) || FxAccessibilityService.running) {
                        FingerprintOverlayService.preview(ctx, 100L)
                        ctx.findActivity()?.moveTaskToBack(true) // hide the app, effect plays on the home screen
                    } else {
                        Toast.makeText(ctx, "Grant the overlay permission first", Toast.LENGTH_SHORT).show()
                    }
                }, Modifier.fillMaxWidth()) { Text("Test with app hidden") }
            }

            AppearanceCard(cur, change)
            PresetsCard(vm)
        }
    }
}

@Composable
private fun ServiceCard(s: FpSettings, change: Change) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val overlayOk = remember(tick) { Settings.canDrawOverlays(ctx) }
    val notifOk = remember(tick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val batteryOk = remember(tick) {
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    SectionCard("Service & permissions") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Enable fingerprint effects")
                Text("Runs a foreground service listening for wake/unlock", style = MaterialTheme.typography.bodySmall)
            }
            Switch(s.serviceEnabled, { on ->
                if (on) {
                    if (!overlayOk) {
                        Toast.makeText(ctx, "Grant the overlay permission first", Toast.LENGTH_SHORT).show()
                    } else {
                        change { it.copy(serviceEnabled = true) }
                        FingerprintOverlayService.start(ctx)
                    }
                } else {
                    change { it.copy(serviceEnabled = false) }
                    FingerprintOverlayService.stop(ctx)
                }
            })
        }
        PermRow("Display over other apps", overlayOk) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        if (Build.VERSION.SDK_INT >= 33) {
            PermRow("Notifications (service indicator)", notifOk) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        PermRow("Unrestricted battery (recommended on OEM skins)", batteryOk) {
            ctx.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (granted) Text("✓ OK", color = MaterialTheme.colorScheme.primary)
        else TextButton(onFix) { Text("Fix") }
    }
}

@Composable
private fun ColorSection(s: FpSettings, change: Change) {
    val hsv = remember(s.colorArgb) { FloatArray(3).also { AndroidColor.colorToHSV(s.colorArgb, it) } }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AccentPresets.forEach { (_, c) ->
            val selected = c == s.colorArgb
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Color(c))
                    .border(
                        if (selected) 3.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        CircleShape
                    )
                    .clickable { change { it.copy(colorArgb = c) } }
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(s.colorArgb)))
        Text("  Custom color", style = MaterialTheme.typography.labelLarge)
    }
    LabeledSlider("Hue", hsv[0], 0f..360f, "${hsv[0].roundToInt()}°") { h ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(h, hsv[1], hsv[2]))) }
    }
    LabeledSlider("Saturation", hsv[1], 0f..1f, "${(hsv[1] * 100).roundToInt()}%") { v ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(hsv[0], v, hsv[2]))) }
    }
    LabeledSlider("Brightness", hsv[2], 0.3f..1f, "${(hsv[2] * 100).roundToInt()}%") { v ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(hsv[0], hsv[1], v))) }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(value, onChange, valueRange = range)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun AccessibilityCard() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val on = remember(tick) { FxAccessibilityService.running }
    val last by Diagnostics.last.collectAsStateWithLifecycle()
    SectionCard("Accessibility mode (recommended)") {
        Text(
            "More reliable when the app is closed, and on many phones the effect can appear above the lock screen. " +
                "It only draws the animation; it never reads your screen.",
            style = MaterialTheme.typography.bodySmall
        )
        PermRow("Accessibility service", on) {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Text(
            "If the switch is greyed out: Settings > Apps > Side Fingerprint FX > ⋮ > Allow restricted settings.",
            style = MaterialTheme.typography.bodySmall
        )
        Text("Last event: $last", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun AppearanceCard(cur: FpSettings, change: Change) {
    SectionCard("Appearance") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                FilterChip(cur.themeMode == m, { change { it.copy(themeMode = m) } }, { Text(m.label) })
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dynamic color")
                    Text("Match the app colors to your wallpaper", style = MaterialTheme.typography.bodySmall)
                }
                Switch(cur.dynamicColor, { v -> change { it.copy(dynamicColor = v) } })
            }
        }
    }
}

@Composable
private fun PresetsCard(vm: SettingsViewModel) {
    val ctx = LocalContext.current
    val presets by vm.presets.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val text = vm.exportText()
            val ok = text != null && runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: error("no stream")
            }.isSuccess
            Toast.makeText(ctx, if (ok) "Backup saved" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            val ok = text != null && vm.importText(text)
            Toast.makeText(ctx, if (ok) "Backup restored" else "Not a valid backup file", Toast.LENGTH_SHORT).show()
        }
    }

    SectionCard("Presets & backup") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { name = it.take(24) }, Modifier.weight(1f),
                singleLine = true, label = { Text("Preset name") }
            )
            Button({ vm.savePreset(name); name = "" }, enabled = name.isNotBlank()) { Text("Save") }
        }
        if (presets.isEmpty()) {
            Text("No presets yet. Save your current look with a name.", style = MaterialTheme.typography.bodySmall)
        }
        presets.forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f))
                TextButton({ vm.applyPreset(p) }) { Text("Apply") }
                TextButton({ vm.deletePreset(p) }) { Text("Delete") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ exportLauncher.launch("side-fingerprint-fx-backup.json") }, Modifier.weight(1f)) { Text("Export") }
            OutlinedButton(
                { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                Modifier.weight(1f)
            ) { Text("Import") }
        }
    }
}
