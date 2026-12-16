package com.example.sidefp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.sidefp.data.SettingsRepository
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.service.FxAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Restarts the service after reboot if the user left it enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Effects on => run the foreground service (status notification + warm process),
                // whether the accessibility service or the overlay permission does the drawing.
                if (SettingsRepository(app).settings.first().enabled) {
                    FingerprintOverlayService.start(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
