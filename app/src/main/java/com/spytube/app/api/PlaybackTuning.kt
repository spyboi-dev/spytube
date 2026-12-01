package com.spytube.app.api

/**
 * Playback speed knobs. To switch back to the old behaviour (4 MB slices, old buffers) set
 * [FAST_SLICES_ENABLED] to false and rebuild. Nothing else needs to change.
 */
object PlaybackTuning {
    const val FAST_SLICES_ENABLED = true

    /** Slice size for hosts that need bounded Range requests (workers.dev, hubcloud, gpdl, fsl). */
    const val FAST_SLICE_BYTES = 12L * 1024L * 1024L

    /** Player buffer limits (milliseconds) used when [FAST_SLICES_ENABLED]. */
    const val MIN_BUFFER_MS = 30_000
    const val MAX_BUFFER_MS = 90_000

    /** Memory cap for buffered media: a quarter of the app heap, between 48 and 160 MB. */
    fun targetBufferBytes(): Int {
        val quarter = Runtime.getRuntime().maxMemory() / 4L
        val mb = 1024L * 1024L
        return quarter.coerceIn(48L * mb, 160L * mb).toInt()
    }
}
