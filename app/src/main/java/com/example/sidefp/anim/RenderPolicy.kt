package com.example.sidefp.anim

/**
 * Chooses WHERE an overlay run is rasterized:
 *  - GPU (hardware window) while the app UI is visible.
 *  - Accessibility overlays start on CPU in the background, then immediately prefer GPU after the
 *    first CPU stall; a GPU stall clears that preference and starts the existing cooldown.
 *  This avoids repeated CPU retries on devices where the accessibility GPU path proves faster.
 */
object RenderPolicy {
    /** Set by MainActivity. */
    @Volatile var uiVisible = false

    /** Set after the first accessibility CPU stall; cleared only when a GPU window stalls. */
    @Volatile var preferGpuForA11y = false

    fun useHardware(forAccessibility: Boolean = false): Boolean =
        uiVisible || (forAccessibility && preferGpuForA11y)
}
