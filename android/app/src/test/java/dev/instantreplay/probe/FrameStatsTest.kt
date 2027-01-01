package dev.instantreplay.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameStatsTest {
    private fun frames(count: Int, fps: Int) = List(count) { it * 1_000_000L / fps }

    @Test fun `steady 240 fps passes`() {
        val s = FrameStats.from(frames(1200, 240), 240)
        assertEquals(240.0, s.measuredFps, 0.1)
        assertEquals(0, s.missedFrames)
        assertTrue(s.meets(240))
    }

    @Test fun `phone that delivers 30 fps in a 60 fps mode fails`() {
        val s = FrameStats.from(frames(150, 30), 60)
        assertEquals(30.0, s.measuredFps, 0.1)
        assertEquals(149, s.missedFrames)
        assertFalse(s.meets(60))
    }

    @Test fun `counts a single gap`() {
        val s = FrameStats.from(frames(100, 60).filterIndexed { i, _ -> i !in 50..51 }, 60)
        assertEquals(2, s.missedFrames)
        assertEquals(50.0, s.longestGapMs, 0.1)
    }

    @Test fun `no frames does not crash`() {
        assertFalse(FrameStats.from(emptyList(), 60).meets(60))
        assertFalse(FrameStats.from(listOf(5L), 60).meets(60))
    }
}
