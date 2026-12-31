package dev.instantreplay.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoomTest {
    @Test fun `the point between the fingers stays in place`() {
        val before = Zoom(2f, 0.1f, -0.2f)
        val after = before.change(1.5f, 0.2f, 0.1f, 0f, 0f)
        // The part of the picture under a screen point is (point - offset) / scale.
        assertEquals((0.2f - before.x) / before.scale, (0.2f - after.x) / after.scale, 0.0001f)
        assertEquals((0.1f - before.y) / before.scale, (0.1f - after.y) / after.scale, 0.0001f)
    }

    @Test fun `never shows an edge and never shrinks below normal`() {
        assertEquals(Zoom(2f, 0.5f, -0.5f), Zoom(2f).change(1f, 0f, 0f, 9f, -9f))
        assertEquals(Zoom(), Zoom(3f, 1f, 1f).change(0.1f, 0.3f, 0.3f, 0f, 0f))
        assertEquals(8f, Zoom(5f).change(10f, 0f, 0f, 0f, 0f).scale)
    }

    @Test fun `drag stops at the ends and turns back at once`() {
        val stepper = DragStepper(10f, position = 2, lastPosition = 5)
        assertNull(stepper.drag(9f))
        assertEquals(3, stepper.drag(2f))
        assertEquals(5, stepper.drag(500f))
        assertNull(stepper.drag(100f))
        assertEquals(4, stepper.drag(-11f))
        assertEquals(0, stepper.drag(-900f))
    }
}
