package com.example.sidefp.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sidefp.R
import com.example.sidefp.anim.AnimStyle
import com.example.sidefp.data.EdgeSide
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.ThemeMode
import com.example.sidefp.data.TriggerMode
import com.example.sidefp.service.Diagnostics
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.service.FxAccessibilityService
import kotlin.math.roundToInt

internal typealias Change = ((FpSettings) -> FpSettings) -> Unit

@Composable
fun MainScreen(vm: SettingsViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cur = state
    val dark = resolveDark(cur?.themeMode ?: ThemeMode.SYSTEM)
    var tab by rememberSaveable { mutableIntStateOf(0) }

    CompositionLocalProvider(
        LocalGlassDark provides dark,
        LocalContentColor provides MaterialTheme.colorScheme.onBackground
    ) {
        GlassBackground {
            if (cur == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                val change: Change = { t -> vm.update(t) }
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                    Box(Modifier.weight(1f)) {
                        key(tab) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                when (tab) {
                                    0 -> HomeTab(cur, change)
                                    1 -> StyleTab(cur, change)
                                    2 -> PositionTab(cur, change)
                                    else -> SettingsTab(vm, cur, change)
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                    GlassNavBar(tab) { tab = it }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ Home

@Composable
private fun HomeTab(cur: FpSettings, change: Change) {
    val ctx = LocalContext.current
    val log by Diagnostics.history.collectAsStateWithLifecycle()
    val needMode = stringResource(R.string.toast_need_mode)

    SetupCard()

    GlassCard {
        GlassSwitchRow(
            stringResource(R.string.home_effects), stringResource(R.string.home_effects_desc), cur.enabled
        ) { on ->
            change { it.copy(enabled = on, serviceEnabled = on) }
            if (on) {
                // The service shows the status notification and keeps the process warm.
                FingerprintOverlayService.start(ctx)
                if (!canPlay(ctx)) Toast.makeText(ctx, needMode, Toast.LENGTH_SHORT).show()
            } else {
                FingerprintOverlayService.stop(ctx)
            }
        }
        GlassButton(stringResource(R.string.btn_test), Modifier.fillMaxWidth(), primary = true) {
            if (canPlay(ctx)) FingerprintOverlayService.preview(ctx)
            else Toast.makeText(ctx, needMode, Toast.LENGTH_SHORT).show()
        }
        GlassButton(stringResource(R.string.btn_test_hidden), Modifier.fillMaxWidth()) {
            if (canPlay(ctx)) {
                FingerprintOverlayService.preview(ctx, 100L)
                ctx.findActivity()?.moveTaskToBack(true) // effect plays over the home screen
            } else {
                Toast.makeText(ctx, needMode, Toast.LENGTH_SHORT).show()
            }
        }
        Text(stringResource(R.string.last_event, log.first()), style = MaterialTheme.typography.labelMedium)
        log.drop(1).take(8).forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}

private fun canPlay(ctx: Context) = Settings.canDrawOverlays(ctx) || FxAccessibilityService.running

// ------------------------------------------------------------------------------------ Style

@Composable
private fun StyleTab(cur: FpSettings, change: Change) {
    GlassCard { PhoneCalibrator(cur, change, height = 300.dp, interactive = false) }

    GlassCard(stringResource(R.string.style_animation)) {
        ChipFlow {
            AnimStyle.entries.forEach { st ->
                GlassChip(cur.style == st, st.label) { change { it.copy(style = st) } }
            }
        }
    }

    GlassCard(stringResource(R.string.style_color)) { ColorSection(cur, change) }

    GlassCard(stringResource(R.string.dir_title)) {
        ChipFlow {
            listOf(R.string.dir_inward to 0f, R.string.dir_up to -60f, R.string.dir_down to 60f).forEach { (res, deg) ->
                GlassChip(cur.aimDeg == deg, stringResource(res)) { change { it.copy(aimDeg = deg) } }
            }
        }
        GlassSlider(stringResource(R.string.aim_angle), cur.aimDeg, -90f..90f, "${cur.aimDeg.roundToInt()}°") { v ->
            change { it.copy(aimDeg = v) }
        }
        GlassSlider(stringResource(R.string.spread), cur.spread, 0.3f..1f, "${(cur.spread * 100).roundToInt()}%") { v ->
            change { it.copy(spread = v) }
        }
    }

    GlassCard(stringResource(R.string.style_tuning)) {
        GlassSlider(stringResource(R.string.size), cur.scale, 0.5f..2f, "${(cur.scale * 100).roundToInt()}%") { v ->
            change { it.copy(scale = v) }
        }
        GlassSlider(stringResource(R.string.speed), cur.speed, 0.5f..2f, "${"%.1f".format(cur.speed)}×") { v ->
            change { it.copy(speed = v) }
        }
        GlassSlider(stringResource(R.string.opacity), cur.opacity, 0.2f..1f, "${(cur.opacity * 100).roundToInt()}%") { v ->
            change { it.copy(opacity = v) }
        }
    }
}

@Composable
private fun ColorSection(s: FpSettings, change: Change) {
    val hsv = remember(s.colorArgb) { FloatArray(3).also { AndroidColor.colorToHSV(s.colorArgb, it) } }
    ChipFlow {
        AccentPresets.forEach { c ->
            val selected = c == s.colorArgb
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color(c))
                    .border(
                        if (selected) 3.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.onBackground else Color.White.copy(0.5f),
                        CircleShape
                    )
                    .clickable { change { it.copy(colorArgb = c) } }
            )
        }
    }
    var hex by remember(s.colorArgb) { mutableStateOf("%06X".format(s.colorArgb and 0xFFFFFF)) }
    OutlinedTextField(
        hex,
        { v ->
            val clean = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
            hex = clean
            if (clean.length == 6) change { it.copy(colorArgb = 0xFF000000.toInt() or clean.toInt(16)) }
        },
        Modifier.fillMaxWidth(),
        singleLine = true,
        prefix = { Text("#") },
        label = { Text(stringResource(R.string.hex_label)) }
    )
    GlassSlider(stringResource(R.string.hue), hsv[0], 0f..360f, "${hsv[0].roundToInt()}°") { h ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(h, hsv[1], hsv[2]))) }
    }
    GlassSlider(stringResource(R.string.saturation), hsv[1], 0f..1f, "${(hsv[1] * 100).roundToInt()}%") { v ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(hsv[0], v, hsv[2]))) }
    }
    GlassSlider(stringResource(R.string.brightness), hsv[2], 0.3f..1f, "${(hsv[2] * 100).roundToInt()}%") { v ->
        change { it.copy(colorArgb = AndroidColor.HSVToColor(floatArrayOf(hsv[0], hsv[1], v))) }
    }
}

