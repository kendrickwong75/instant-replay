package dev.instantreplay.probe

import kotlin.math.roundToInt

/** Frame timing measured from the timestamps of encoded frames. */
data class FrameStats(
    val frames: Int,
    val measuredFps: Double,
    /** Frames that should have arrived between two received frames but did not. */
    val missedFrames: Int,
    val longestGapMs: Double,
) {
    fun meets(targetFps: Int): Boolean = measuredFps >= targetFps * PASS_RATIO

    companion object {
        /** Allows for small clock error and an occasional missed frame. */
        const val PASS_RATIO = 0.95

        fun from(timestampsUs: List<Long>, targetFps: Int): FrameStats {
            val gaps = timestampsUs.sorted().zipWithNext { a, b -> b - a }
            val spanUs = gaps.sum()
            if (spanUs <= 0) return FrameStats(timestampsUs.size, 0.0, 0, 0.0)
            val expectedGapUs = 1_000_000.0 / targetFps
            return FrameStats(
                frames = timestampsUs.size,
                measuredFps = gaps.size * 1_000_000.0 / spanUs,
                missedFrames = gaps.sumOf { ((it / expectedGapUs).roundToInt() - 1).coerceAtLeast(0) },
                longestGapMs = gaps.max() / 1000.0,
            )
        }
    }
}
