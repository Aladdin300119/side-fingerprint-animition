package com.example.sidefp.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.sidefp.R
import com.example.sidefp.service.FxAccessibilityService

private fun Context.launch(intent: Intent): Boolean =
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

private fun pkgUri(ctx: Context) = Uri.parse("package:${ctx.packageName}")

/**
 * Opens the page of OUR accessibility service directly when the OS supports it (Android 14+),
 * otherwise the general Accessibility list. When the user switches the service on, the service
 * brings this app back to the front automatically (see FxAccessibilityService.awaitingReturn).
 */
fun openAccessibilitySettings(ctx: Context) {
    FxAccessibilityService.awaitingReturn = true
    val me = ComponentName(ctx, FxAccessibilityService::class.java).flattenToString()
    val detail = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
        .putExtra("android.provider.extra.ACCESSIBILITY_SERVICE_COMPONENT_NAME", me)
    if (!ctx.launch(detail)) ctx.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

/** Needed on Android 13+ for sideloaded apps before the accessibility switch becomes usable. */
fun openAppInfo(ctx: Context) {
    ctx.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(ctx)))
}

fun openOverlaySettings(ctx: Context) {
    ctx.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri(ctx)))
}

/** One-tap system dialog; falls back to the battery optimization list. */
fun requestBatteryExemption(ctx: Context) {
    if (!ctx.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(ctx)))) {
        ctx.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

private class SetupState(val access: Boolean, val overlay: Boolean, val notif: Boolean, val battery: Boolean) {
    // The plain overlay permission is only a fallback: lock screens hide app overlays, Accessibility is the real mode.
    val modeOk get() = access
    val total = 3
    val done get() = listOf(modeOk, notif, battery).count { it }
    val complete get() = done == total
}

@Composable
fun SetupCard() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val st = remember(tick) {
        SetupState(
            access = FxAccessibilityService.isEnabled(ctx),
            overlay = Settings.canDrawOverlays(ctx),
            notif = Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val askNotif = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }

    GlassCard(stringResource(R.string.setup_title)) {
        if (st.complete) {
            Text(stringResource(R.string.setup_done), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        } else {
            Text(stringResource(R.string.setup_progress, st.done, st.total), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
                progress = { st.done / st.total.toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                trackColor = Color.White.copy(0.18f)
            )
            StepRow(stringResource(R.string.step_mode), st.access) { openAccessibilitySettings(ctx) }
            if (!st.access) {
                StepRow(stringResource(R.string.step_overlay), st.overlay) { openOverlaySettings(ctx) }
                Text(stringResource(R.string.a11y_how), style = MaterialTheme.typography.bodySmall)
                GlassButton(stringResource(R.string.btn_app_info), compact = true) { openAppInfo(ctx) }
            }
            if (Build.VERSION.SDK_INT >= 33) StepRow(stringResource(R.string.step_notif), st.notif) { askNotif() }
            StepRow(stringResource(R.string.step_battery), st.battery) { requestBatteryExemption(ctx) }
            GlassButton(stringResource(R.string.setup_continue), Modifier.fillMaxWidth(), primary = true) {
                when {
                    !st.modeOk -> openAccessibilitySettings(ctx)
                    !st.notif -> askNotif()
                    !st.battery -> requestBatteryExemption(ctx)
                }
            }
        }
    }
}

@Composable
private fun StepRow(title: String, done: Boolean, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (done) "✓" else "○", color = if (done) MaterialTheme.colorScheme.primary else Color.Unspecified, fontWeight = FontWeight.Bold)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (!done) GlassButton(stringResource(R.string.btn_enable), compact = true, onClick = onAction)
        else Text("", Modifier.width(1.dp))
    }
}
