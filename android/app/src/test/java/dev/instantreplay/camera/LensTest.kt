package dev.instantreplay.camera

import dev.instantreplay.camera.Lens.Companion.Optics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LensTest {
    private val main = Optics("0", 4.3f, 5.6f)
    private val ultrawide = Optics("2", 1.8f, 4.7f)
    private val telephoto = Optics("3", 6f, 3.7f)

    @Test fun `S10e has a separate ultrawide camera`() {
        val lens = Lens.ultrawides(main, minZoom = 1f, separate = listOf(ultrawide), inside = emptyList()).single()
        assertEquals("2", lens.cameraId)
        assertEquals(1f, lens.zoomRatio)
        assertEquals(0.5f, lens.view, 0.05f)
    }

    @Test fun `a separate camera comes before zooming out`() {
        val lenses = Lens.ultrawides(main, minZoom = 0.6f, separate = listOf(telephoto, ultrawide), inside = listOf(ultrawide))
        assertEquals(listOf("2", Lens("0", 0.6f, 0.6f)), listOf(lenses[0].cameraId, lenses[1]))
        assertEquals(2, lenses.size)
    }

    @Test fun `tells which lens is really in use`() {
        assertEquals(listOf(true, false, false), listOf(ultrawide, main, telephoto).map { Lens.isUltrawide(main, it) })
    }

    @Test fun `a lens inside the main camera is the last resort`() {
        val lens = Lens.ultrawides(main, 1f, listOf(telephoto), listOf(main.copy(id = "4"), ultrawide.copy(id = "5"))).single()
        assertEquals("0" to "5", lens.cameraId to lens.physicalId)
    }

    @Test fun `phones without an ultrawide lens get none`() {
        assertEquals(emptyList<Lens>(), Lens.ultrawides(main, 1f, listOf(telephoto, main.copy(id = "1")), emptyList()))
        assertNull(Lens("0").physicalId)
    }
}
