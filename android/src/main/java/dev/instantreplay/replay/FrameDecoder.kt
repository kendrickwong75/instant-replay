package dev.instantreplay.replay

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import dev.instantreplay.codec.EncodedFrame
import java.nio.ByteBuffer

/** The few decoder operations FrameStepper needs. An interface, so tests can replace the hardware. */
interface FrameDecoder : AutoCloseable {
    class Output(val id: Int, val timeUs: Long)

    /** Returns false if the decoder has no room right now. */
    fun feed(frame: EncodedFrame): Boolean

    /** Tells the decoder to hand over everything it still holds. Returns false if there is no room. */
    fun feedEnd(): Boolean

    /** The next decoded frame, in order, or null if none was ready in time. */
    fun nextOutput(waitUs: Long): Output?

    /** Gives a frame back, after showing it on screen if [show] is set. */
    fun release(output: Output, show: Boolean)

    /** Forgets all frames, so decoding can start again at any keyframe. */
    fun flush()
}

/** Hardware decoder that draws straight to a surface. Use from one thread. */
class HardwareFrameDecoder(clip: ReplayClip, surface: Surface) : FrameDecoder {
    private val setupData = listOf("csd-0", "csd-1").mapNotNull { clip.source.format.getByteBuffer(it)?.toBytes() }
    private val setupToResend = ArrayDeque<ByteArray>()
    private var formatKnown = false
    private val info = MediaCodec.BufferInfo()
    private val codec: MediaCodec

    init {
        val recorded = clip.source.format
        val mimeType = checkNotNull(recorded.getString(MediaFormat.KEY_MIME))
        val format = MediaFormat.createVideoFormat(mimeType, clip.source.width, clip.source.height).apply {
            setupData.forEachIndexed { i, bytes -> setByteBuffer("csd-$i", ByteBuffer.wrap(bytes)) }
            for (key in listOf(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.KEY_COLOR_RANGE, MediaFormat.KEY_COLOR_TRANSFER)) {
                if (recorded.containsKey(key)) setInteger(key, recorded.getInteger(key))
            }
            setInteger(MediaFormat.KEY_ROTATION, clip.source.rotationDegrees)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(1_000_000, clip.frames.maxOf { it.data.size }))
            // Not real time: if the video hardware is busy, the recording must win.
            setInteger(MediaFormat.KEY_PRIORITY, 1)
        }
        codec = MediaCodec.createDecoderByType(mimeType)
        try {
            codec.configure(format, surface, null, 0)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    override fun feed(frame: EncodedFrame): Boolean {
        while (setupToResend.isNotEmpty()) {
            if (!queue(setupToResend.first(), 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) return false
            setupToResend.removeFirst()
        }
        return queue(frame.data, frame.timeUs, 0)
    }

    override fun feedEnd() = queue(ByteArray(0), 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)

    private fun queue(bytes: ByteArray, timeUs: Long, flags: Int): Boolean {
        val index = codec.dequeueInputBuffer(0)
        if (index < 0) return false
        checkNotNull(codec.getInputBuffer(index)).put(bytes)
        codec.queueInputBuffer(index, 0, bytes.size, timeUs, flags)
        return true
    }

    override fun nextOutput(waitUs: Long): FrameDecoder.Output? {
        val index = codec.dequeueOutputBuffer(info, waitUs)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) formatKnown = true
        if (index < 0) return null
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 && info.size == 0) {
            codec.releaseOutputBuffer(index, false)
            return null
        }
        return FrameDecoder.Output(index, info.presentationTimeUs)
    }

    override fun release(output: FrameDecoder.Output, show: Boolean) =
        if (show) codec.releaseOutputBuffer(output.id, System.nanoTime())
        else codec.releaseOutputBuffer(output.id, false)

    override fun flush() {
        codec.flush()
        // A flush this early also discards the setup data, so it has to be sent again.
        setupToResend.clear()
        if (!formatKnown) setupToResend.addAll(setupData)
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
    }

    private fun ByteBuffer.toBytes(): ByteArray {
        val copy = duplicate()
        copy.rewind()
        return ByteArray(copy.remaining()).also(copy::get)
    }
}
