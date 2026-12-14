package com.example.sidefp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.sidefp.MainActivity
import com.example.sidefp.R
import com.example.sidefp.anim.BASE_RADIUS_DP
import com.example.sidefp.anim.FingerprintCanvas
import com.example.sidefp.anim.Fx
import com.example.sidefp.anim.rememberAnimationProgress
import com.example.sidefp.data.EdgeSide
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.SettingsRepository
import com.example.sidefp.data.TriggerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** One animation run, handed to the (already attached) overlay composition. */
private class PlayRequest(
    val id: Long,
    val s: FpSettings,
    val radiusPx: Float,
    val durationMs: Int,
    val onFinished: () -> Unit
)

/** A pre-built overlay window: view + lifecycle owner + the state that starts animations. */
private class Host(
    val view: ComposeView,
    val owner: OverlayOwner,
    val request: MutableState<PlayRequest?>,
    var lp: WindowManager.LayoutParams
)

/**
 * Foreground service that listens for SCREEN_ON / USER_PRESENT / SCREEN_OFF.
 *
 * Pre-warming: the ComposeView is created, attached to the WindowManager and composed ONCE, then
 * kept INVISIBLE. A trigger only flips it to VISIBLE and sets a request, so the first frame is
 * drawn almost instantly (no view inflation / composition setup / window creation on the hot path).
 */
class FingerprintOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repo: SettingsRepository
    private lateinit var wm: WindowManager
    private var host: Host? = null
    private var dismissJob: Job? = null
    private var receiverRegistered = false
    private var lastId = 0L

    /** Latest settings, kept in memory so an event never waits for a disk read. */
    @Volatile private var cached: FpSettings? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    note("SCREEN_ON received")
                    trigger(TriggerMode.SCREEN_ON, force = false)
                }
                Intent.ACTION_USER_PRESENT -> {
                    note("USER_PRESENT (unlock) received")
                    trigger(TriggerMode.UNLOCK, force = false)
                }
                Intent.ACTION_SCREEN_OFF -> stopPlaying()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        repo = SettingsRepository(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
        scope.launch {
            repo.settings.collect { s ->
                cached = s
                onSettingsChanged(s)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A null intent means the system re-created the service after the process was killed.
        if (intent == null) note("service restarted by system (process was killed)")
        when (intent?.action) {
            ACTION_STOP -> scope.launch {
                repo.setServiceEnabled(false)
                stopSelf()
            }
            ACTION_PREVIEW -> trigger(
                TriggerMode.BOTH, force = true,
                delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L)
            )
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        note("app removed from recents, service still alive")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            unregisterReceiver(receiver)
            receiverRegistered = false
        }
        dismissJob?.cancel()
        destroyHost()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- triggers

    private fun trigger(source: TriggerMode, force: Boolean, delayMs: Long = 0L) {
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val s = cached ?: repo.settings.first()
            val allowed = force || s.trigger == TriggerMode.BOTH || s.trigger == source
            if (allowed) {
                // Self-heal only when the keyguard is not expected to hide overlays.
                play(s, heal = force || source == TriggerMode.UNLOCK) {
                    if (force && !s.serviceEnabled) stopSelf()
                }
            } else {
                note("ignored: trigger mode is \"${s.trigger.label}\"")
            }
        }
    }

    /** Keeps the warm window in sync with settings while idle (or drops it if pre-warm is off). */
    private fun onSettingsChanged(s: FpSettings) {
        val h = host
        if (s.prewarm) {
            if (isPortrait() && Settings.canDrawOverlays(this)) {
                val ready = ensureHost(s) ?: return
                if (ready.request.value == null) syncLayout(ready, s)
            }
        } else if (h != null && h.request.value == null) {
            destroyHost()
        }
    }

    // ---------------------------------------------------------------- overlay

    private fun play(s: FpSettings, heal: Boolean, retried: Boolean = false, onDone: () -> Unit) {
        if (!Settings.canDrawOverlays(this)) {
            note("skipped: overlay permission missing"); onDone(); return
        }
        if (!isPortrait()) {
            note("skipped: not portrait"); onDone(); return
        }
        val h = ensureHost(s) ?: run { onDone(); return }
        syncLayout(h, s)

        dismissJob?.cancel()
        val id = ++lastId
        val durationMs = (s.style.baseDurationMs / s.speed).roundToInt()
        var finished = false
        val finish: () -> Unit = {
            // The id check ignores a stale finish from a run that was already replaced.
            if (!finished && h.request.value?.id == id) {
                finished = true
                stopPlaying()
                onDone()
            }
        }
        h.request.value = PlayRequest(id, s, radiusOf(s), durationMs) { h.view.post { finish() } }
        h.view.visibility = View.VISIBLE
        note("overlay shown (${s.style.label})")
        if (heal && !retried) {
            // If the warm window went stale (OEM hid/detached it), rebuild it fresh and replay once.
            h.view.postDelayed({
                val stale = !h.view.isAttachedToWindow || h.view.windowVisibility != View.VISIBLE
                if (host === h && h.request.value?.id == id && stale) {
                    note("warm window was stale, rebuilding")
                    destroyHost()
                    play(s, heal, retried = true, onDone = onDone)
                }
            }, 250L)
        }
        // Safety net in case the animation callback never fires.
        dismissJob = scope.launch { delay(durationMs + 1500L); finish() }
    }

    /** Hides the animation. The window stays attached (warm) unless pre-warm is disabled. */
    private fun stopPlaying() {
        dismissJob?.cancel()
        dismissJob = null
        host?.let {
            it.request.value = null
            it.view.visibility = View.INVISIBLE
        }
        if (cached?.prewarm == false) destroyHost()
    }

    private fun ensureHost(s: FpSettings): Host? {
        host?.let { return it }
        if (!Settings.canDrawOverlays(this)) return null
        val lp = layoutFor(s)
        val o = OverlayOwner().also { it.start() }
        val request = mutableStateOf<PlayRequest?>(null)
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { OverlayContent(request) }
            visibility = View.INVISIBLE
        }
        return try {
            wm.addView(view, lp)
            Host(view, o, request, lp).also { host = it }
        } catch (e: Exception) {
            note("addView failed: ${e.javaClass.simpleName}")
            o.destroy()
            null
        }
    }

    private fun destroyHost() {
        host?.let {
            runCatching { wm.removeViewImmediate(it.view) }
            it.owner.destroy()
        }
        host = null
    }

    private fun syncLayout(h: Host, s: FpSettings) {
        if (!isPortrait()) return
        val n = layoutFor(s)
        val o = h.lp
        if (n.width != o.width || n.height != o.height || n.x != o.x || n.y != o.y || n.gravity != o.gravity) {
            h.lp = n
            runCatching { wm.updateViewLayout(h.view, n) }
        }
    }

    private fun radiusOf(s: FpSettings) = BASE_RADIUS_DP * resources.displayMetrics.density * s.scale

    private fun isPortrait() = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    private fun layoutFor(s: FpSettings): WindowManager.LayoutParams {
        val radius = radiusOf(s)
        val (sw, sh) = screenSize()
        val w = min((radius * Fx.EXTENT).roundToInt(), sw)
        val h = min((radius * 2f * Fx.EXTENT).roundToInt(), sh)
        return WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (s.side == EdgeSide.LEFT) Gravity.START else Gravity.END)
            x = 0
            y = (s.yFraction * sh - h / 2f).roundToInt() // window centre == calibrated Y
            title = "FingerprintFx"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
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

    // ---------------------------------------------------------------- notification

    /** Shows the last event/result in the ongoing notification (on-phone diagnostics). */
    private fun note(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification("$t  $msg"))
    }

    private fun buildNotification(text: String = getString(R.string.notif_text)): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, FingerprintOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_stop), stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL = "fp_effects"
        private const val NOTIF_ID = 42
        const val ACTION_STOP = "com.example.sidefp.STOP"
        const val ACTION_PREVIEW = "com.example.sidefp.PREVIEW"
        const val EXTRA_DELAY_MS = "delay_ms"

        private fun intent(c: Context) = Intent(c, FingerprintOverlayService::class.java)
        fun start(c: Context) { ContextCompat.startForegroundService(c, intent(c)) }
        fun stop(c: Context) { c.stopService(intent(c)) }
        fun preview(c: Context, delayMs: Long = 0L) {
            ContextCompat.startForegroundService(
                c, intent(c).setAction(ACTION_PREVIEW).putExtra(EXTRA_DELAY_MS, delayMs)
            )
        }
    }
}

@Composable
private fun OverlayContent(request: State<PlayRequest?>) {
    val r = request.value ?: return // idle: composes to nothing, no frames, no GPU work
    key(r.id) {
        val progress = rememberAnimationProgress(
            r.id, r.durationMs, loop = false, lowPower = r.s.lowPower, onFinished = r.onFinished
        )
        FingerprintCanvas(
            Modifier.fillMaxSize(), r.s.style, Color(r.s.colorArgb), r.radiusPx,
            r.s.opacity, r.s.lowPower, 0.5f, r.s.side, progress
        )
    }
}
