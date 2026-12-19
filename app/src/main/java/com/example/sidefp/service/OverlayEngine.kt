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
import android.os.SystemClock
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Screen-event listening + overlay drawing, shared by the foreground service
 * (TYPE_APPLICATION_OVERLAY) and the accessibility service (TYPE_ACCESSIBILITY_OVERLAY).
 * Must be used from the main thread.
 *
 * Event rules:
 *  - USER_PRESENT (unlock) ALWAYS plays the effect from the start. When it arrives within 500 ms of
 *    SCREEN_ON, a 150 ms pause precedes the window-manager calls (lock-screen teardown race). A running overlay is replayed in
 *    place ONLY while it is healthy (>= 3 frames drawn and no recent gap); otherwise (never drawn,
 *    too young, lagging) a clean new window is added and the old one removed. Each restart is logged
 *    with its reason.
 *  - SCREEN_ON with the lock screen showing is skipped for plain app overlays: they sit BELOW the
 *    lock screen, so such a window would be hidden anyway (and Samsung would post its "displaying
 *    over other apps" notice for nothing). The accessibility overlay is not affected.
 *
 * Safety:
 *  - every window has a hard deadline (natural duration + MAX_OVERRUN_MS);
 *  - a frame-stall watchdog. A stall within 2 s after USER_PRESENT is NEVER answered with another
 *    window (every replacement costs window-manager calls during the lock-screen animation and made
 *    things worse): it is only logged and the window is cleared soon. Other stalls are replaced once. A watchdog poll that itself wakes up late means the main thread
 *    was blocked, so it is not counted as a stall;
 *  - removing a window cancels its deadline, its watchdog and its frame callbacks.
 *
 * Renderer (accessibility engine only): RenderPolicy stays as is (GPU only while the app UI is
 * visible, CPU otherwise). On top of it, when a CPU window stalls, the next accessibility windows
 * try the GPU for GPU_TRIAL_MS; if a GPU window stalls too, the GPU is banned for GPU_BAN_MS and the
 * CPU is used again. A GPU window that completes keeps the GPU preferred. Every switch is logged.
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
    private var soundManager: SoundManager? = null

    @Volatile private var cached: FpSettings? = null
    private var current: OverlayRoot? = null
    /** Detached, pre-built root ready to be shown. */
    private var spare: OverlayRoot? = null
    private var currentDurationMs = 0
    private var currentHardware = false
    /** elapsedRealtime of the hard deadline of the current window. */
    private var deadlineAt = 0L
    /** Ends the current run properly: removes the window AND reports completion to the caller. */
    private var currentFinish: (() -> Unit)? = null
    private var dismissJob: Job? = null
    private var stallJob: Job? = null
    private var collectJob: Job? = null
    private var registered = false

    /** elapsedRealtime of the last USER_PRESENT this engine handled (0 = none yet). */
    private var lastUnlockAt = 0L
    /** uptimeMillis of the last ACTION_SCREEN_ON (0 = none yet). */
    private var lastScreenOnMs = 0L
    private var soundPlayedForSession = false
    private var soundPendingForSession = false
    private var soundSessionId = 0L
    private var soundEligibleAtElapsed = 0L
    private var lastSoundAtElapsed = 0L

    private companion object {
        /** Extra time allowed after the natural duration before the window is force-removed. */
        const val MAX_OVERRUN_MS = 600L
        const val STALL_FIRST_CHECK_MS = 450L
        const val STALL_POLL_MS = 120L
        /** No frame for this long while running = stalled. */
        const val STALL_MS = 400L
        /** A poll that wakes up this much later than planned means the main thread was blocked. */
        const val POLL_LATE_MS = 250L
        /** A stall that happens within this time after USER_PRESENT never triggers a replacement window. */
        const val NEAR_UNLOCK_MS = 2000L
        /** USER_PRESENT arriving this soon after SCREEN_ON means the lock screen is still being torn down. */
        const val UNLOCK_AFTER_WAKE_MS = 500L
        /** Pause before touching the window manager in that case (lock-screen teardown race, seen on the A16 4G). */
        const val UNLOCK_RACE_DELAY_MS = 150L
        /** A stalled unlock window is cleared after at most this long. */
        const val SHORT_CLEAR_MS = 700L
        const val SOUND_COOLDOWN_MS = 750L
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
                    lastScreenOnMs = SystemClock.uptimeMillis()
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
        RenderPolicy.load(appCtx)
        collectJob = scope.launch {
            repo.settings.collect { applySettings(it) }
        }
        Diagnostics.init(appCtx)
        Diagnostics.post("[$tag] engine started, pid ${Process.myPid()}")
        scope.launch(Dispatchers.Default) {
            refreshPowerState()
            PainterWarmUp.run() // CPU-only warm-up of the painter code
        }
    }

    private fun applySettings(settings: FpSettings) {
        val previous = cached
        cached = settings
        if (settings.soundEnabled && soundManager == null) {
            soundManager = SoundManager(appCtx) // preload while idle, not on the first-frame callback
        } else if (!settings.soundEnabled) {
            soundManager?.cancelPending()
        }
        prepareSpare(settings)

        val reloadAffectsOverlay = previous != null && (
            previous.soundEnabled != settings.soundEnabled ||
            previous.trigger != settings.trigger ||
            previous.lightEffects != settings.lightEffects ||
            previous.capFps30 != settings.capFps30 ||
            previous.smartPower != settings.smartPower ||
            previous.style != settings.style ||
            previous.speed != settings.speed
        )
        if (reloadAffectsOverlay) {
            soundSessionId++
            soundPendingForSession = false
            soundPlayedForSession = false
            if (current != null) {
                val canRearm = !suppressed()
                note("settings changed: re-arming active overlay with latest config")
                remove()
                if (canRearm) trigger(TriggerMode.BOTH, true, 0L) {}
            }
        }
    }

    /** Explicit refresh from the foreground service; DataStore collection remains the source of truth. */
    fun reloadSettings() {
        scope.launch { applySettings(repo.settings.first()) }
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
        soundManager?.release()
        soundManager = null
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
            // Start SoundPool preloading before preview delay so the first drawn frame does not
            // race a cold asynchronous sample load.
            val beforeDelay = cached ?: repo.settings.first()
            if (beforeDelay.soundEnabled && soundManager == null) {
                soundManager = SoundManager(appCtx)
            }
            if (delayMs > 0L) delay(delayMs)
            if (!force && source == TriggerMode.UNLOCK) lastUnlockAt = SystemClock.elapsedRealtime()

            if (!force && source == TriggerMode.SCREEN_ON && isAppOverlay && keyguard.isKeyguardLocked) {
                note("wake skipped: lock screen hides app overlays")
                return@launch
            }
            val s = cached ?: repo.settings.first()
            if (s.soundEnabled && soundManager == null) {
                soundManager = SoundManager(appCtx) // cover a preview arriving before the settings collector emits
            }
            val allowed = force || (s.enabled && (s.trigger == TriggerMode.BOTH || s.trigger == source))
            if (!allowed) {
                note(if (!s.enabled) "ignored: effects are switched off" else "ignored: trigger mode is ${s.trigger.name}")
                return@launch
            }

            // Unlock arriving within 500 ms of the wake: wait before either replaying or
            // showing a window, so both paths respect the lock-screen teardown race.
            if (!force && source == TriggerMode.UNLOCK &&
                SystemClock.uptimeMillis() - lastScreenOnMs < UNLOCK_AFTER_WAKE_MS
            ) {
                delay(UNLOCK_RACE_DELAY_MS)
            }

            val done: () -> Unit = { onDone(s) }
            var reason: String? = null
            val running = current
            if (!force && running != null && source != TriggerMode.UNLOCK) {
                note("animation already running, kept it")
                return@launch
            }

            // A sound session begins only for an accepted preview/unlock run. Playback is
            // still deferred until the view reports its first actually drawn frame.
            soundSessionId++
            soundPlayedForSession = false
            soundPendingForSession = false
            soundEligibleAtElapsed = SystemClock.elapsedRealtime()

            if (!force && running != null) {
                val frames = running.framesDrawn
                val idle = running.idleMs()
                running.onFirstFrameDrawn = { playFirstFrameSound(s) }
                if (running.isHealthy() && running.restart()) {
                    armSafetyNet(running, currentDurationMs)
                    watchStall(running, s, done, retried = false)
                    note("restart: USER_PRESENT replayed the running overlay ($frames frames drawn)")
                    return@launch
                }
                running.onFirstFrameDrawn = null
                reason = when {
                    frames <= 1 -> "restart: USER_PRESENT, old overlay was never drawn ($frames frames) -> new window"
                    frames < 3 -> "restart: USER_PRESENT, old overlay too young ($frames frames) -> new window"
                    else -> "restart: USER_PRESENT, old overlay lagging ($frames frames, $idle ms since last frame) -> new window"
                }
            }
            show(s, done)
        }
    }

    private fun show(
        requested: FpSettings,
        onDone: () -> Unit,
        retried: Boolean = false,
        allowSound: Boolean = true
    ) {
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

        // Accessibility windows use the persisted GPU preference immediately after the first CPU stall.
        val hardware = RenderPolicy.useHardware(forAccessibility = !isAppOverlay)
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
        root.onFirstFrameDrawn = if (allowSound) ({ playFirstFrameSound(requested) }) else null
        root.onStats = { stats ->
            note("done: $stats")
            // Successful GPU frames retain the persisted accessibility GPU preference.
            if (hardware && !isAppOverlay) {
                RenderPolicy.setPreferGpuForA11y(appCtx, true)
            }
        }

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
        currentHardware = hardware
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
        deadlineAt = SystemClock.elapsedRealtime() + durationMs + MAX_OVERRUN_MS
        scheduleClear(root, durationMs + MAX_OVERRUN_MS, "removed by deadline")
    }

    /** Clears a stalled window sooner. Only ever SHORTENS the deadline, never extends it. */
    private fun shortenDeadline(root: OverlayRoot, maxRemainingMs: Long) {
        val remaining = deadlineAt - SystemClock.elapsedRealtime()
        val wait = max(0L, min(maxRemainingMs, remaining))
        deadlineAt = SystemClock.elapsedRealtime() + wait
        scheduleClear(root, wait, "removed after stall")
    }

    private fun scheduleClear(root: OverlayRoot, afterMs: Long, why: String) {
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(afterMs)
            if (current === root) {
                note("$why: ${root.framesDrawn} frames, ${(root.progress * 100).roundToInt()}% done")
                currentFinish?.invoke() ?: remove()
            }
        }
    }

    /**
     * Frame-stall watchdog (see class comment for the rules). A poll that wakes up much later than
     * planned means the main thread itself was blocked (frames could not be drawn either), so that
     * round is skipped instead of being counted as a stalled window.
     */
    private fun watchStall(root: OverlayRoot, settings: FpSettings, onDone: () -> Unit, retried: Boolean) {
        stallJob?.cancel()
        stallJob = scope.launch {
            delay(STALL_FIRST_CHECK_MS)
            var lastPoll = SystemClock.uptimeMillis()
            while (current === root) {
                val t = SystemClock.uptimeMillis()
                val lateBy = t - lastPoll - STALL_POLL_MS
                lastPoll = t
                if (lateBy <= POLL_LATE_MS) {
                    val idle = root.idleMs()
                    if (idle > STALL_MS) {
                        onStall(root, settings, onDone, retried, idle)
                        return@launch
                    }
                }
                delay(STALL_POLL_MS)
            }
        }
    }

    private fun onStall(root: OverlayRoot, settings: FpSettings, onDone: () -> Unit, retried: Boolean, idle: Long) {
        val frames = root.framesDrawn
        val now = SystemClock.elapsedRealtime()

        // A first accessibility CPU stall permanently promotes subsequent a11y windows to GPU.
        // Do not clear this preference on a later GPU stall: the A16 4G repeatedly stalls on CPU.
        if (!isAppOverlay && !currentHardware && !RenderPolicy.uiVisible) {
            RenderPolicy.setPreferGpuForA11y(appCtx, true)
            note("renderer: accessibility CPU stalled -> GPU preference persisted for subsequent a11y windows")
        } else if (!isAppOverlay && currentHardware) {
            note("renderer: accessibility GPU window stalled; persisted GPU preference retained")
        }

        // Any queued sound belongs to the stalled frame session and must not play during/after
        // stall handling or its removal deadline.
        soundSessionId++
        soundPendingForSession = false
        soundManager?.cancelPending()

        // A stall in the same moment as the unlock is never answered with another window: every
        // add/remove call during the lock-screen animation only makes it worse. Log it, clear it soon.
        val sinceUnlock = if (lastUnlockAt != 0L) now - lastUnlockAt else Long.MAX_VALUE
        if (sinceUnlock < NEAR_UNLOCK_MS || retried) {
            val why = if (sinceUnlock < NEAR_UNLOCK_MS) "$sinceUnlock ms after USER_PRESENT" else "already replaced once"
            note("frames stalled ($frames frames, $idle ms without a frame): not replacing ($why); clearing it soon")
            shortenDeadline(root, SHORT_CLEAR_MS)
            return
        }
        note("frames stalled ($frames frames, $idle ms without a frame) -> new window")
        show(settings, onDone, retried = true, allowSound = false)
    }

    /** Called only after OverlayAnimationView has drawn its first actual frame. */
    private fun playFirstFrameSound(settings: FpSettings) {
        note("first frame drawn: soundEnabled=" + settings.soundEnabled)
        if (!settings.soundEnabled || soundPlayedForSession || soundPendingForSession) return
        val now = SystemClock.elapsedRealtime()
        if (now < soundEligibleAtElapsed) {
            note("sound skipped: preview delay has not elapsed")
            return
        }
        if (now - lastSoundAtElapsed < SOUND_COOLDOWN_MS) {
            note("sound skipped: cooldown active")
            return
        }
        val manager = soundManager ?: run {
            note("sound unavailable: manager was not preloaded")
            return
        }
        val session = soundSessionId
        soundPendingForSession = true
        manager.playWhenReady(
            settings.style,
            isValid = {
                session == soundSessionId && soundPendingForSession &&
                    !soundPlayedForSession && settings.soundEnabled
            },
            onResult = { started ->
                if (session == soundSessionId) {
                    soundPendingForSession = false
                    if (started) {
                        soundPlayedForSession = true
                        lastSoundAtElapsed = SystemClock.elapsedRealtime()
                    }
                    note("first-frame sound result: started=" + started + " session=" + session)
                }
            }
        )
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
        soundSessionId++
        soundPendingForSession = false
        soundManager?.cancelPending()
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
