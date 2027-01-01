package dev.instantreplay.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ModeCalibratorTest {
    private fun mode(w: Int, h: Int, fps: Int) = CameraMode("0", w, h, fps, fps > 60)

    @Test fun `S10e skips the 240 fps mode that only delivers 120`() {
        val tested = mutableListOf<CameraMode>()
        val s10e = listOf(
            mode(1920, 1080, 240), mode(1920, 1080, 120), mode(1920, 1080, 30),
            mode(1280, 720, 240), mode(1280, 720, 120))
        val working = ModeCalibrator.findWorking(s10e) { tested += it; it.fps <= 120 }
        val sixty = CameraMode("0", 1920, 1080, fps = 60, highSpeed = true, cameraFps = 120)
        assertEquals(listOf(mode(1920, 1080, 120), sixty), working)
        assertEquals(listOf(mode(1920, 1080, 240), mode(1920, 1080, 120), sixty), tested)
        val selection = CameraModeSelector.select(working)
        assertEquals(mode(1920, 1080, 120), selection.default)
        assertEquals(listOf(mode(1920, 1080, 120), sixty), selection.menu)
    }

    @Test fun `larger sizes are tested only at 60 fps or faster`() {
        val working = ModeCalibrator.findWorking(listOf(
            mode(3840, 2160, 60), mode(3840, 2160, 30), mode(2560, 1440, 30), mode(1920, 1080, 60))) { true }
        assertEquals(listOf(mode(1920, 1080, 60), mode(3840, 2160, 60)), working)
    }

    @Test fun `a real 60 fps mode is preferred over dropping frames`() {
        val working = ModeCalibrator.findWorking(listOf(mode(1920, 1080, 240), mode(1920, 1080, 60))) { true }
        val halved = mode(1920, 1080, 240).savedAt(120)!!
        assertEquals(listOf(mode(1920, 1080, 240), halved, mode(1920, 1080, 60)), working)
        assertEquals(working, CameraModeSelector.select(working).menu)
    }

    @Test fun `60 fps is left out if it does not work, and not listed twice`() {
        val broken = ModeCalibrator.findWorking(listOf(mode(1920, 1080, 120))) { it.fps == 120 }
        assertEquals(listOf(mode(1920, 1080, 120)), CameraModeSelector.select(broken).menu)
        val only60 = ModeCalibrator.findWorking(listOf(mode(1920, 1080, 60), mode(3840, 2160, 60))) { true }
        assertEquals(listOf(mode(1920, 1080, 60), mode(3840, 2160, 60)), CameraModeSelector.select(only60).menu)
    }

    @Test fun `the first working way to use the ultrawide lens wins, even if a later one claims to be faster`() {
        val separate = listOf(mode(1920, 1080, 30).copy(cameraId = "2", view = 0.5f))
        val zoomed = listOf(mode(1920, 1080, 120).copy(view = 0.6f, zoomRatio = 0.6f))
        var tested = 0
        fun test(vararg ways: List<CameraMode>) = ModeCalibrator.firstWorking(ways.asSequence().onEach { tested++ })
        assertEquals(separate, test(separate, zoomed))
        assertEquals("testing takes time", 1, tested)
        assertEquals(zoomed, test(emptyList(), zoomed))
        assertEquals(emptyList<CameraMode>(), test())
    }

    @Test fun `a choice saved by an older version is still read`() {
        assertEquals(listOf(mode(1920, 1080, 120)), ModeStore.decode("1920,1080,120,120,true,0"))
    }

    @Test fun `modes survive being stored`() {
        val modes = listOf(mode(1920, 1080, 30).copy(cameraId = "2", view = 0.47f), mode(1920, 1080, 60).copy(view = 0.6f, zoomRatio = 0.6f),
            mode(1920, 1080, 30).copy(view = 0.5f, physicalId = "5"),
            mode(1920, 1080, 120), mode(1920, 1080, 120).savedAt(60)!!, mode(3840, 2160, 60))
        assertEquals(modes, ModeStore.decode(ModeStore.encode(modes)))
        assertEquals(emptyList<CameraMode>(), ModeStore.decode("broken;1,2,x,true,0"))
    }
}
