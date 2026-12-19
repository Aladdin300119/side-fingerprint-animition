package com.example.sidefp.anim

import android.content.Context
import android.util.Log

/**
 * Chooses WHERE an overlay run is rasterized:
 *  - GPU (hardware window) while the app UI is visible.
 *  - Accessibility overlays start on CPU in the background, then persistently prefer GPU after
 *    the first CPU stall. The preference survives service/process recreation.
 *  This avoids repeated CPU retries on devices where the accessibility GPU path proves faster.
 */
object RenderPolicy {
    /** Set by MainActivity. */
    @Volatile var uiVisible = false

    /** Persisted across engine/service/process recreation; intentionally not cleared by GPU stalls. */
    @Volatile var preferGpuForA11y = false
        private set

    private const val PREFS = "renderer_policy"
    private const val KEY_PREFER_GPU_A11Y = "prefer_gpu_a11y"

    fun load(context: Context) {
        preferGpuForA11y = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PREFER_GPU_A11Y, false)
        Log.i("RenderPolicy", "loaded preferGpuForA11y=$preferGpuForA11y")
    }

    fun setPreferGpuForA11y(context: Context, enabled: Boolean) {
        preferGpuForA11y = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PREFER_GPU_A11Y, enabled).commit()
        Log.i("RenderPolicy", "persisted preferGpuForA11y=$enabled")
    }

    fun useHardware(forAccessibility: Boolean = false): Boolean =
        uiVisible || (forAccessibility && preferGpuForA11y)
}
