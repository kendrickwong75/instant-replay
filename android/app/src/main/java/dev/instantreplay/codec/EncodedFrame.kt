package dev.instantreplay.codec

import android.media.MediaCodec
import java.nio.ByteBuffer

/** One compressed frame. The file writer and the replay buffer share the same copy, so never change [data]. */
class EncodedFrame(val data: ByteArray, val timeUs: Long, val isKeyframe: Boolean) {
    companion object {
        fun copyOf(source: ByteBuffer, info: MediaCodec.BufferInfo, timeUs: Long): EncodedFrame {
            val bytes = ByteArray(info.size)
            source.position(info.offset)
            source.get(bytes)
            return EncodedFrame(bytes, timeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
        }
    }
}
