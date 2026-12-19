package com.example.sidefp.data

import org.json.JSONArray
import org.json.JSONObject

data class Preset(val name: String, val settings: FpSettings)

/** JSON encoding for presets (stored in DataStore) and for the export/import backup file. */
object BackupCodec {
    private const val APP = "SideFingerprintFx"

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    fun settingsToJson(s: FpSettings): JSONObject = JSONObject()
        .put("style", s.style.name)
        .put("side", s.side.name)
        .put("y", s.yFraction.toDouble())
        .put("color", s.colorArgb)
        .put("scale", s.scale.toDouble())
        .put("speed", s.speed.toDouble())
        .put("opacity", s.opacity.toDouble())
        .put("aim", s.aimDeg.toDouble())
        .put("spread", s.spread.toDouble())
        .put("trigger", s.trigger.name)
        .put("light", s.lightEffects)
        .put("cap30", s.capFps30)
        .put("smartPower", s.smartPower)
        .put("theme", s.themeMode.name)
        .put("dynamic", s.dynamicColor)
        .put("soundEnabled", s.soundEnabled)

    /** Missing/invalid fields fall back to [base]; numbers are clamped to their valid ranges. */
    fun settingsFromJson(o: JSONObject, base: FpSettings = FpSettings()): FpSettings = base.copy(
        style = enumOr(o.optString("style"), base.style),
        side = enumOr(o.optString("side"), base.side),
        yFraction = o.optDouble("y", base.yFraction.toDouble()).toFloat().coerceIn(0.02f, 0.98f),
        colorArgb = o.optInt("color", base.colorArgb),
        scale = o.optDouble("scale", base.scale.toDouble()).toFloat().coerceIn(0.5f, 2f),
        speed = o.optDouble("speed", base.speed.toDouble()).toFloat().coerceIn(0.5f, 2f),
        opacity = o.optDouble("opacity", base.opacity.toDouble()).toFloat().coerceIn(0.2f, 1f),
        aimDeg = o.optDouble("aim", base.aimDeg.toDouble()).toFloat().coerceIn(-90f, 90f),
        spread = o.optDouble("spread", base.spread.toDouble()).toFloat().coerceIn(0.3f, 1f),
        trigger = enumOr(o.optString("trigger"), base.trigger),
        lightEffects = o.optBoolean("light", base.lightEffects),
        capFps30 = o.optBoolean("cap30", base.capFps30),
        smartPower = o.optBoolean("smartPower", base.smartPower),
        themeMode = enumOr(o.optString("theme"), base.themeMode),
        dynamicColor = o.optBoolean("dynamic", base.dynamicColor),
        soundEnabled = o.optBoolean("soundEnabled", base.soundEnabled)
    )

    fun encodePresets(list: List<Preset>): String {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("settings", settingsToJson(it.settings))) }
        return arr.toString()
    }

    fun decodePresets(text: String?): List<Preset> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(text)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name")
                val st = o.optJSONObject("settings") ?: return@mapNotNull null
                if (name.isBlank()) null else Preset(name, settingsFromJson(st))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun export(current: FpSettings, presets: List<Preset>): String =
        JSONObject()
            .put("app", APP)
            .put("version", 1)
            .put("settings", settingsToJson(current))
            .put("presets", JSONArray(encodePresets(presets)))
            .toString(2)

    /** Returns null when the text is not a valid backup of this app. */
    fun import(text: String, base: FpSettings): Pair<FpSettings, List<Preset>>? {
        return try {
            val o = JSONObject(text)
            if (o.optString("app") != APP) return null
            val st = o.optJSONObject("settings") ?: return null
            val presets = decodePresets(o.optJSONArray("presets")?.toString())
            settingsFromJson(st, base) to presets
        } catch (e: Exception) {
            null
        }
    }
}
