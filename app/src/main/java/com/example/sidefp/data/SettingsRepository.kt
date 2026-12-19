package com.example.sidefp.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.sidefp.anim.AnimStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.fpDataStore by preferencesDataStore(name = "fp_settings")

/** Single source of truth for settings; shared by the UI and the services (same process). */
class SettingsRepository(context: Context) {
    private val store = context.applicationContext.fpDataStore

    val settings: Flow<FpSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    val presets: Flow<List<Preset>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { BackupCodec.decodePresets(it[K.PRESETS]) }

    suspend fun save(s: FpSettings) {
        store.edit { p ->
            p[K.STYLE] = s.style.name
            p[K.SIDE] = s.side.name
            p[K.Y] = s.yFraction
            p[K.COLOR] = s.colorArgb
            p[K.SCALE] = s.scale
            p[K.SPEED] = s.speed
            p[K.OPACITY] = s.opacity
            p[K.AIM] = s.aimDeg
            p[K.SPREAD] = s.spread
            p[K.TRIGGER] = s.trigger.name
            p[K.LIGHT] = s.lightEffects
            p[K.CAP30] = s.capFps30
            p[K.SMART] = s.smartPower
            p[K.THEME] = s.themeMode.name
            p[K.DYNAMIC] = s.dynamicColor
            p[K.SOUND] = s.soundEnabled
            p[K.FX_ON] = s.enabled
            p[K.ENABLED] = s.serviceEnabled
        }
    }

    suspend fun setServiceEnabled(enabled: Boolean) {
        store.edit { it[K.ENABLED] = enabled }
    }

    /** Master switch. The foreground service (status notification) runs exactly while this is on. */
    suspend fun setEffectsEnabled(enabled: Boolean) {
        store.edit {
            it[K.FX_ON] = enabled
            it[K.ENABLED] = enabled
        }
    }

    suspend fun savePresets(list: List<Preset>) {
        store.edit { it[K.PRESETS] = BackupCodec.encodePresets(list) }
    }

    private fun Preferences.toSettings(): FpSettings {
        val d = FpSettings()
        return FpSettings(
            style = enumOr(this[K.STYLE], d.style),
            side = enumOr(this[K.SIDE], d.side),
            yFraction = (this[K.Y] ?: d.yFraction).coerceIn(0.02f, 0.98f),
            colorArgb = this[K.COLOR] ?: d.colorArgb,
            scale = (this[K.SCALE] ?: d.scale).coerceIn(0.5f, 2f),
            speed = (this[K.SPEED] ?: d.speed).coerceIn(0.5f, 2f),
            opacity = (this[K.OPACITY] ?: d.opacity).coerceIn(0.2f, 1f),
            aimDeg = (this[K.AIM] ?: d.aimDeg).coerceIn(-90f, 90f),
            spread = (this[K.SPREAD] ?: d.spread).coerceIn(0.3f, 1f),
            trigger = enumOr(this[K.TRIGGER], d.trigger),
            lightEffects = this[K.LIGHT] ?: this[K.LOW_POWER] ?: d.lightEffects,
            capFps30 = this[K.CAP30] ?: d.capFps30,
            smartPower = this[K.SMART] ?: d.smartPower,
            themeMode = enumOr(this[K.THEME], d.themeMode),
            dynamicColor = this[K.DYNAMIC] ?: d.dynamicColor,
            soundEnabled = this[K.SOUND] ?: d.soundEnabled,
            enabled = this[K.FX_ON] ?: d.enabled,
            serviceEnabled = this[K.ENABLED] ?: d.serviceEnabled
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private object K {
        val STYLE = stringPreferencesKey("style")
        val SIDE = stringPreferencesKey("side")
        val Y = floatPreferencesKey("y_fraction")
        val COLOR = intPreferencesKey("color")
        val SCALE = floatPreferencesKey("scale")
        val SPEED = floatPreferencesKey("speed")
        val OPACITY = floatPreferencesKey("opacity")
        val AIM = floatPreferencesKey("aim_deg")
        val SPREAD = floatPreferencesKey("spread")
        val TRIGGER = stringPreferencesKey("trigger")
        val LOW_POWER = booleanPreferencesKey("low_power") // legacy, read-only (migration)
        val LIGHT = booleanPreferencesKey("light_effects")
        val CAP30 = booleanPreferencesKey("cap_fps_30")
        val SMART = booleanPreferencesKey("smart_power")
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val SOUND = booleanPreferencesKey("sound_enabled")
        val PRESETS = stringPreferencesKey("presets_json")
        val FX_ON = booleanPreferencesKey("effects_enabled")
        val ENABLED = booleanPreferencesKey("service_enabled")
    }
}
