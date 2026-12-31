package dev.instantreplay.codec

import dev.instantreplay.ui.formatTime
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingLimitTest {
    private fun minutes(freeBytes: Long) = RecordingLimit.remainingUs(freeBytes, 30_000_000) / 60_000_000.0

    @Test fun `only storage limits the length`() {
        assertEquals(200.8, minutes(50_000_000_000), 0.5) // over three hours in one file
        assertEquals(2.8, minutes(1_000_000_000), 0.1)
    }

    @Test fun `no room when nearly full`() = assertEquals(0.0, minutes(200_000_000), 0.0)

    @Test fun `long times show hours`() {
        assertEquals("59:59", formatTime(3_599_000_000))
        assertEquals("1:02:03", formatTime(3_723_000_000))
    }

    @Test fun `fps meter uses the last second`() {
        val meter = FpsMeter()
        assertEquals(0.0, meter.fps(), 0.0)
        repeat(100) { meter.add(it * 33_333L) }
        repeat(240) { meter.add(3_300_000 + it * 8_333L) }
        assertEquals(120.0, meter.fps(), 0.5)
    }
}
