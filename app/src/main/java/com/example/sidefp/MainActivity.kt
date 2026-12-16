package com.example.sidefp

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sidefp.anim.RenderPolicy
import com.example.sidefp.data.ThemeMode
import com.example.sidefp.service.Diagnostics
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.ui.FpTheme
import com.example.sidefp.ui.MainScreen
import com.example.sidefp.ui.SettingsViewModel
import com.example.sidefp.ui.resolveDark

class MainActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Diagnostics.init(this)
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            val mode = s?.themeMode ?: ThemeMode.SYSTEM
            val dynamic = s?.dynamicColor ?: true
            val dark = resolveDark(mode)
            // Keep status/navigation bar icon colors in sync with the chosen theme.
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            FpTheme(mode, dynamic) { MainScreen(vm) }
        }
    }

    override fun onPause() {
        RenderPolicy.uiVisible = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        RenderPolicy.uiVisible = true // the GPU context is alive while our UI is on screen
        // Foreground start is always allowed: revive the service if the OEM killed it.
        vm.refreshServiceFlag { enabled -> if (enabled) FingerprintOverlayService.start(this) }
    }
}
