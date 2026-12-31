package dev.instantreplay.replay

import android.media.MediaFormat
import dev.instantreplay.codec.EncodedFrame

/** What a decoder needs to know about the video, besides the frames. */
class VideoSource(
    val format: MediaFormat,
    val width: Int,
    val height: Int,
    /** Clockwise turn that shows the video upright: 0, 90, 180 or 270. */
    val rotationDegrees: Int,
) {
    val uprightAspect: Float
        get() = if (rotationDegrees % 180 == 0) width.toFloat() / height else height.toFloat() / width
}

/** A piece of compressed sound. Only used when a replay is saved; the replay itself is silent. */
class SoundPacket(val data: ByteArray, val timeUs: Long)

/**
 * A frozen copy of the replay buffer. The first few frames may be older than the user asked for:
 * they are needed to decode the first visible one, but are not shown.
 */
class ReplayClip(
    val source: VideoSource, val frames: List<EncodedFrame>, val firstVisible: Int,
    val sound: List<SoundPacket> = emptyList(),
) {
    val lastIndex get() = frames.lastIndex
    val visibleCount get() = frames.size - firstVisible

    /** Decoding can only start at a keyframe. */
    fun keyframeAtOrBefore(index: Int): Int {
        var i = index
        while (i > 0 && !frames[i].isKeyframe) i--
        return i
    }

    /** Time of a frame compared with the newest one. Zero or negative. */
    fun timeFromEndUs(index: Int): Long = frames[index].timeUs - frames.last().timeUs
}
