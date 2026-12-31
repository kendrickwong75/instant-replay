package dev.instantreplay.codec

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import kotlin.concurrent.thread

/**
 * Records the microphone and compresses it to AAC on its own thread. The constructor throws if
 * the microphone cannot be used. The caller must hold the microphone permission.
 */
class AudioRecorder(private val listener: Listener) {
    /** Called on the audio thread. Times use the phone's monotonic clock. */
    interface Listener {
        fun onSound(data: ByteArray, monotonicUs: Long)
        fun onSoundError()
    }

    private val microphone: AudioRecord
    private val encoder: MediaCodec
    @Volatile private var stopping = false

    init {
        microphone = openMicrophone()
        var newEncoder: MediaCodec? = null
        try {
            newEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            }
            newEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            newEncoder.start()
            microphone.startRecording()
            check(microphone.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone is in use" }
        } catch (e: Exception) {
            newEncoder?.release()
            microphone.release()
            throw e
        }
        encoder = newEncoder
        thread(name = "audio") { run() }
    }

    /** Returns at once. The audio thread finishes and cleans up by itself. */
    fun stop() {
        stopping = true
    }

    @SuppressLint("MissingPermission") // Documented as the caller's duty.
    private fun openMicrophone(): AudioRecord {
        val smallest = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            MediaRecorder.AudioSource.CAMCORDER, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest * 2, SAMPLE_RATE), // at least half a second
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("microphone is not available")
        }
        return record
    }

    private fun run() {
        try {
            val buffer = ByteArray(FRAMES_PER_READ * 2)
            val clock = AudioClock(SAMPLE_RATE)
            var framesRead = 0L
            while (!stopping) {
                val bytes = microphone.read(buffer, 0, buffer.size)
                check(bytes > 0) { "microphone stopped" }
                val frames = bytes / 2
                val timeUs = clock.timeFor(heardAtUs(framesRead, frames), frames)
                framesRead += frames
                val index = encoder.dequeueInputBuffer(20_000)
                if (index >= 0) {
                    checkNotNull(encoder.getInputBuffer(index)).put(buffer, 0, bytes)
                    encoder.queueInputBuffer(index, 0, bytes, timeUs, 0)
                }
                deliverFinished()
            }
        } catch (e: Exception) {
            if (!stopping) listener.onSoundError()
        } finally {
            runCatching { microphone.stop() }
            microphone.release()
            runCatching { encoder.stop() }
            encoder.release()
        }
    }

    /** When the frame with this number reached the microphone. */
    private fun heardAtUs(frame: Long, framesInRead: Int): Long {
        val reading = AudioTimestamp()
        val known = microphone.getTimestamp(reading, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
        if (known && reading.framePosition > 0) {
            return reading.nanoTime / 1000 + (frame - reading.framePosition) * 1_000_000 / SAMPLE_RATE
        }
        return System.nanoTime() / 1000 - framesInRead * 1_000_000L / SAMPLE_RATE
    }

    private fun deliverFinished() {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (index < 0) return
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val data = ByteArray(info.size)
                checkNotNull(encoder.getOutputBuffer(index)).apply { position(info.offset) }.get(data)
                listener.onSound(data, info.presentationTimeUs)
            }
            encoder.releaseOutputBuffer(index, false)
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val BIT_RATE = 128_000
        private const val FRAMES_PER_READ = 1024 // one AAC packet

        /** Tells players how to decode the sound: AAC-LC, 48 kHz, one channel. */
        val DECODER_SETUP = byteArrayOf(0x11, 0x88.toByte())
    }
}
