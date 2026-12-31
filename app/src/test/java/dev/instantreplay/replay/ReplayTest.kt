package dev.instantreplay.replay

import android.media.MediaFormat
import dev.instantreplay.codec.EncodedFrame
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val FRAME_US = 8_333L
private fun source() = VideoSource(MediaFormat(), 1920, 1080, 90)
private fun frame(i: Int, bytes: Int = 10) = EncodedFrame(ByteArray(bytes), i * FRAME_US, i % 15 == 0)
private fun clip(count: Int, first: Int = 0) = ReplayClip(source(), List(count) { frame(it) }, first)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class ReplayBufferTest {
    private fun buffer(seconds: Int, maxBytes: Long = Long.MAX_VALUE) =
        ReplayBuffer(maxBytes, seconds * 1_000_000L).apply { start(source()) }

    @Test fun `keeps exactly the requested time and starts on a keyframe`() {
        val buffer = buffer(5)
        repeat(3_007) { buffer.add(frame(it)) }
        val clip = buffer.snapshot()!!
        assertEquals(601, clip.visibleCount) // 5 s at 120 fps
        assertTrue(clip.frames.first().isKeyframe)
        assertTrue(clip.firstVisible < 15) // no more than one extra group is held
        assertEquals(3_006 * FRAME_US, clip.frames.last().timeUs)
    }

    @Test fun `longer length works at once, also while paused`() {
        val buffer = buffer(seconds = 5)
        var i = 0
        while (i * FRAME_US < 6_000_000) buffer.add(frame(i++))
        val first = buffer.snapshot()!! // replay opened at second 6, recording continues
        while (i * FRAME_US < 16_000_000) buffer.add(frame(i++))
        buffer.setLength(10_000_000) // paused: no more frames arrive
        val clip = buffer.snapshot()!!
        assertEquals(10_000_000.0, clip.visibleCount * FRAME_US.toDouble(), 2.0 * FRAME_US)
        assertEquals(5_000_000.0, first.visibleCount * FRAME_US.toDouble(), 2.0 * FRAME_US)
    }

    @Test fun `snapshot does not change while recording continues`() {
        val buffer = buffer(1)
        repeat(300) { buffer.add(frame(it)) }
        val clip = buffer.snapshot()!!
        val before = clip.frames.map { it.timeUs }
        for (i in 300 until 900) buffer.add(frame(i))
        assertEquals(before, clip.frames.map { it.timeUs })
        assertEquals(899 * FRAME_US, buffer.snapshot()!!.frames.last().timeUs)
    }

    @Test fun `length can go down and up again`() {
        val buffer = buffer(5)
        repeat(1_200) { buffer.add(frame(it)) }
        buffer.setLength(2_000_000)
        assertEquals(2_000_000, buffer.availableUs())
        assertTrue("an open replay must not hold more than it shows", buffer.snapshot()!!.firstVisible < 15)
        buffer.setLength(4_000_000)
        assertEquals(4_000_000, buffer.availableUs())
        buffer.setLength(30_000_000)
        assertEquals("cannot replay more than was recorded", 1_199 * FRAME_US, buffer.availableUs())
    }

    @Test fun `never keeps more than the longest length`() {
        val buffer = buffer(1)
        repeat(9_000) { buffer.add(frame(it)) } // 75 s
        buffer.setLength(60_000_000)
        assertTrue(buffer.availableUs() in 30_000_000..30_200_000)
    }

    @Test fun `memory limit wins over length`() {
        val buffer = buffer(30, maxBytes = 100_000)
        repeat(3_000) { buffer.add(frame(it, bytes = 1_000)) }
        assertTrue(buffer.snapshot()!!.frames.size in 85..100)
    }

    @Test fun `empty, and ignores frames before the first keyframe`() {
        val buffer = buffer(5)
        buffer.add(frame(7))
        assertNull(buffer.snapshot())
        assertEquals(0, buffer.availableUs())
        repeat(20) { buffer.add(frame(it)) }
        buffer.start(source())
        assertNull(buffer.snapshot())
    }
}

/**
 * Behaves like a phone's decoder: limited room, holds frames back before the first output,
 * and can only start at a keyframe.
 */
private class FakeDecoder(private val delay: Int, private val room: Int = 8) : FrameDecoder {
    val shown = CopyOnWriteArrayList<Long>()
    var decoded = 0
    var flushes = 0
    var closed = false
    private val held = ArrayDeque<Long>()
    private var ended = false
    private var lastFedUs = -1L

    override fun feed(frame: EncodedFrame): Boolean {
        check(!ended) { "fed after end of stream" }
        if (held.size >= delay + room) return false
        if (lastFedUs < 0) check(frame.isKeyframe) { "must start at a keyframe" }
        else check(frame.timeUs == lastFedUs + FRAME_US) { "gap in the input" }
        lastFedUs = frame.timeUs
        held.addLast(frame.timeUs)
        decoded++
        return true
    }

