package dev.instantreplay.codec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingClockTest {
    private val clock = RecordingClock(fps = 100, maxUs = 1_000_000) // one frame = 10,000 us

    @Test fun `starts at zero on the first keyframe`() {
        assertNull(clock.accept(500_000, isKeyframe = false))
        assertEquals(0L, clock.accept(510_000, isKeyframe = true))
        assertEquals(10_000L, clock.accept(520_000, isKeyframe = false))
        assertEquals(20_000, clock.recordedUs)
    }

    @Test fun `pause removes the gap and resumes on a keyframe`() {
        clock.accept(0, true)
        clock.accept(10_000, false)
        clock.pause()
        assertNull(clock.accept(20_000, true))
        assertTrue(clock.isPaused)
        clock.resume()
        assertNull(clock.accept(5_000_000, false)) // cannot be decoded without a keyframe
        assertEquals(20_000L, clock.accept(5_010_000, true))
        assertEquals(30_000L, clock.accept(5_020_000, false))
    }

    @Test fun `file times always increase across many pauses`() {
        val saved = mutableListOf<Long>()
        for (i in 0 until 90) {
            if (i % 20 == 10) clock.pause()
            if (i % 20 == 13) clock.resume()
            clock.accept(i * 10_007L, i % 5 == 0)?.let(saved::add)
        }
        assertTrue(saved.size > 40)
        assertTrue(saved.zipWithNext().all { (a, b) -> b > a && b - a < 11_000 })
    }

    @Test fun `pausing before the first frame still starts at zero`() {
        clock.pause()
        clock.resume()
        assertEquals(0L, clock.accept(77_000, true))
    }

    @Test fun `stops at the limit and stays stopped`() {
        val saved = (0 until 150).mapNotNull { clock.accept(it * 10_000L, it % 15 == 0) }
        assertEquals(100, saved.size)
        assertEquals(1_000_000, clock.recordedUs)
        assertTrue(clock.limitReached)
        assertNull(clock.accept(9_000_000, true))
    }

    @Test fun `limit follows free storage during a recording`() {
        clock.accept(0, true)
        clock.maxUs = 30_000_000_000 // more than eight hours
        assertEquals(20_000_000_000, clock.accept(20_000_000_000, false))
        clock.maxUs = clock.recordedUs
        assertNull(clock.accept(20_000_010_000, false))
        assertTrue(clock.limitReached)
    }

    @Test fun `sound follows the video through a pause`() {
        clock.accept(100_000, true)
        clock.accept(110_000, false)
        assertFalse(clock.isDecided(115_000))
        clock.pause()
        clock.accept(120_000, false)
        clock.resume()
        clock.accept(500_000, false)
        clock.accept(510_000, true)
        clock.accept(520_000, false)
        // Sound arrives late, after the pause is already over.
        assertTrue(clock.isDecided(115_000))
        assertNull(clock.audioFileTime(90_000)) // before the recording
        assertEquals(5_000L, clock.audioFileTime(105_000))
        assertEquals(15_000L, clock.audioFileTime(115_000))
        assertNull(clock.audioFileTime(125_000)) // paused
        assertNull(clock.audioFileTime(505_000)) // still waiting for a keyframe
        assertEquals(22_000L, clock.audioFileTime(512_000))
    }

    @Test fun `sound and video stay in sync through many pauses`() {
        val clock = RecordingClock(fps = 120, maxUs = Long.MAX_VALUE)
        val video = mutableMapOf<Long, Long>()
        val sound = mutableListOf<Pair<Long, Long>>()
        val waiting = ArrayDeque<Long>()
        var nextSound = 3_000L
        for (i in 0 until 12_000) {
            if (i % 700 == 300) clock.pause()
            if (i % 700 == 450) clock.resume()
            val now = i * 8_333L
            clock.accept(now, i % 15 == 0)?.let { video[now] = it }
            while (nextSound < now + 50_000) { waiting.addLast(nextSound); nextSound += 21_333 }
            while (waiting.isNotEmpty() && clock.isDecided(waiting.first())) {
                val time = waiting.removeFirst()
                clock.audioFileTime(time)?.let { sound += time to it }
            }
        }
        assertTrue(sound.size > 2_000)
        assertTrue("sound times must increase", sound.zipWithNext().all { (a, b) -> b.second > a.second })
        for ((heard, saved) in sound) {
            val frame = heard / 8_333 * 8_333
            assertEquals("same delay as the picture at that moment", heard - frame, saved - video.getValue(frame))
        }
    }

    @Test fun `audio clock is steady, follows drift and skips lost sound`() {
        val audio = AudioClock(48_000)
        var last = Long.MIN_VALUE
        for (i in 0 until 50_000) {
            val real = (i * 21_333.3 * 1.0001).toLong() // hardware runs 0.01% slow: 100 ms over this test
            val time = audio.timeFor(real + (i * 7919 % 4_000) - 2_000, 1024)
            assertTrue(time > last)
            last = time
            assertTrue("off by ${time - real}", kotlin.math.abs(time - real) < 3_000)
        }
        assertEquals(last + 500_000, audio.timeFor(last + 500_000, 1024))
    }

    @Test fun `finds which clock the video uses`() {
        assertEquals(0, AudioClock.videoOffsetUs(1_000_000, 1_020_000, 9_000_000))
        assertEquals(7_980_000, AudioClock.videoOffsetUs(8_990_000, 1_020_000, 9_000_000))
        assertEquals(0, AudioClock.videoOffsetUs(990_000, 1_000_000, 1_000_000))
    }

    @Test fun `paused time does not count towards the limit`() {
        clock.accept(0, true)
        clock.pause()
        clock.resume()
        clock.accept(60_000_000, true)
        assertFalse(clock.limitReached)
    }
}
