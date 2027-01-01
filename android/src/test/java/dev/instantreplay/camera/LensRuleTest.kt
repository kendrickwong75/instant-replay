package dev.instantreplay.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LensRuleTest {
    private fun mode(height: Int, fps: Int, view: Float = 0.5f) =
        CameraMode("0", height * 16 / 9, height, fps, fps > 60, view = view)
    private fun main(height: Int, fps: Int) = mode(height, fps, view = 1f)

    @Test fun `the same mode is used without a message`() {
        val used = LensRule.ultrawideFor(main(2160, 60), listOf(mode(1080, 120), mode(1080, 60), mode(2160, 60)))!!
        assertEquals(mode(2160, 60), used)
        assertNull(LensRule.notice(main(2160, 60), used))
    }

    @Test fun `frame rate comes before size`() {
        val used = LensRule.ultrawideFor(main(2160, 120), listOf(mode(1080, 240), mode(1080, 120), mode(2160, 60)))!!
        assertEquals(mode(1080, 120), used)
        assertEquals("Ultrawide has no 4K · 120 fps.\nUsing 1080p · 120 fps.", LensRule.notice(main(2160, 120), used))
    }

    @Test fun `S10e drops to 30 fps and says so`() {
        val used = LensRule.ultrawideFor(main(1080, 120), listOf(mode(1080, 30)))!!
        assertEquals("Ultrawide has no 1080p · 120 fps.\nUsing 1080p · 30 fps.", LensRule.notice(main(1080, 120), used))
    }

    @Test fun `never a larger size, and nothing without the lens`() {
        assertEquals(mode(1080, 60), LensRule.ultrawideFor(main(1080, 240), listOf(mode(1080, 60), mode(2160, 120))))
        assertNull(LensRule.ultrawideFor(main(1080, 120), emptyList()))
    }
}
