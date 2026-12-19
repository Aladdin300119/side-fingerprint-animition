package com.example.sidefp.service

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.example.sidefp.anim.AnimStyle

/**
 * Optional per-animation UI sounds. Resource names are resolved dynamically so missing
 * res/raw clips are a silent no-op and never create compile-time R.raw dependencies.
 */
class SoundManager(context: Context) {
    private val appContext = context.applicationContext
    private val loadedSamples = mutableSetOf<Int>()
    private val sampleIds = mutableMapOf<AnimStyle, Int>()

    private val pool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
        .apply {
            setOnLoadCompleteListener { _, sampleId, status ->
                synchronized(loadedSamples) {
                    if (status == 0) loadedSamples.add(sampleId)
                }
            }
        }

    init {
        AnimStyle.entries.forEach { style ->
            val resourceName = RAW_RESOURCE_NAMES[style] ?: return@forEach
            val resourceId = appContext.resources.getIdentifier(
                resourceName, "raw", appContext.packageName
            )
            if (resourceId != 0) {
                val sampleId = pool.load(appContext, resourceId, 1)
                if (sampleId != 0) sampleIds[style] = sampleId
            }
        }
    }

    /** Returns false when this style has no clip or its clip has not finished preloading. */
    fun play(style: AnimStyle): Boolean {
        val sampleId = sampleIds[style] ?: return false
        val ready = synchronized(loadedSamples) { sampleId in loadedSamples }
        if (!ready) return false
        return pool.play(sampleId, 1f, 1f, 1, 0, 1f) != 0
    }

    fun release() {
        pool.release()
        synchronized(loadedSamples) { loadedSamples.clear() }
        sampleIds.clear()
    }

    private companion object {
        val RAW_RESOURCE_NAMES = mapOf(
            AnimStyle.CYBER_PULSE to "cyber_pulse",
            AnimStyle.PLASMA_ARC to "plasma_arc",
            AnimStyle.LIQUID_RIPPLE to "liquid_ripple",
            AnimStyle.HEX_ORBIT to "hex_orbit",
            AnimStyle.LASER_SWEEP to "laser_sweep",
            AnimStyle.SUPERNOVA to "supernova",
            AnimStyle.AURORA_WAVE to "aurora_wave",
            AnimStyle.WATER_DROP to "water_drop"
        )
    }
}
