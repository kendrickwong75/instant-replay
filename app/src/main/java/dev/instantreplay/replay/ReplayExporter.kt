package dev.instantreplay.replay

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import dev.instantreplay.codec.ClipStore
import dev.instantreplay.codec.EncodedFrame
import dev.instantreplay.codec.Mp4File
import java.io.File
import java.io.FileOutputStream

/** Saves parts of a replay to the gallery. Both methods take a moment, and return what to tell the user. */
class ReplayExporter(private val context: Context) {
    private val store = ClipStore(context)

    /** Copies the compressed video, so this is fast and loses no quality. */
    fun saveReplay(clip: ReplayClip): String {
        val saved = store.create("Clip")
        try {
            val output = checkNotNull(context.contentResolver.openFileDescriptor(saved.uri, "rw"))
            write(clip, clip.firstVisible..clip.lastIndex, ParcelFileDescriptor.AutoCloseOutputStream(output))
            store.publish(saved, asLast = false)
        } catch (e: Exception) {
            store.discard(saved)
            throw e
        }
        return "Saved to Movies/InstantReplay: ${saved.name}"
    }

    /** Saves the whole picture at full resolution, also if the replay is zoomed in. */
    fun saveFrame(clip: ReplayClip, index: Int): String {
        val name = store.savePhoto(decode(clip, index))
        return "Saved to Pictures/InstantReplay: $name"
    }

    /** Android can only turn a frame of a video file into a picture, so make a very short file first. */
    private fun decode(clip: ReplayClip, index: Int): Bitmap {
        val file = File.createTempFile("frame", ".mp4", context.cacheDir)
        val reader = MediaMetadataRetriever()
        try {
            write(clip, index..index, FileOutputStream(file))
            reader.setDataSource(file.path)
            return checkNotNull(reader.getFrameAtIndex(index - clip.keyframeAtOrBefore(index))) { "no picture" }
        } finally {
            reader.release()
            file.delete()
        }
    }

    companion object {
        /** Starts at the keyframe before the range, up to 14 frames early, because decoding needs it. */
        fun write(clip: ReplayClip, range: IntRange, output: FileOutputStream) {
            val frames = clip.frames.subList(clip.keyframeAtOrBefore(range.first), range.last + 1)
            val startUs = frames.first().timeUs
            val sound = clip.sound.filter { it.timeUs in startUs..frames.last().timeUs }
            output.use {
                Mp4File(it, clip.source.format, clip.source.rotationDegrees, withSound = sound.isNotEmpty()).use { file ->
                    var nextSound = 0
                    for (frame in frames) {
                        file.writeVideo(EncodedFrame(frame.data, frame.timeUs - startUs, frame.isKeyframe))
                        while (nextSound < sound.size && sound[nextSound].timeUs <= frame.timeUs) {
                            file.writeSound(sound[nextSound].data, sound[nextSound].timeUs - startUs)
                            nextSound++
                        }
                    }
                }
            }
        }
    }
}
