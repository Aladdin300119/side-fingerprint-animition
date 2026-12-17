package com.example.sidefp.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.example.sidefp.anim.BASE_RADIUS_DP
import com.example.sidefp.anim.Fx
import com.example.sidefp.anim.OverlayRoot
import com.example.sidefp.anim.PainterWarmUp
import com.example.sidefp.anim.RenderPolicy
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
 *
 * Event rules:
 *  - USER_PRESENT (unlock) ALWAYS plays the effect from the start: a running overlay is replayed in
 *    place when it is really being drawn, otherwise (it was added behind the lock screen and never
 *    drawn) it is replaced by a fresh window. Every restart is logged with its reason.
 *  - SCREEN_ON with the lock screen showing is skipped for plain app overlays: they sit BELOW the
 *    lock screen, so such a window would be hidden anyway (and Samsung would post its "displaying
 *    over other apps" notice for nothing). The accessibility overlay is not affected.
 */
class OverlayEngine(
    private val ctx: Context,
    private val windowType: Int,
    private val needsOverlayPermission: Boolean,
    private val scope: CoroutineScope,
    private val suppressed: () -> Boolean = { false },
    private val note: (String) -> Unit
) {
    private val appCtx = ctx.applicationContext
    private val tag = if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) "a11y" else "svc"
    /** Plain app overlays sit BELOW the lock screen: while it is showing they are hidden and never drawn. */
    private val isAppOverlay = windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val repo = SettingsRepository(ctx)
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile private var cached: FpSettings? = null
    private var current: OverlayRoot? = null
    private var currentDurationMs = 0
    private var dismissJob: Job? = null
    private var collectJob: Job? = null
    private var registered = false

    private val screenFilter = IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_USER_PRESENT)
    }
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    logEvent("SCREEN_ON")
                    trigger(TriggerMode.SCREEN_ON, false, 0L) {}
                }
                Intent.ACTION_USER_PRESENT -> {
                    logEvent("USER_PRESENT")
                    trigger(TriggerMode.UNLOCK, false, 0L) {}
                }
                Intent.ACTION_SCREEN_OFF -> {
                    logEvent("SCREEN_OFF")
                    remove()
                }
            }
        }
    }

    fun start() {
        if (registered) return
        // These are protected system broadcasts, so EXPORTED cannot be spoofed by other apps.
        ContextCompat.registerReceiver(ctx, receiver, screenFilter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
        collectJob = scope.launch { repo.settings.collect { cached = it } }
        Diagnostics.init(appCtx)
        Diagnostics.post("[$tag] engine started, pid ${Process.myPid()}")
        scope.launch(Dispatchers.Default) { PainterWarmUp.run() } // CPU-only warm-up of the painter code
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

    /** Raw broadcast log (persisted, so it survives a process death). Only the engine that acts logs it. */
    private fun logEvent(name: String) {
        if (!suppressed()) Diagnostics.post("[$tag] $name")
    }

    /** Test run: ignores trigger mode. [onDone] gets the settings that were used. */
    fun preview(delayMs: Long, onDone: (FpSettings) -> Unit) = trigger(TriggerMode.BOTH, true, delayMs, onDone)

    private fun trigger(source: TriggerMode, force: Boolean, delayMs: Long, onDone: (FpSettings) -> Unit) {
        if (!force && suppressed()) return // the other engine (accessibility) handles it
        scope.launch {
            if (delayMs > 0L) delay(delayMs)

            if (!force && source == TriggerMode.SCREEN_ON && isAppOverlay && keyguard.isKeyguardLocked) {
                note("wake skipped: lock screen hides app overlays")
                return@launch
            }
            val s = cached ?: repo.settings.first()
            val allowed = force || (s.enabled && (s.trigger == TriggerMode.BOTH || s.trigger == source))
            if (!allowed) {
                note(if (!s.enabled) "ignored: effects are switched off" else "ignored: trigger mode is ${s.trigger.name}")
                return@launch
            }

            val running = current
            if (!force && running != null) {
                if (source != TriggerMode.UNLOCK) {
                    note("animation already running, kept it")
                    return@launch
                }
                // Unlock: always replay from the start.
                val frames = running.framesDrawn
                val pct = (running.progress * 100).roundToInt()
                if (frames >= 3 && running.restart()) {
                    note("restart: USER_PRESENT replayed the running overlay ($pct% done, $frames frames)")
                    armSafetyNet(running, currentDurationMs)
                    return@launch
                }
                note("restart: USER_PRESENT, old overlay was never drawn ($frames frames) -> new window")
                // falls through: show() removes the old window and adds a fresh one
            }
            show(s) { onDone(s) }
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

        // GPU only while our UI is on screen, CPU (software window) in the background: see RenderPolicy.
        val hardware = RenderPolicy.useHardware()
        // Window flags: never focusable or touchable (a pure visual layer), laid out against the real
        // screen (not the system bars). The type decides the z-order: app overlays are above apps and
        // the launcher but BELOW the lock screen; accessibility overlays are not.
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (hardware) flags = flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        val lp = WindowManager.LayoutParams(w, h, windowType, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or (if (s.side == EdgeSide.LEFT) Gravity.START else Gravity.END)
            x = 0
            y = (s.yFraction * sh - h / 2f).roundToInt()
            title = "FingerprintFx"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0 // never shift the window for status/navigation bars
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
        val root = OverlayRoot(ctx)
        root.configure(
            s.style, s.colorArgb, radius, s.opacity, s.lightEffects, s.capFps30,
            s.aimDeg, s.spread, s.side, durationMs, hardware, finish
        )
        root.onStats = { stats -> note("done: $stats") }
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            note("addView failed: ${e.javaClass.simpleName}")
            onDone(); return
        }
        current = root
        currentDurationMs = durationMs
        note("overlay shown (${s.style.label}, ${if (hardware) "gpu" else "cpu"})") // after addView: never delays drawing
        armSafetyNet(root, durationMs)
        // Tells us for certain whether the window is being drawn at all.
        scope.launch {
            delay(900)
            if (current === root && root.framesDrawn == 0) note("window not drawing 0.9 s after it was added (hidden?)")
        }
    }

    /** (Re)arms the removal timer. A slow device may stretch a run, so it is generous. */
    private fun armSafetyNet(root: OverlayRoot, durationMs: Int) {
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(durationMs * 3L + 6000L)
            if (current === root) remove()
        }
    }

    /** Smart power rules: Battery Saver -> light + 30 fps; low battery and unplugged -> light. */
    private fun adapt(s: FpSettings): FpSettings {
        if (!s.smartPower) return s
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isPowerSaveMode) return s.copy(lightEffects = true, capFps30 = true)
        val i = ctx.registerReceiver(null, batteryFilter) ?: return s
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
