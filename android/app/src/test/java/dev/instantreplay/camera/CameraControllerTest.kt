package dev.instantreplay.camera

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CameraControllerTest {
    @Test fun `Android 10 zooms into the middle of the sensor`() {
        val sensor = Rect(0, 0, 4000, 3000)
        assertEquals(Rect(1000, 750, 3000, 2250), CameraController.centerOf(sensor, 2f))
        assertEquals(sensor, CameraController.centerOf(sensor, 1f))
    }
}
