package dev.instantreplay.codec

import kotlin.math.abs

/**
 * Turns the microphone's slightly noisy time readings into evenly spaced times. It follows slow
 * drift between the sound and video hardware, which would otherwise add up in long recordings.
 */
class AudioClock(private val sampleRate: Int) {
    private var expectedUs = Long.MIN_VALUE

    /** [measuredUs] is when the first of these [frames] was heard. Results always increase. */
    fun timeFor(measuredUs: Long, frames: Int): Long {
        val error = measuredUs - expectedUs
        val timeUs = when {
            expectedUs == Long.MIN_VALUE -> measuredUs
            abs(error) < JUMP_US -> expectedUs + error / 50
            else -> maxOf(measuredUs, expectedUs) // sound was lost, so skip ahead
        }
        expectedUs = timeUs + frames * 1_000_000L / sampleRate
        return timeUs
    }

    companion object {
        private const val JUMP_US = 60_000L

        /**
         * Phones stamp video with one of two clocks: one stops while the phone sleeps (monotonic),
         * the other does not (boot). Returns what to add to monotonic time to get video time.
         */
        fun videoOffsetUs(videoTimeUs: Long, monotonicUs: Long, bootUs: Long): Long =
            if (abs(videoTimeUs - monotonicUs) <= abs(videoTimeUs - bootUs)) 0 else bootUs - monotonicUs
    }
}
