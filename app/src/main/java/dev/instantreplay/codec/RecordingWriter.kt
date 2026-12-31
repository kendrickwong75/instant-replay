package dev.instantreplay.codec

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import java.util.concurrent.atomic.AtomicLong

/**
 * Saves one recording to the gallery. Disk writes happen on their own thread, so slow storage
 * cannot hold up the encoder.
 */
class RecordingWriter(
    context: Context,
    private val store: ClipStore,
    video: MediaFormat,
    /** How far players must rotate the video clockwise to show it upright. */
    rotationDegrees: Int,
    withSound: Boolean,
    private val listener: Listener,
) {
    /** Called on the writer's own thread. */
    interface Listener {
        /** Writing failed. Call finish() to keep what was saved so far. */
        fun onWriteError(message: String)

        /** [clip] is null if there was nothing to save. */
        fun onFinished(clip: SavedClip?)
    }

    private val clip = store.create()
    private val file: Mp4File
    private val thread: HandlerThread
    private val handler: Handler

    private val waitingBytes = AtomicLong()
    @Volatile private var accepting = true
    private var framesWritten = 0 // writer thread only

    init {
        var output: ParcelFileDescriptor.AutoCloseOutputStream? = null
        try {
            val opened = checkNotNull(context.contentResolver.openFileDescriptor(clip.uri, "rw")) {
                "could not open the video file"
            }
            output = ParcelFileDescriptor.AutoCloseOutputStream(opened)
            file = Mp4File(output, video, rotationDegrees, withSound)
        } catch (e: Exception) {
            output?.close()
            store.discard(clip)
            throw e
        }
        thread = HandlerThread("writer").apply { start() }
        handler = Handler(thread.looper)
    }

    /** Queues the frame and returns at once. */
    fun write(frame: EncodedFrame) = enqueue(frame.data.size) {
        file.writeVideo(frame)
        framesWritten++
    }

    fun writeSound(data: ByteArray, timeUs: Long) = enqueue(data.size) { file.writeSound(data, timeUs) }

    private fun enqueue(size: Int, write: () -> Unit) {
        if (!accepting) return
        if (waitingBytes.addAndGet(size.toLong()) > MAX_WAITING_BYTES) {
            fail("storage is too slow for this video quality")
            return
        }
        handler.post {
            try {
                write()
            } catch (e: Exception) {
                fail("could not write to storage")
            }
            waitingBytes.addAndGet(-size.toLong())
        }
    }

    private fun fail(message: String) {
        if (!accepting) return
        accepting = false
        handler.post { listener.onWriteError(message) }
    }

    /** Completes the file after the queued frames are written. Call once. */
    fun finish() {
        accepting = false
        handler.post {
            // If completing fails, the file usually still has an earlier index and can be played.
            runCatching { file.close() }
            val saved = framesWritten > 0 && runCatching { store.publish(clip) }.isSuccess
            if (framesWritten == 0) runCatching { store.discard(clip) }
            listener.onFinished(if (saved) clip else null)
            thread.quitSafely()
        }
    }

    private companion object {
        const val MAX_WAITING_BYTES = 64_000_000L
    }
}
