package com.example.sidefp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Holds a live "draft" for instant previews and persists it debounced (sliders emit at ~60 Hz). */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SettingsRepository(app)
    // App-lifetime scope so the last edit is never lost when the ViewModel is cleared.
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    private val _state = MutableStateFlow<FpSettings?>(null)
    val state: StateFlow<FpSettings?> = _state.asStateFlow()

    init {
        viewModelScope.launch { _state.value = repo.settings.first() }
    }

    fun update(transform: (FpSettings) -> FpSettings) {
        val current = _state.value ?: return
        val next = transform(current)
        _state.value = next
        saveJob?.cancel()
        saveJob = saveScope.launch {
            delay(200)
            repo.save(next)
        }
    }

    /** The notification "Stop" action can flip the flag while the UI is away. */
    fun refreshServiceFlag(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val enabled = repo.settings.first().serviceEnabled
            _state.update { it?.copy(serviceEnabled = enabled) }
            onResult(enabled)
        }
    }
}
