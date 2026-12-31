package dev.instantreplay.codec

import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Writes a normal MP4 that can be played even if the app dies before close(). An MP4 needs an
 * index to be playable, and most writers add it at the very end. This one refreshes the index
 * about every second while it fits in [INDEX_BYTES] at the start of the file, which is roughly
 * the first 15 minutes at 120 fps. After that it refreshes each time the file has grown by 20%.
 */
@OptIn(UnstableApi::class)
class Mp4File(output: FileOutputStream, video: MediaFormat, rotationDegrees: Int, withSound: Boolean) : AutoCloseable {
    private val muxer = Mp4Muxer.Builder(output)
        .experimentalSetFreeSpaceAfterFileTypeBox(INDEX_BYTES)
        .setSampleCopyingEnabled(false) // frames never change after encoding
        .build()
    private val videoTrack: Int
    private val soundTrack: Int?

    init {
        muxer.addMetadataEntry(Mp4OrientationData(rotationDegrees))
        videoTrack = muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(video))
        soundTrack = if (withSound) muxer.addTrack(SOUND_FORMAT) else null
    }

    fun writeVideo(frame: EncodedFrame) = write(videoTrack, frame.data, frame.timeUs, frame.isKeyframe)

    fun writeSound(data: ByteArray, timeUs: Long) {
        soundTrack?.let { write(it, data, timeUs, isKeyframe = true) }
    }

    private fun write(track: Int, data: ByteArray, timeUs: Long, isKeyframe: Boolean) =
        muxer.writeSampleData(
            track, ByteBuffer.wrap(data), BufferInfo(timeUs, data.size, if (isKeyframe) C.BUFFER_FLAG_KEY_FRAME else 0))

    /** Completes the index and closes the output. */
    override fun close() = muxer.close()

    private companion object {
        const val INDEX_BYTES = 2_000_000

        val SOUND_FORMAT: Format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setChannelCount(1)
            .setSampleRate(AudioRecorder.SAMPLE_RATE)
            .setAverageBitrate(AudioRecorder.BIT_RATE)
            .setPeakBitrate(AudioRecorder.BIT_RATE)
            .setInitializationData(listOf(AudioRecorder.DECODER_SETUP))
            .build()
    }
}
