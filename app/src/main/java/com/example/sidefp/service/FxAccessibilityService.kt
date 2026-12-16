package com.example.sidefp.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.example.sidefp.anim.RenderPolicy
import com.example.sidefp.data.SettingsRepository

/**
 * Optional, more robust host for the overlay. The system itself binds and keeps accessibility
 * services alive (OEM task killers rarely stop them), and TYPE_ACCESSIBILITY_OVERLAY windows need
 * no SYSTEM_ALERT_WINDOW grant and are drawn above many lock screens. It declares no event types
 * and no window-content access: it never reads the screen.
 */
class FxAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: OverlayEngine? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        engine = OverlayEngine(
            ctx = this,
            windowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            needsOverlayPermission = false,
            scope = scope,
            note = { Diagnostics.post("[a11y] $it") }
        ).also { it.start() }
        Diagnostics.post("[a11y] service connected")
        // Keeps the process warm and the status notification visible (also after a reboot).
        scope.launch {
            if (SettingsRepository(this@FxAccessibilityService).settings.first().enabled) {
                FingerprintOverlayService.start(this@FxAccessibilityService)
            }
        }
        if (awaitingReturn) {
            // The user just enabled us from the setup guide: bring the app back to the front.
            awaitingReturn = false
            runCatching {
                startActivity(
                    Intent(this, com.example.sidefp.MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
    }

    fun preview(delayMs: Long) {
        engine?.preview(delayMs) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onTrimMemory(level: Int) {
        RenderPolicy.onTrim(level)
        super.onTrimMemory(level)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance === this) instance = null
        engine?.stop()
        engine = null
        scope.cancel()
    }

    companion object {
        @Volatile var instance: FxAccessibilityService? = null
        val running: Boolean get() = instance != null

        /** Set by the setup guide right before opening system settings. */
        @Volatile var awaitingReturn = false

        /** True when the service is connected or switched on in system settings. */
        fun isEnabled(ctx: Context): Boolean {
            if (running) return true
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            val me = ComponentName(ctx, FxAccessibilityService::class.java)
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
