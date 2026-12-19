package com.example.sidefp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.sidefp.MainActivity
import com.example.sidefp.R
import com.example.sidefp.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service: status notification + a warm, high-priority process. It also draws when the
 * accessibility service is not connected (needs "Display over other apps"); while the accessibility
 * service IS connected this engine steps aside so wake/unlock never plays two overlays.
 * START_STICKY + onTaskRemoved keep it alive; settings are cached inside the engine.
 */
class FingerprintOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var engine: OverlayEngine
    private lateinit var nm: NotificationManager
    private lateinit var builder: NotificationCompat.Builder

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        // Built once: the PendingIntents, labels and flags never change, only the text does.
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, FingerprintOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_title))
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_stop), stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(getString(R.string.notif_text)),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        engine = OverlayEngine(
            ctx = this,
            windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            needsOverlayPermission = true,
            scope = scope,
            suppressed = { FxAccessibilityService.running },
            note = ::note
        ).also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A null intent means the system re-created the service after the process was killed.
        if (intent == null) note("service restarted by system (process was killed)")
        when (intent?.action) {
            ACTION_STOP -> scope.launch {
                SettingsRepository(this@FingerprintOverlayService).setEffectsEnabled(false)
                stopSelf()
            }
            ACTION_PREVIEW -> engine.preview(intent.getLongExtra(EXTRA_DELAY_MS, 0L)) { s ->
                if (!s.enabled) stopSelf()
            }
            ACTION_RELOAD -> engine.reloadSettings()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        note("app removed from recents, service still alive")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        engine.stop()
        scope.cancel()
        super.onDestroy()
    }

    /** Updates the app's "last event" line and the ongoing notification (off the main thread). */
    private fun note(msg: String) {
        Diagnostics.post(msg)
        val ts = System.currentTimeMillis()
        scope.launch(Dispatchers.Default) {
            nm.notify(NOTIF_ID, buildNotification(Diagnostics.format(ts, msg)))
        }
    }

    /** The shared builder is mutated, so access is serialized. */
    private fun buildNotification(text: String): Notification =
        synchronized(builder) { builder.setContentText(text).build() }

    companion object {
        private const val CHANNEL = "fp_effects"
        private const val NOTIF_ID = 42
        const val ACTION_STOP = "com.example.sidefp.STOP"
        const val ACTION_PREVIEW = "com.example.sidefp.PREVIEW"
        const val ACTION_RELOAD = "com.example.sidefp.RELOAD"
        const val EXTRA_DELAY_MS = "delay_ms"

        private fun intent(c: Context) = Intent(c, FingerprintOverlayService::class.java)

        /** Never throws: some OEMs refuse background starts. */
        fun start(c: Context) { runCatching { ContextCompat.startForegroundService(c, intent(c)) } }
        fun stop(c: Context) { c.stopService(intent(c)) }

        /** Refreshes the running foreground engine after persisted settings change. */
        fun reload(c: Context) {
            runCatching {
                ContextCompat.startForegroundService(c, intent(c).setAction(ACTION_RELOAD))
            }
        }

        /** Uses the accessibility service if it is connected, otherwise the foreground service. */
        fun preview(c: Context, delayMs: Long = 0L) {
            val a11y = FxAccessibilityService.instance
            if (a11y != null) {
                a11y.preview(delayMs)
            } else {
                runCatching {
                    ContextCompat.startForegroundService(
                        c, intent(c).setAction(ACTION_PREVIEW).putExtra(EXTRA_DELAY_MS, delayMs)
                    )
                }
            }
        }
    }
}