// ------------------------------------------------------------------------------------ Position

@Composable
private fun PositionTab(cur: FpSettings, change: Change) {
    GlassCard(stringResource(R.string.pos_title)) {
        Text(stringResource(R.string.pos_hint), style = MaterialTheme.typography.bodySmall)
        PhoneCalibrator(cur, change, height = 430.dp, interactive = true)
        ChipFlow {
            EdgeSide.entries.forEach { side ->
                GlassChip(cur.side == side, stringResource(side.labelRes)) { change { it.copy(side = side) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(stringResource(R.string.nudge_up), Modifier.weight(1f)) {
                change { it.copy(yFraction = (it.yFraction - 0.002f).coerceIn(0.02f, 0.98f)) }
            }
            GlassButton(stringResource(R.string.nudge_down), Modifier.weight(1f)) {
                change { it.copy(yFraction = (it.yFraction + 0.002f).coerceIn(0.02f, 0.98f)) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ Settings

@Composable
private fun SettingsTab(vm: SettingsViewModel, cur: FpSettings, change: Change) {
    val ctx = LocalContext.current

    GlassCard(stringResource(R.string.trig_title)) {
        ChipFlow {
            TriggerMode.entries.forEach { m ->
                GlassChip(cur.trigger == m, stringResource(m.labelRes)) { change { it.copy(trigger = m) } }
            }
        }
    }

    GlassCard(stringResource(R.string.perf_title)) {
        GlassSwitchRow(stringResource(R.string.light_title), stringResource(R.string.light_desc), cur.lightEffects) { v ->
            change { it.copy(lightEffects = v) }
        }
        GlassSwitchRow(stringResource(R.string.fps_title), stringResource(R.string.fps_desc), cur.capFps30) { v ->
            change { it.copy(capFps30 = v) }
        }
        GlassSwitchRow(stringResource(R.string.smart_title), stringResource(R.string.smart_desc), cur.smartPower) { v ->
            change { it.copy(smartPower = v) }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sound_title), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.sound_desc), style = MaterialTheme.typography.bodySmall)
            }
            GlassSwitch(cur.soundEnabled) { enabled ->
                change { it.copy(soundEnabled = enabled) }
            }
        }
        GlassButton(stringResource(R.string.sound_settings), Modifier.fillMaxWidth(), compact = true) {
            openSoundSettings(ctx)
        }
        Text(stringResource(R.string.sound_system_note), style = MaterialTheme.typography.bodySmall)
    }

    GlassCard(stringResource(R.string.appearance_title)) {
        ChipFlow {
            ThemeMode.entries.forEach { m ->
                GlassChip(cur.themeMode == m, stringResource(m.labelRes)) { change { it.copy(themeMode = m) } }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlassSwitchRow(stringResource(R.string.dynamic_title), stringResource(R.string.dynamic_desc), cur.dynamicColor) { v ->
                change { it.copy(dynamicColor = v) }
            }
        }
    }

    GlassCard(stringResource(R.string.lang_title)) {
        Text(stringResource(R.string.lang_desc), style = MaterialTheme.typography.bodySmall)
        GlassButton(stringResource(R.string.lang_btn)) { openLanguageSettings(ctx) }
    }

    PresetsCard(vm)
}

private fun openSoundSettings(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, R.string.sound_settings_unavailable, Toast.LENGTH_SHORT).show()
    }
}

private fun openLanguageSettings(ctx: Context) {
    val intent = if (Build.VERSION.SDK_INT >= 33) {
        Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${ctx.packageName}"))
    } else {
        Intent(Settings.ACTION_LOCALE_SETTINGS)
    }
    runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun PresetsCard(vm: SettingsViewModel) {
    val ctx = LocalContext.current
    val presets by vm.presets.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    val saved = stringResource(R.string.backup_saved)
    val failed = stringResource(R.string.backup_failed)
    val restored = stringResource(R.string.backup_restored)
    val invalid = stringResource(R.string.backup_invalid)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val text = vm.exportText()
            val ok = text != null && runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: error("no stream")
            }.isSuccess
            Toast.makeText(ctx, if (ok) saved else failed, Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            val ok = text != null && vm.importText(text)
            Toast.makeText(ctx, if (ok) restored else invalid, Toast.LENGTH_SHORT).show()
        }
    }

    GlassCard(stringResource(R.string.presets_title)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { name = it.take(24) }, Modifier.weight(1f),
                singleLine = true, label = { Text(stringResource(R.string.preset_name)) }
            )
            GlassButton(stringResource(R.string.btn_save), primary = true, enabled = name.isNotBlank()) {
                vm.savePreset(name); name = ""
            }
        }
        if (presets.isEmpty()) {
            Text(stringResource(R.string.presets_empty), style = MaterialTheme.typography.bodySmall)
        }
        presets.forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                GlassButton(stringResource(R.string.btn_apply), compact = true) { vm.applyPreset(p) }
                GlassButton(stringResource(R.string.btn_delete), compact = true) { vm.deletePreset(p) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(stringResource(R.string.btn_export), Modifier.weight(1f)) {
                exportLauncher.launch("side-fingerprint-fx-backup.json")
            }
            GlassButton(stringResource(R.string.btn_import), Modifier.weight(1f)) {
                importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }
        }
    }
}

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
