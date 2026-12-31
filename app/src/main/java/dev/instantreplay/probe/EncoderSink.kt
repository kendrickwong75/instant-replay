package dev.instantreplay.probe

import android.media.MediaCodec
import android.media.MediaFormat
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.codec.VideoEncoder
import java.nio.ByteBuffer

/** Encodes like the real app, but only records timing and size, then discards the video. */
class EncoderSink(mode: CameraMode, setup: TestSetup) : AutoCloseable, VideoEncoder.Listener {
    private val timestampsUs = mutableListOf<Long>()
    private var bytes = 0L
    private var keyframes = 0
    private var measuring = false
    @Volatile var error: String? = null
        private set

    private val encoder = VideoEncoder(formatFor(mode, setup), this)
    val name get() = encoder.name
    val inputSurface get() = encoder.inputSurface

    data class Measurement(val timestampsUs: List<Long>, val bytes: Long, val keyframes: Int)

    @Synchronized fun startMeasuring() {
        measuring = true
    }

    @Synchronized fun stopMeasuring(): Measurement {
        measuring = false
        return Measurement(timestampsUs.toList(), bytes, keyframes)
    }

    override fun close() = encoder.close()

    @Synchronized override fun onFrame(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (!measuring) return
        timestampsUs += info.presentationTimeUs
        bytes += info.size
        if (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) keyframes++
    }

    override fun onError(message: String) {
        error = message
    }

    private companion object {
        fun formatFor(mode: CameraMode, setup: TestSetup): MediaFormat =
            VideoEncoder.formatFor(mode, setup.mimeType).apply {
                if (!setup.requestEncoderSpeed) {
                    removeKey(MediaFormat.KEY_OPERATING_RATE)
                    removeKey(MediaFormat.KEY_PRIORITY)
                }
                if (setup.declareCaptureRate) setInteger(MediaFormat.KEY_CAPTURE_RATE, mode.fps)
            }
    }
}
