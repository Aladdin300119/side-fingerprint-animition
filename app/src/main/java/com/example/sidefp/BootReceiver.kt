package com.example.sidefp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.sidefp.data.SettingsRepository
import com.example.sidefp.service.FingerprintOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Restarts the service after reboot if the user left it enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (SettingsRepository(app).settings.first().serviceEnabled) {
                    FingerprintOverlayService.start(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
