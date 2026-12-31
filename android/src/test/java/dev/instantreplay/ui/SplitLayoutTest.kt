package dev.instantreplay.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutTest {
    private val tall = 9f / 16
    private val wide = 16f / 9

    @Test fun `upright phone with upright video is side by side`() {
        val s = SplitLayout.arrange(360f, 500f, tall, tall)
        assertEquals(s.live.y, s.replay.y, 0.01f)
        assertEquals(178f, s.live.width, 0.01f)
    }

    @Test fun `sideways phone is side by side`() {
        val s = SplitLayout.arrange(720f, 220f, wide, wide)
        assertEquals(s.live.y, s.replay.y, 0.01f)
        assertTrue(s.replay.x >= s.live.x + s.live.width)
    }

    @Test fun `wide videos on a tall screen are stacked`() {
        val s = SplitLayout.arrange(600f, 900f, wide, wide)
        assertEquals(s.live.x, s.replay.x, 0.01f)
        assertTrue(s.replay.y >= s.live.y + s.live.height)
    }

    @Test fun `panes keep their shape and stay inside`() {
        for ((w, h) in listOf(360f to 500f, 720f to 220f, 800f to 1000f)) for (a in listOf(tall, wide)) {
            val s = SplitLayout.arrange(w, h, tall, a)
            assertEquals(a, s.replay.width / s.replay.height, 0.01f)
            for (p in listOf(s.live, s.replay)) {
                assertTrue(p.x >= -0.01f && p.y >= -0.01f && p.x + p.width <= w + 0.01f && p.y + p.height <= h + 0.01f)
            }
        }
    }
}
