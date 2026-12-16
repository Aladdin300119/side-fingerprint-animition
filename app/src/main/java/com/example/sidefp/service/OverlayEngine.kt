package com.example.sidefp.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.example.sidefp.anim.BASE_RADIUS_DP
import com.example.sidefp.anim.Fx
import com.example.sidefp.anim.OverlayAnimationView
import com.example.sidefp.anim.PainterWarmUp
import com.example.sidefp.data.EdgeSide
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.SettingsRepository
import com.example.sidefp.data.TriggerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Screen-event listening + overlay drawing, shared by the foreground service
 * (TYPE_APPLICATION_OVERLAY) and the accessibility service (TYPE_ACCESSIBILITY_OVERLAY).
 * Must be used from the main thread.
 */
class OverlayEngine(
    private val ctx: Context,
    private val windowType: Int,
    private val needsOverlayPermission: Boolean,
    private val scope: CoroutineScope,
    private val suppressed: () -> Boolean = { false },
    private val note: (String) -> Unit
) {
    private val repo = SettingsRepository(ctx)
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile private var cached: FpSettings? = null
    private var current: OverlayAnimationView? = null
    private var dismissJob: Job? = null
    private var collectJob: Job? = null
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> trigger(TriggerMode.SCREEN_ON, false, 0L) {}
                Intent.ACTION_USER_PRESENT -> trigger(TriggerMode.UNLOCK, false, 0L) {}
                Intent.ACTION_SCREEN_OFF -> remove()
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        // These are protected system broadcasts, so EXPORTED cannot be spoofed by other apps.
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
        collectJob = scope.launch { repo.settings.collect { cached = it } }
        scope.launch(Dispatchers.Default) { PainterWarmUp.run() } // warm the code paths off the main thread
    }

    fun stop() {
        if (registered) {
            runCatching { ctx.unregisterReceiver(receiver) }
            registered = false
        }
        collectJob?.cancel()
        collectJob = null
        remove()
    }

    /** Test run: ignores trigger mode. [onDone] gets the settings that were used. */
    fun preview(delayMs: Long, onDone: (FpSettings) -> Unit) = trigger(TriggerMode.BOTH, true, delayMs, onDone)

    private fun trigger(source: TriggerMode, force: Boolean, delayMs: Long, onDone: (FpSettings) -> Unit) {
        if (!force && suppressed()) return // the other engine (accessibility) handles it
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!force && current != null) {
                note("animation already running, kept it")
                return@launch
            }
            val s = cached ?: repo.settings.first()
            val allowed = force || (s.enabled && (s.trigger == TriggerMode.BOTH || s.trigger == source))
            if (allowed) show(s) { onDone(s) } else note(if (!s.enabled) "ignored: effects are switched off" else "ignored: trigger mode is ${s.trigger.name}")
        }
    }

    private fun show(requested: FpSettings, onDone: () -> Unit) {
        if (needsOverlayPermission && !Settings.canDrawOverlays(ctx)) {
            note("skipped: overlay permission missing"); onDone(); return
        }
        if (ctx.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            note("skipped: not portrait"); onDone(); return
        }
        val s = adapt(requested)
        remove()

        val radius = BASE_RADIUS_DP * ctx.resources.displayMetrics.density * s.scale
        val (sw, sh) = screenSize()
        val w = min((radius * Fx.EXTENT).roundToInt(), sw)
        val h = min((radius * 2f * Fx.EXTENT).roundToInt(), sh)
        val durationMs = (s.style.baseDurationMs / s.speed).roundToInt()

        val lp = WindowManager.LayoutParams(
            w, h, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (s.side == EdgeSide.LEFT) Gravity.START else Gravity.END)
            x = 0
            y = (s.yFraction * sh - h / 2f).roundToInt()
            title = "FingerprintFx"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        var finished = false
        val finish: () -> Unit = {
            if (!finished) {
                finished = true
                remove()
                onDone()
            }
        }
        val v = OverlayAnimationView(ctx)
        v.configure(s.style, Color(s.colorArgb), radius, s.opacity, s.lightEffects, s.capFps30, s.aimDeg, s.spread, s.side, durationMs, finish)
        v.onStats = { note("done: $it") }
        try {
            wm.addView(v, lp)
        } catch (e: Exception) {
            note("addView failed: ${e.javaClass.simpleName}")
            onDone(); return
        }
        current = v
        note("overlay shown (${s.style.label})") // after addView, so it never delays drawing
        // A slow device may stretch the run (frame deltas are capped), so the safety net is generous.
        dismissJob = scope.launch { delay(durationMs * 3L + 1500L); finish() }
    }

    /** Smart power rules: Battery Saver -> light + 30 fps; low battery and unplugged -> light. */
    private fun adapt(s: FpSettings): FpSettings {
        if (!s.smartPower) return s
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isPowerSaveMode) return s.copy(lightEffects = true, capFps30 = true)
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return s
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        return if (!plugged && pct <= 15) s.copy(lightEffects = true) else s
    }

    fun remove() {
        dismissJob?.cancel()
        dismissJob = null
        current?.let {
            it.cancel()
            runCatching { wm.removeViewImmediate(it) }
        }
        current = null
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
}
