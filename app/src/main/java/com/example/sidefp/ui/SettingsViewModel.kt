package com.example.sidefp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.sidefp.data.BackupCodec
import com.example.sidefp.data.FpSettings
import com.example.sidefp.data.Preset
import com.example.sidefp.data.SettingsRepository
import com.example.sidefp.service.FingerprintOverlayService
import com.example.sidefp.service.FxAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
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

    val presets: StateFlow<List<Preset>> =
        repo.presets.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
            if (next.enabled && (next.serviceEnabled || FxAccessibilityService.running)) {
                FingerprintOverlayService.reload(getApplication<Application>())
                FxAccessibilityService.instance?.reloadConfig()
            }
        }
    }

    /** The notification "Stop" action can flip the flag while the UI is away. */
    fun refreshServiceFlag(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val enabled = repo.settings.first().enabled
            _state.update { it?.copy(enabled = enabled, serviceEnabled = enabled) }
            onResult(enabled)
        }
    }

    // ------------------------------------------------------------ presets & backup

    fun savePreset(name: String) {
        val current = _state.value ?: return
        val n = name.trim().take(24)
        if (n.isEmpty()) return
        val list = presets.value.filterNot { it.name.equals(n, ignoreCase = true) } + Preset(n, current)
        saveScope.launch { repo.savePresets(list) }
    }

    fun applyPreset(p: Preset) = update { p.settings.copy(serviceEnabled = it.serviceEnabled) }

    fun deletePreset(p: Preset) {
        val list = presets.value.filterNot { it.name == p.name }
        saveScope.launch { repo.savePresets(list) }
    }

    fun exportText(): String? {
        val current = _state.value ?: return null
        return BackupCodec.export(current, presets.value)
    }

    /** Returns false when the text is not a valid backup. Imported presets replace same-named ones. */
    fun importText(text: String): Boolean {
        val current = _state.value ?: return false
        val (imported, importedPresets) = BackupCodec.import(text, current) ?: return false
        update { imported.copy(serviceEnabled = it.serviceEnabled) }
        val names = importedPresets.map { it.name.lowercase() }.toSet()
        val merged = presets.value.filterNot { it.name.lowercase() in names } + importedPresets
        saveScope.launch { repo.savePresets(merged) }
        return true
    }
}
