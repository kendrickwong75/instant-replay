package dev.instantreplay.codec

import android.media.MediaFormat
import dev.instantreplay.replay.ReplayBuffer
import dev.instantreplay.replay.ReplayClip
import dev.instantreplay.replay.ReplayExporter
import dev.instantreplay.replay.SoundPacket
import dev.instantreplay.replay.VideoSource
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Writes real H.264 and AAC and checks the file with ffprobe. Skipped if ffmpeg is not installed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class Mp4FileTest {
    @get:Rule val folder = TemporaryFolder()

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "${command.first()} failed: $output" }
        return output.trim()
    }

    private val frames: List<ByteArray>
    private val packets: List<ByteArray>
    private val format: MediaFormat

    init {
        assumeTrue(runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() }.getOrNull() == 0)
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val h264 = File(dir, "v.h264")
        run("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc=size=320x180:rate=120", "-t", "1", "-c:v", "libx264",
            "-pix_fmt", "yuv420p", "-bf", "0", "-g", "15", "-bsf:v", "h264_metadata=aud=insert", h264.path)
        // Every frame starts with a delimiter: 00 00 00 01 09.
        val bytes = h264.readBytes()
        val starts = (0..bytes.size - 5).filter { i ->
            bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0 && bytes[i + 2].toInt() == 0 &&
                bytes[i + 3].toInt() == 1 && bytes[i + 4].toInt() and 31 == 9
        }
        frames = (starts + bytes.size).zipWithNext { a, b -> bytes.copyOfRange(a, b) }
        format = MediaFormat.createVideoFormat("video/avc", 320, 180).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(nal(frames[0], 7)))
            setByteBuffer("csd-1", ByteBuffer.wrap(nal(frames[0], 8)))
        }
        val adts = File(dir, "a.aac")
        run("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000", "-t", "1", "-ac", "1",
            "-c:a", "aac", adts.path)
        packets = buildList {
            val a = adts.readBytes()
            var p = 0
            while (p < a.size) {
                val size = (a[p + 3].toInt() and 3 shl 11) or (a[p + 4].toInt() and 255 shl 3) or (a[p + 5].toInt() and 255 shr 5)
                add(a.copyOfRange(p + 7, p + size))
                p += size
            }
        }
        dir.deleteRecursively()
    }

    private fun nal(frame: ByteArray, type: Int): ByteArray {
        val starts = (0..frame.size - 4).filter {
            frame[it].toInt() == 0 && frame[it + 1].toInt() == 0 && frame[it + 2].toInt() == 1
        }
        val i = starts.indexOfFirst { frame[it + 3].toInt() and 31 == type }
        val end = starts.getOrNull(i + 1)?.let { if (frame[it - 1].toInt() == 0) it - 1 else it } ?: frame.size
        return byteArrayOf(0) + frame.copyOfRange(starts[i], end)
    }

    /** Repeats the test second for as long as needed. */
    private fun Mp4File.writeSeconds(from: Int, to: Int, sound: Boolean = true) {
        var packet = from * 48_000L / 1024
        for (i in from * 120 until to * 120) {
            val timeUs = i * 1_000_000L / 120
            writeVideo(EncodedFrame(frames[i % 120], timeUs, i % 15 == 0))
            while (sound && packet * 1024 * 1_000_000 / 48_000 <= timeUs) {
                writeSound(packets[(packet % (packets.size - 2)).toInt() + 1], packet * 1024 * 1_000_000 / 48_000)
                packet++
            }
        }
    }

    private fun probe(file: File, vararg options: String) =
        run("ffprobe", "-v", "error", *options, "-of", "default=nw=1:nk=1", file.path)

    private fun seconds(file: File) = probe(file, "-show_entries", "format=duration").toDouble()

    @Test fun `finished file has every frame, sound and rotation`() {
        val out = folder.newFile("a.mp4")
        Mp4File(FileOutputStream(out), format, 90, withSound = true).use { it.writeSeconds(0, 5) }
        assertEquals(5.0, seconds(out), 0.05)
        assertEquals("600", probe(out, "-count_frames", "-select_streams", "v", "-show_entries", "stream=nb_read_frames"))
        assertEquals("aac\n48000\n1", probe(out, "-select_streams", "a", "-show_entries", "stream=codec_name,sample_rate,channels"))
        assertTrue(probe(out, "-select_streams", "v", "-show_entries", "stream_side_data=rotation") in listOf("-90", "90", "270"))
        assertEquals("", run("ffmpeg", "-v", "error", "-i", out.path, "-f", "null", "-"))
    }

    @Test fun `works without sound, also when the microphone delivered nothing`() {
        for (withSound in listOf(false, true)) {
            val out = folder.newFile("b$withSound.mp4")
            Mp4File(FileOutputStream(out), format, 0, withSound).use { it.writeSeconds(0, 2, sound = false) }
            assertEquals("video", probe(out, "-show_entries", "stream=codec_type"))
            assertEquals(2.0, seconds(out), 0.05)
        }
    }

    @Test fun `can be played after a crash at any moment`() {
        val out = folder.newFile("c.mp4")
        val file = Mp4File(FileOutputStream(out), format, 90, withSound = true)
        var at = 0
        for (crashAt in listOf(4, 30, 120, 600)) {
            file.writeSeconds(at, crashAt)
            at = crashAt
            val copy = out.copyTo(File(folder.root, "crash$crashAt.mp4")) // never closed
            val kept = seconds(copy)
            println("crash at $crashAt s keeps $kept s")
            assertTrue("kept only $kept of $crashAt s", kept >= crashAt - 3)
            assertEquals("", run("ffmpeg", "-v", "error", "-i", copy.path, "-t", "2", "-f", "null", "-"))
        }
        file.close()
        assertEquals(600.0, seconds(out), 0.1)
    }

    @Test fun `saved replay starts at zero and has the right frames and sound`() {
        val buffer = ReplayBuffer(Long.MAX_VALUE, 2_000_000)
        buffer.start(VideoSource(format, 320, 180, 90))
        for (i in 0 until 1_210) {
            buffer.add(EncodedFrame(frames[i % 120], i * 1_000_000L / 120, i % 15 == 0))
            if (i % 3 == 0) buffer.addSound(SoundPacket(packets[i / 3 % (packets.size - 2) + 1], i / 3 * 21_333L))
        }
        val clip = buffer.snapshot()!!
        assertTrue("old sound must be dropped", clip.sound.first().timeUs >= clip.frames.first().timeUs)
        val out = folder.newFile("replay.mp4")
        ReplayExporter.write(clip, clip.firstVisible..clip.lastIndex, FileOutputStream(out))
        val count = probe(out, "-count_frames", "-select_streams", "v", "-show_entries", "stream=nb_read_frames").toInt()
        assertTrue("$count frames", count in clip.visibleCount..clip.visibleCount + 14)
        assertEquals("video\naudio", probe(out, "-show_entries", "stream=codec_type"))
        assertTrue(probe(out, "-select_streams", "v", "-show_entries", "stream=start_time").toDouble() < 0.03)
        assertEquals("", run("ffmpeg", "-v", "error", "-i", out.path, "-f", "null", "-"))
    }

    @Test fun `file for one frame ends with exactly that frame`() {
        val clip = ReplayClip(VideoSource(format, 320, 180, 0), List(120) { EncodedFrame(frames[it], it * 8_333L, it % 15 == 0) }, 0)
        val whole = folder.newFile("whole.mp4")
        ReplayExporter.write(clip, 0..119, FileOutputStream(whole))
        fun hashes(file: File) = run("ffmpeg", "-v", "error", "-i", file.path, "-fps_mode", "passthrough", "-f", "framemd5", "-")
            .lines().filter { !it.startsWith("#") }.map { it.substringAfterLast(",").trim() }
        val all = hashes(whole)
        assertEquals(120, all.size)
        for (index in listOf(0, 14, 15, 67, 119)) {
            val one = folder.newFile("one$index.mp4")
            ReplayExporter.write(clip, index..index, FileOutputStream(one))
            val pictures = hashes(one)
            assertEquals(index - clip.keyframeAtOrBefore(index) + 1, pictures.size)
            assertEquals("frame $index", all[index], pictures.last())
        }
    }

    @Test fun `does not change frames that the replay buffer shares`() {
        val before = frames.map { it.copyOf() }
        Mp4File(FileOutputStream(folder.newFile("d.mp4")), format, 0, true).use { it.writeSeconds(0, 2) }
        assertTrue(frames.zip(before).all { (a, b) -> a.contentEquals(b) })
    }
}
