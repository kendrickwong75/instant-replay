package dev.instantreplay.codec

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import dev.instantreplay.camera.CameraMode
import java.nio.ByteBuffer

/** Hardware video encoder. The camera draws into [inputSurface]; compressed frames come out. */
class VideoEncoder(format: MediaFormat, private val listener: Listener) : AutoCloseable {

    /** Called on the encoder's own thread. The buffer is only valid during the call. */
    interface Listener {
        fun onFrame(data: ByteBuffer, info: MediaCodec.BufferInfo)
        fun onError(message: String)
    }

    private val thread = HandlerThread("encoder").apply { start() }
    private val codec: MediaCodec
    val name: String
    val inputSurface: Surface

    /** Includes the decoder setup data that an MP4 file needs. Null until the first frame. */
    @Volatile var outputFormat: MediaFormat? = null
        private set

    init {
        var newCodec: MediaCodec? = null
        var surface: Surface? = null
        try {
            newCodec = MediaCodec.createEncoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
            newCodec.setCallback(Callback(), Handler(thread.looper))
            newCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = newCodec.createInputSurface()
            newCodec.start()
        } catch (e: Exception) {
            surface?.release()
            newCodec?.release()
            thread.quitSafely()
            throw e
        }
        codec = newCodec
        name = newCodec.name
        inputSurface = surface
    }

    fun requestKeyframe() {
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        inputSurface.release()
        thread.quitSafely()
    }

    private inner class Callback : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            // close() can race with a callback that is already queued. The codec then throws.
            try {
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (!isConfig && info.size > 0) codec.getOutputBuffer(index)?.let { listener.onFrame(it, info) }
                codec.releaseOutputBuffer(index, false)
            } catch (_: IllegalStateException) {
            }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) =
            listener.onError("encoder error: ${e.diagnosticInfo}")

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            outputFormat = format
        }
    }

    companion object {
        /** Frequent keyframes make stepping backwards fast. */
        private const val FRAMES_PER_KEYFRAME = 15

        fun formatFor(mode: CameraMode, mimeType: String = MediaFormat.MIMETYPE_VIDEO_AVC): MediaFormat =
            MediaFormat.createVideoFormat(mimeType, mode.width, mode.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRateFor(mode))
                setInteger(MediaFormat.KEY_FRAME_RATE, mode.fps)
                // Android drops the extra frames before they reach the encoder and keeps the pace even.
                if (mode.cameraFps > mode.fps) setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, mode.fps.toFloat())
                setInteger(MediaFormat.KEY_OPERATING_RATE, mode.fps)
                setInteger(MediaFormat.KEY_PRIORITY, 0) // 0 = real time
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, FRAMES_PER_KEYFRAME.toFloat() / mode.fps)
            }

        /**
         * About 0.12 bits per pixel. The upper limit keeps files and the replay buffer to a
         * reasonable size: at most 6 MB per second.
         */
        fun bitRateFor(mode: CameraMode): Int =
            (mode.pixels.toLong() * mode.fps * 12 / 100).coerceIn(20_000_000L, 48_000_000L).toInt()
    }
}
