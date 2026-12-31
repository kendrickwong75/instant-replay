package dev.instantreplay.replay

import dev.instantreplay.codec.EncodedFrame

/**
 * Keeps the most recent seconds of compressed video in memory. Frames are stored in groups that
 * each start with a keyframe, and old video is dropped one whole group at a time, because the
 * rest of a group cannot be decoded without its keyframe.
 *
 * It always keeps the longest time a user can choose. The chosen length only decides how much a
 * replay shows, so a longer length works at once, even while the recording is paused.
 */
class ReplayBuffer(private val maxBytes: Long, lengthUs: Long) {
    private class Group(first: EncodedFrame) {
        val frames = mutableListOf(first)
        var bytes = first.data.size.toLong()
    }

    private val groups = ArrayDeque<Group>()
    private val sound = ArrayDeque<SoundPacket>()
    private var bytes = 0L
    private var source: VideoSource? = null
    private var lengthUs = lengthUs

    /** Empties the buffer for a new recording. */
    @Synchronized fun start(source: VideoSource) {
        clear()
        this.source = source
    }

    @Synchronized fun clear() {
        source = null
        groups.clear()
        sound.clear()
        bytes = 0
    }

    @Synchronized fun add(frame: EncodedFrame) {
        if (frame.isKeyframe) {
            groups.addLast(Group(frame))
        } else {
            val group = groups.lastOrNull() ?: return
            group.frames += frame
            group.bytes += frame.data.size
        }
        bytes += frame.data.size
        dropOld()
    }

    /** Sound is kept for as long as the video around it. */
    @Synchronized fun addSound(packet: SoundPacket) {
        if (groups.isNotEmpty()) sound.addLast(packet)
    }

    /** Used from the next replay on. */
    @Synchronized fun setLength(us: Long) {
        lengthUs = us
    }

    /** How much video can be replayed now. */
    @Synchronized fun availableUs(): Long {
        if (groups.isEmpty()) return 0
        return minOf(lengthUs, newestUs() - groups.first().frames.first().timeUs)
    }

    /** Null if there is nothing to replay. The clip stays valid while recording continues. */
    @Synchronized fun snapshot(): ReplayClip? {
        val source = source ?: return null
        if (groups.isEmpty()) return null
        val startUs = newestUs() - lengthUs
        // Leave out groups that are too old, so an open replay does not hold their memory.
        val firstGroup = groups.indexOfLast { it.frames.first().timeUs <= startUs }.coerceAtLeast(0)
        val frames = groups.drop(firstGroup).flatMap { it.frames }
        return ReplayClip(source, frames, frames.indexOfFirst { it.timeUs > startUs }, sound.filter { it.timeUs >= frames.first().timeUs })
    }

    private fun newestUs() = groups.last().frames.last().timeUs

    private fun dropOld() {
        while (groups.size > 1) {
            val coveredWithoutOldest = newestUs() - groups[1].frames.first().timeUs
            if (coveredWithoutOldest < KEEP_US && bytes <= maxBytes) return
            bytes -= groups.removeFirst().bytes
            val oldestUs = groups.first().frames.first().timeUs
            while (sound.isNotEmpty() && sound.first().timeUs < oldestUs) sound.removeFirst()
        }
    }

    companion object {
        private const val KEEP_US = ReplayLength.MAX * 1_000_000L

        /**
         * An open replay can hold a second full copy, so each may use about a third of the
         * memory Android gives the app.
         */
        fun memoryBudget(): Long = Runtime.getRuntime().maxMemory() * 35 / 100
    }
}
