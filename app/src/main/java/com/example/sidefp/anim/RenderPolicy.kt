package com.example.sidefp.anim

/**
 * Chooses WHERE an overlay run is rasterized:
 *  - GPU (hardware window) only while the app's own UI is on screen. The GPU context is certainly
 *    alive then, and a run measured "gpu, first draw 78 ms".
 *  - CPU (software window) for everything that happens in the background: wake / unlock with the app
 *    closed. A background process loses its GPU context when Android trims it; rebuilding it on the
 *    first frame cost SECONDS on a real device, while a small translucent window rasterizes on the
 *    CPU immediately. (An off-screen GPU warm-up was tried and removed: it could not keep the
 *    context alive and its native calls made the service unreliable.)
 */
object RenderPolicy {
    /** Set by MainActivity. */
    @Volatile var uiVisible = false

    /** Set after the first accessibility CPU stall; cleared only when a GPU window stalls. */
    @Volatile var preferGpuForA11y = false

    fun useHardware(forAccessibility: Boolean = false): Boolean =
        uiVisible || (forAccessibility && preferGpuForA11y)
}
