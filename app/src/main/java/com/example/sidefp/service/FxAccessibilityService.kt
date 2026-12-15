package com.example.sidefp.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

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
    }

    fun preview(delayMs: Long) {
        engine?.preview(delayMs) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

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
    }
}
