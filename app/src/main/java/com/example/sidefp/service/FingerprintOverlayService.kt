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
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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

/**
 * Foreground service that listens for SCREEN_ON / USER_PRESENT / SCREEN_OFF and shows a small,
 * non-touchable TYPE_APPLICATION_OVERLAY window only while an animation plays (no permanent window).
 * Settings are cached in memory so an event starts drawing immediately.
 */
class FingerprintOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repo: SettingsRepository
    private lateinit var wm: WindowManager
    private var overlayView: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var dismissJob: Job? = null
    private var receiverRegistered = false

    @Volatile private var cached: FpSettings? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> trigger(TriggerMode.SCREEN_ON, force = false)
                Intent.ACTION_USER_PRESENT -> trigger(TriggerMode.UNLOCK, force = false)
                Intent.ACTION_SCREEN_OFF -> removeOverlay()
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
        scope.launch { repo.settings.collect { cached = it } }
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
        removeOverlay()
        scope.cancel()
        super.onDestroy()
    }

    private fun trigger(source: TriggerMode, force: Boolean, delayMs: Long = 0L) {
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val s = cached ?: repo.settings.first()
            val allowed = force || s.trigger == TriggerMode.BOTH || s.trigger == source
            if (allowed) {
                showOverlay(s) { if (force && !s.serviceEnabled) stopSelf() }
            } else {
                note("ignored: trigger mode is \"${s.trigger.label}\"")
            }
        }
    }

    private fun showOverlay(s: FpSettings, onDone: () -> Unit) {
        if (!Settings.canDrawOverlays(this)) {
            note("skipped: overlay permission missing"); onDone(); return
        }
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            note("skipped: not portrait"); onDone(); return
        }
        removeOverlay()

        val density = resources.displayMetrics.density
        val radius = BASE_RADIUS_DP * density * s.scale
        val (sw, sh) = screenSize()
        val w = min((radius * Fx.EXTENT).roundToInt(), sw)
        val h = min((radius * 2f * Fx.EXTENT).roundToInt(), sh)
        val durationMs = (s.style.baseDurationMs / s.speed).roundToInt()

        val lp = WindowManager.LayoutParams(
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
            y = (s.yFraction * sh - h / 2f).roundToInt()
            title = "FingerprintFx"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        var finished = false
        lateinit var view: ComposeView
        val finish: () -> Unit = {
            if (!finished) {
                finished = true
                removeOverlay()
                onDone()
            }
        }

        val o = OverlayOwner().also { it.start() }
        view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent {
                OverlayContent(s, radius, durationMs) { view.post { finish() } }
            }
        }
        try {
            wm.addView(view, lp)
        } catch (e: Exception) {
            note("addView failed: ${e.javaClass.simpleName}")
            o.destroy(); onDone(); return
        }
        overlayView = view
        owner = o
        note("overlay shown (${s.style.label})") // after addView, so it never delays drawing
        dismissJob = scope.launch { delay(durationMs + 1500L); finish() }
    }

    private fun removeOverlay() {
        dismissJob?.cancel()
        dismissJob = null
        overlayView?.let { runCatching { wm.removeViewImmediate(it) } }
        overlayView = null
        owner?.destroy()
        owner = null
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

    /** Last event/result in the ongoing notification. Runs off the main thread to keep events fast. */
    private fun note(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        scope.launch(Dispatchers.Default) {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification("$t  $msg"))
        }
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
private fun OverlayContent(s: FpSettings, radiusPx: Float, durationMs: Int, onFinished: () -> Unit) {
    val progress = rememberAnimationProgress(Unit, durationMs, loop = false, lowPower = s.lowPower, onFinished = onFinished)
    FingerprintCanvas(
        Modifier.fillMaxSize(), s.style, Color(s.colorArgb), radiusPx,
        s.opacity, s.lowPower, 0.5f, s.side, progress
    )
}
