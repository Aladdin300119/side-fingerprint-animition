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
 *  - USER_PRESENT (unlock) ALWAYS plays the effect from the start. A running overlay is replayed in
 *    place ONLY while it is healthy (>= 3 frames drawn and no recent gap); otherwise (never drawn,
 *    too young, lagging) a clean new window is added and the old one removed. Each restart is logged
 *    with its reason.
 *  - SCREEN_ON with the lock screen showing is skipped for plain app overlays: they sit BELOW the
 *    lock screen, so such a window would be hidden anyway (and Samsung would post its "displaying
 *    over other apps" notice for nothing). The accessibility overlay is not affected.
 *
 * Safety: every window has a hard deadline (natural duration + MAX_OVERRUN_MS) and a frame-stall
 * watchdog that replaces a stuck window once. Removing a window cancels its deadline, its watchdog
 * and its frame callbacks, so nothing can leave a frozen frame on screen.
 *
 * Speed: one spare OverlayRoot (view + painter + shaders already built) is kept ready while idle,
 * so showing an effect is just "configure + addView". The window that gets replaced is removed
 * AFTER the new one is added, and logging/power checks never run before the animation starts.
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
    /** Detached, pre-built root ready to be shown. */
    private var spare: OverlayRoot? = null
    private var currentDurationMs = 0
    /** Ends the current run properly: removes the window AND reports completion to the caller. */
    private var currentFinish: (() -> Unit)? = null
    private var dismissJob: Job? = null
    private var stallJob: Job? = null
    private var collectJob: Job? = null
    private var registered = false

    private companion object {
        /** Extra time allowed after the natural duration before the window is force-removed. */
        const val MAX_OVERRUN_MS = 600L
        const val STALL_FIRST_CHECK_MS = 450L
        const val STALL_POLL_MS = 120L
        /** No frame for this long while running = stalled. */
        const val STALL_MS = 400L
    }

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
                    prepareSpare(cached) // idle moment: have the next window ready
                    scope.launch(Dispatchers.Default) { refreshPowerState() } // ready before the next wake
                }
            }
        }
    }

    fun start() {
        if (registered) return
        // These are protected system broadcasts, so EXPORTED cannot be spoofed by other apps.
        ContextCompat.registerReceiver(ctx, receiver, screenFilter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
        collectJob = scope.launch {
            repo.settings.collect {
                cached = it
                prepareSpare(it)
            }
        }
        Diagnostics.init(appCtx)
        Diagnostics.post("[$tag] engine started, pid ${Process.myPid()}")
        scope.launch(Dispatchers.Default) {
            refreshPowerState()
            PainterWarmUp.run() // CPU-only warm-up of the painter code
        }
    }

    fun stop() {
        if (registered) {
            runCatching { ctx.unregisterReceiver(receiver) }
            registered = false
        }
        collectJob?.cancel()
        collectJob = null
        remove()
        spare = null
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

            val done: () -> Unit = { onDone(s) }
            var reason: String? = null
            val running = current
            if (!force && running != null) {
                if (source != TriggerMode.UNLOCK) {
                    note("animation already running, kept it")
                    return@launch
                }
                val frames = running.framesDrawn
                val idle = running.idleMs()
                if (running.isHealthy() && running.restart()) {
                    // Healthy window: replay it in place (no window-manager calls at all).
                    armSafetyNet(running, currentDurationMs)
                    watchStall(running, s, done, retried = false)
                    note("restart: USER_PRESENT replayed the running overlay ($frames frames drawn)")
                    return@launch
                }
                // Not healthy (never drawn, too young, or frames lagging): a clean new window, never a
                // replay inside a window that may be stuck.
                reason = when {
                    frames <= 1 -> "restart: USER_PRESENT, old overlay was never drawn ($frames frames) -> new window"
                    frames < 3 -> "restart: USER_PRESENT, old overlay too young ($frames frames) -> new window"
                    else -> "restart: USER_PRESENT, old overlay lagging ($frames frames, $idle ms since last frame) -> new window"
                }
            }
            show(s, done)
            reason?.let { note(it) } // logged after the window is up, never before
        }
    }

    private fun show(requested: FpSettings, onDone: () -> Unit, retried: Boolean = false) {
        if (needsOverlayPermission && !Settings.canDrawOverlays(ctx)) {
            note("skipped: overlay permission missing"); onDone(); return
        }
        if (ctx.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            note("skipped: not portrait"); onDone(); return
        }
        val s = adapt(requested)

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

        val root = spare?.also { spare = null } ?: OverlayRoot(ctx) // pre-built: no view/painter/shader creation here
        var finished = false
        val finish: () -> Unit = {
            if (!finished) {
                finished = true
                if (current === root) remove() // a stale finish must never remove a newer window
                onDone()
            }
        }
        root.configure(
            s.style, s.colorArgb, radius, s.opacity, s.lightEffects, s.capFps30,
            s.aimDeg, s.spread, s.side, durationMs, hardware, finish
        )
        root.onStats = { stats -> note("done: $stats") }

        val old = current
        current = null
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            current = old
            if (spare == null) spare = root
            note("addView failed: ${e.javaClass.simpleName}")
            onDone(); return
        }
        current = root
        currentDurationMs = durationMs
        currentFinish = finish
        old?.let { detach(it) } // the replaced window goes away AFTER the new one is up
        note("overlay shown (${s.style.label}, ${if (hardware) "gpu" else "cpu"})") // after addView: never delays drawing
        armSafetyNet(root, durationMs)
        watchStall(root, requested, onDone, retried)
    }

    /**
     * Hard deadline: the window is removed at most [MAX_OVERRUN_MS] after its natural duration, even
     * if the end event never comes (frames stalled, window hidden...). Re-armed on every replay.
     */
    private fun armSafetyNet(root: OverlayRoot, durationMs: Int) {
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(durationMs + MAX_OVERRUN_MS)
            if (current === root) {
                note("removed by deadline: ${root.framesDrawn} frames, ${(root.progress * 100).roundToInt()}% done")
                currentFinish?.invoke() ?: remove()
            }
        }
    }

    /**
     * Frame-stall watchdog. If the window stops getting frames (or never draws), replace it ONCE with a
     * clean window; if that one stalls too, only log it and let the deadline clear it.
     */
    private fun watchStall(root: OverlayRoot, settings: FpSettings, onDone: () -> Unit, retried: Boolean) {
        stallJob?.cancel()
        stallJob = scope.launch {
            delay(STALL_FIRST_CHECK_MS)
            while (current === root) {
                val idle = root.idleMs()
                if (idle > STALL_MS) {
                    if (!retried) {
                        note("frames stalled (${root.framesDrawn} frames, $idle ms without a frame) -> new window")
                        show(settings, onDone, retried = true)
                    } else {
                        note("frames stalled again ($idle ms without a frame): the deadline will clear it")
                    }
                    return@launch
                }
                delay(STALL_POLL_MS)
            }
        }
    }

    /** Keeps one detached, fully built root ready (view + painter + shaders for the current style/color). */
    private fun prepareSpare(s: FpSettings?) {
        val settings = s ?: return
        val r = spare ?: OverlayRoot(ctx).also { spare = it }
        r.prewarm(settings.style, settings.colorArgb)
    }

    @Volatile private var powerSave = false
    @Volatile private var lowBattery = false

    /** Reads Battery Saver / battery level. Cheap, but done off the hot path (start and screen off). */
    private fun refreshPowerState() {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        powerSave = pm.isPowerSaveMode
        val i = ctx.registerReceiver(null, batteryFilter)
        if (i == null) { lowBattery = false; return }
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        lowBattery = !plugged && pct <= 15
    }

    /** Smart power rules: Battery Saver -> light + 30 fps; low battery and unplugged -> light. */
    private fun adapt(s: FpSettings): FpSettings = when {
        !s.smartPower -> s
        powerSave -> s.copy(lightEffects = true, capFps30 = true)
        lowBattery -> s.copy(lightEffects = true)
        else -> s
    }

    /** Removes the window (cancelling its frame callbacks) and keeps the detached root as the next spare. */
    private fun detach(root: OverlayRoot) {
        root.cancel() // removes its frame callbacks and drops its end/stats callbacks
        val removed = runCatching { wm.removeViewImmediate(root) }.isSuccess
        if (removed && spare == null) spare = root
    }

    /** Removes the current window and cancels its deadline, watchdog and callbacks. */
    fun remove() {
        dismissJob?.cancel()
        dismissJob = null
        stallJob?.cancel()
        stallJob = null
        current?.let { detach(it) }
        current = null
        currentFinish = null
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
