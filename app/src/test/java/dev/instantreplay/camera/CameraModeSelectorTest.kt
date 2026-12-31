package dev.instantreplay.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraModeSelectorTest {
    private fun mode(w: Int, h: Int, fps: Int, highSpeed: Boolean = fps > 60) =
        CameraMode("0", w, h, fps, highSpeed)

    @Test fun `default is 1080p at its fastest rate, even if 720p is faster`() {
        val s = CameraModeSelector.select(
            listOf(mode(1920, 1080, 60), mode(1280, 720, 240), mode(1920, 1080, 120), mode(3840, 2160, 60)))
        assertEquals(mode(1920, 1080, 120), s.default)
        assertEquals(mode(1280, 720, 240), s.fasterBelowDefault)
    }

    @Test fun `1080p falls back to 30 fps`() {
        assertEquals(mode(1920, 1080, 30), CameraModeSelector.select(listOf(mode(1920, 1080, 30))).default)
    }

    @Test fun `higher sizes need 60 fps and appear once at their best rate`() {
        val s = CameraModeSelector.select(listOf(
            mode(3840, 2160, 60), mode(3840, 2160, 120), mode(2560, 1440, 60), mode(3200, 1800, 30)))
        assertEquals(listOf(mode(2560, 1440, 60), mode(3840, 2160, 120)), s.higherResolutions)
    }

    @Test fun `normal session wins a tie`() {
        val s = CameraModeSelector.select(listOf(mode(1920, 1080, 60, true), mode(1920, 1080, 60, false)))
        assertEquals(mode(1920, 1080, 60, false), s.default)
    }

    @Test fun `nothing working gives no default`() {
        val s = CameraModeSelector.select(emptyList())
        assertNull(s.default)
        assertEquals(emptyList<CameraMode>(), s.higherResolutions)
    }
}
