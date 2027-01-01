package dev.instantreplay.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomMarksTest {
    private val main = CameraMode("0", 1920, 1080, 60, false)

    @Test fun `a mark for each tenth, starting with the full ultrawide picture`() {
        assertEquals(listOf(0.47f, 0.6f, 0.7f, 0.8f, 0.9f, 1f), ZoomMarks.from(0.47f, canCrop = true))
        assertEquals(listOf(0.6f, 0.7f, 0.8f, 0.9f, 1f), ZoomMarks.from(0.6f, canCrop = true))
    }

    @Test fun `only both ends if the phone cannot crop, and nothing without the lens`() {
        assertEquals(listOf(0.5f, 1f), ZoomMarks.from(0.5f, canCrop = false))
        assertEquals(emptyList<Float>(), ZoomMarks.from(null, canCrop = false))
        assertEquals(1f, ZoomMarks.nearest(emptyList(), 0.5f))
        assertEquals(0.5f, ZoomMarks.nearest(listOf(0.5f, 1f), 0.6f))
    }

    @Test fun labels() = assertEquals(listOf("0.5×", "0.9×", "1×"), listOf(0.47f, 0.9f, 1f).map(ZoomMarks::label))

    @Test fun `a separate camera is cropped, a combined camera zooms out`() {
        val separate = main.copy(cameraId = "2", view = 0.5f)
        assertEquals(listOf(1f, 1.6f, 2f), listOf(0.5f, 0.8f, 1f).map(separate::cameraZoom))
        val combined = main.copy(view = 0.6f, zoomRatio = 0.6f)
        assertEquals(0.6f, combined.cameraZoom(0.6f))
        assertEquals(0.8f, combined.cameraZoom(0.8f), 0.001f)
        assertEquals("from the main lens, if the camera is already running", 0.6f, main.cameraZoom(0.6f))
        assertEquals(1f, main.cameraZoom(1f))
    }

    @Test fun `only a combined camera in the same mode changes the lens without a restart`() {
        val combined = main.copy(view = 0.6f, zoomRatio = 0.6f)
        assertTrue(combined.sharesSession(main))
        assertFalse(combined.copy(fps = 30, cameraFps = 30).sharesSession(main))
        assertFalse(main.copy(cameraId = "2", view = 0.5f).sharesSession(main))
        assertFalse(main.copy(view = 0.5f, physicalId = "5").sharesSession(main))
    }
}
