package dev.instantreplay.replay

/**
 * Shows any single frame of a clip.
 *
 * Forward: the decoder works ahead and keeps the next frames waiting, so the next step is ready.
 * Backward: compressed video only decodes forwards, so go back to the previous keyframe and
 * decode up to the wanted frame without showing the ones in between.
 */
class FrameStepper(
    private val clip: ReplayClip,
    private val decoder: FrameDecoder,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : AutoCloseable {
    private var nextToFeed = 0
    private var lastOutputUs = Long.MIN_VALUE
    private var started = false
    private var endSent = false
    @Volatile private var cancelled = false

    /** Blocks until the frame is on screen. Returns false if cancelled or if the decoder stalls. */
    fun show(target: Int): Boolean {
        val targetUs = clip.frames[target].timeUs
        val keyframe = clip.keyframeAtOrBefore(target)
        if (!started) {
            nextToFeed = keyframe
            started = true
        } else if (targetUs <= lastOutputUs || keyframe > nextToFeed) {
            decoder.flush()
            nextToFeed = keyframe
            lastOutputUs = Long.MIN_VALUE
            endSent = false
        }

        val deadline = nowMs() + STALL_MS
        while (!cancelled && nowMs() < deadline) {
            feedUpTo(target + WORK_AHEAD)
            val output = decoder.nextOutput(OUTPUT_WAIT_US) ?: continue
            lastOutputUs = output.timeUs
            // ">=" and not "==", so a frame lost by the decoder cannot make this miss its target.
            val reached = output.timeUs >= targetUs
            decoder.release(output, show = reached)
            if (reached) return true
        }
        return false
    }

    private fun feedUpTo(index: Int) {
        while (nextToFeed <= minOf(index, clip.lastIndex)) {
            if (!decoder.feed(clip.frames[nextToFeed])) return
            nextToFeed++
        }
        if (nextToFeed > clip.lastIndex && !endSent) endSent = decoder.feedEnd()
    }

    /** Makes a running show() return early. Safe from any thread. */
    fun cancel() {
        cancelled = true
    }

    override fun close() = decoder.close()

    private companion object {
        /** Some decoders hold back up to 16 frames before handing over the first. */
        const val WORK_AHEAD = 20
        const val OUTPUT_WAIT_US = 5_000L
        const val STALL_MS = 1_500L
    }
}