    override fun feedEnd(): Boolean {
        ended = true
        return true
    }

    override fun nextOutput(waitUs: Long) =
        if (held.isNotEmpty() && (ended || held.size > delay)) FrameDecoder.Output(0, held.removeFirst()) else null

    override fun release(output: FrameDecoder.Output, show: Boolean) {
        if (show) shown += output.timeUs
    }

    override fun flush() {
        held.clear()
        ended = false
        lastFedUs = -1
        flushes++
    }

    override fun close() {
        closed = true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class FrameStepperTest {
    private fun FakeDecoder.shownFrames() = shown.map { (it / FRAME_US).toInt() }

    @Test fun `every frame forwards then backwards, on fast and slow-start decoders`() {
        for (delay in listOf(0, 4, 16)) {
            val decoder = FakeDecoder(delay)
            val stepper = FrameStepper(clip(100), decoder)
            val order = (0..99) + (98 downTo 0)
            order.forEach { assertTrue(stepper.show(it)) }
            assertEquals(order, decoder.shownFrames())
        }
    }

    @Test fun `forward steps never restart the decoder`() {
        val decoder = FakeDecoder(4)
        val stepper = FrameStepper(clip(100), decoder)
        (0..99).forEach(stepper::show)
        assertEquals(0, decoder.flushes)
        assertEquals(100, decoder.decoded)
    }

    @Test fun `random jumps land on the exact frame`() {
        val decoder = FakeDecoder(6)
        val stepper = FrameStepper(clip(600), decoder)
        val order = List(500) { Random(it).nextInt(600) }
        order.forEach { assertTrue(stepper.show(it)) }
        assertEquals(order, decoder.shownFrames())
    }

    @Test fun `a long jump does not decode everything in between`() {
        val decoder = FakeDecoder(4)
        val stepper = FrameStepper(clip(3_600), decoder)
        stepper.show(0)
        stepper.show(3_000)
        assertTrue(decoder.decoded < 80)
    }

    @Test fun `a stalled decoder gives up instead of hanging`() {
        var now = 0L
        val stuck = object : FrameDecoder by FakeDecoder(0) {
            override fun nextOutput(waitUs: Long): FrameDecoder.Output? = null
        }
        assertFalse(FrameStepper(clip(30), stuck, nowMs = { now += 5; now }).show(3))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class ReplayPlayerTest {
    private val decoder = FakeDecoder(4)
    private val states = CopyOnWriteArrayList<ReplayPlayer.State>()

    private fun player(clip: ReplayClip, start: Int, speed: Float = 1f) =
        ReplayPlayer(clip, start, speed, { FrameStepper(clip, decoder) }, states::add)

    private fun waitFor(what: String, condition: (ReplayPlayer.State) -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (states.lastOrNull()?.let(condition) != true) {
            check(System.currentTimeMillis() < end) { "timed out: $what, last state ${states.lastOrNull()}" }
            Thread.sleep(2)
        }
    }

    @Test fun `fifty steps forward and back return to the same frame`() {
        val player = player(clip(200), 60)
        waitFor("start") { it.index == 60 }
        for (i in 61..110) { player.step(1); waitFor("step $i") { it.index == i } }
        for (i in 109 downTo 60) { player.step(-1); waitFor("back $i") { it.index == i } }
        player.close()
        assertTrue(decoder.closed)
        assertEquals((60..110) + (109 downTo 60), decoder.shown.map { (it / FRAME_US).toInt() })
    }

    @Test fun `stays inside the visible frames`() {
        val player = player(clip(100, first = 7), 99)
        player.step(5)
        waitFor("end") { it.index == 99 && !it.busy }
        player.seek(0)
        waitFor("first visible") { it.index == 7 }
        player.step(-1)
        waitFor("still first") { it.index == 7 && !it.busy }
        player.close()
    }

    @Test fun `play shows every frame at the right pace, stops at the end and can restart`() {
        val player = player(clip(61), 0, speed = 0.5f)
        waitFor("start") { it.index == 0 }
        val startNs = System.nanoTime()
        player.togglePlay()
        waitFor("end") { it.index == 60 && !it.playing }
        val ms = (System.nanoTime() - startNs) / 1_000_000
        assertEquals((0..60).toList(), decoder.shown.map { (it / FRAME_US).toInt() })
        assertTrue("took $ms ms", ms in 950..1_600) // 60 frames x 8.3 ms at half speed = 1000 ms
        player.togglePlay()
        waitFor("restarted") { it.index in 0..30 && it.playing }
        player.close()
    }

    @Test fun `reports a decoder failure`() {
        ReplayPlayer(clip(10), 0, 1f, { error("no decoder") }, states::add)
        waitFor("error") { it.error == "Replay failed: no decoder" }
    }
}
