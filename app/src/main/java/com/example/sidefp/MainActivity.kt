package com.example.sidefp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.ui.FpTheme
import com.example.sidefp.ui.MainScreen
import com.example.sidefp.ui.SettingsViewModel

class MainActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FpTheme { MainScreen(vm) } }
    }

    override fun onResume() {
        super.onResume()
        // Foreground start is always allowed: revive the service if the OEM killed it.
        vm.refreshServiceFlag { enabled -> if (enabled) FingerprintOverlayService.start(this) }
    }
}
