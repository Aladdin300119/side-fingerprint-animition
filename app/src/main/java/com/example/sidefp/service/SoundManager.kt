package com.example.sidefp.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.util.Log
import com.example.sidefp.anim.AnimStyle

/**
 * Preloads short UI sounds before an animation starts. Missing clips and failed loads are
 * explicit warnings; playback can wait for an in-flight load but is cancellable on a stall.
 */
class SoundManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val loadedSamples = mutableSetOf<Int>()
    private val sampleIds = mutableMapOf<AnimStyle, Int>()
    private val lock = Any()

    private data class Pending(
        val style: AnimStyle,
        val isValid: () -> Boolean,
        val onResult: (Boolean) -> Unit
    )
    private var pending: Pending? = null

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
                Log.i(TAG, "onLoadComplete sampleId=" + sampleId + " status=" + status)
                synchronized(lock) {
                    if (status == 0) loadedSamples.add(sampleId)
                }
                if (status == 0) playPendingIfReady(sampleId) else failPending(sampleId)
            }
        }

    init {
        val streamVolume = audioManager.getStreamVolume(AudioManager.STREAM_SYSTEM)
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_SYSTEM)
        Log.i(TAG, "SoundPool ready usage=ASSISTANCE_SONIFICATION contentType=SONIFICATION systemVolume=" + streamVolume + "/" + maxVolume)
        AnimStyle.entries.forEach { style ->
            val resourceName = RAW_RESOURCE_NAMES[style]
            if (resourceName == null) {
                Log.w(TAG, "No raw mapping for style=" + style)
                return@forEach
            }
            val resourceId = appContext.resources.getIdentifier(resourceName, "raw", appContext.packageName)
            if (resourceId == 0) {
                Log.w(TAG, "Missing res/raw/" + resourceName + " for style=" + style)
                return@forEach
            }
            val sampleId = pool.load(appContext, resourceId, 1)
            Log.i(TAG, "load style=" + style + " resource=" + resourceName + " resourceId=" + resourceId + " sampleId=" + sampleId)
            if (sampleId > 0) sampleIds[style] = sampleId
            else Log.e(TAG, "SoundPool.load failed style=" + style + " sampleId=" + sampleId)
        }
    }

    fun playWhenReady(style: AnimStyle, isValid: () -> Boolean, onResult: (Boolean) -> Unit) {
        val sampleId = sampleIds[style]
        if (sampleId == null) {
            Log.w(TAG, "play skipped: no sample style=" + style)
            onResult(false)
            return
        }
        val ready = synchronized(lock) { sampleId in loadedSamples }
        if (ready) {
            onResult(playSample(style, sampleId))
        } else {
            val replaced = synchronized(lock) {
                val old = pending
                pending = Pending(style, isValid, onResult)
                old
            }
            replaced?.onResult?.invoke(false)
            Log.i(TAG, "play queued until preload completes style=" + style + " sampleId=" + sampleId)
            playPendingIfReady(sampleId)
        }
    }

    private fun failPending(failedSampleId: Int) {
        val request = synchronized(lock) {
            val current = pending ?: return
            if (sampleIds[current.style] != failedSampleId) return
            pending = null
            current
        }
        Log.e(TAG, "preload failed; dropping pending sound style=" + request.style + " sampleId=" + failedSampleId)
        request.onResult(false)
    }

    private fun playPendingIfReady(loadedSampleId: Int) {
        val request = synchronized(lock) {
            val current = pending ?: return
            val sampleId = sampleIds[current.style] ?: return
            if (sampleId != loadedSampleId || sampleId !in loadedSamples) return
            pending = null
            current
        }
        if (!request.isValid()) {
            Log.i(TAG, "pending play cancelled style=" + request.style)
            request.onResult(false)
            return
        }
        val sampleId = sampleIds[request.style] ?: run {
            request.onResult(false)
            return
        }
        request.onResult(playSample(request.style, sampleId))
    }

    private fun playSample(style: AnimStyle, sampleId: Int): Boolean {
        val volume = audioManager.getStreamVolume(AudioManager.STREAM_SYSTEM)
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_SYSTEM)
        Log.i(TAG, "play attempt style=" + style + " sampleId=" + sampleId + " soundEnabled=true systemVolume=" + volume + "/" + maxVolume)
        if (volume <= 0) {
            Log.w(TAG, "play blocked: system sound volume is zero style=" + style)
            return false
        }
        val streamId = pool.play(sampleId, 1f, 1f, 1, 0, 1f)
        Log.i(TAG, "play result style=" + style + " sampleId=" + sampleId + " streamId=" + streamId + " started=" + (streamId > 0))
        if (streamId == 0) Log.w(TAG, "SoundPool.play returned 0 for style=" + style)
        return streamId > 0
    }

    fun cancelPending() {
        val request = synchronized(lock) {
            val current = pending
            pending = null
            current
        }
        request?.onResult?.invoke(false)
    }

    fun release() {
        cancelPending()
        pool.release()
        synchronized(lock) { loadedSamples.clear(); sampleIds.clear() }
    }

    private companion object {
        const val TAG = "SideFpSound"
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
