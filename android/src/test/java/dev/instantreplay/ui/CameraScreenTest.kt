package dev.instantreplay.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import android.net.Uri
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.Heat
import dev.instantreplay.codec.SavedClip
import dev.instantreplay.replay.ReplayUiState
import dev.instantreplay.ui.CameraUiState.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class CameraScreenTest {
    @get:Rule val screen = createAndroidComposeRule<ComponentActivity>()
    private val mode = CameraMode("0", 1920, 1080, 120, true)
    private val taps = mutableListOf<String>()

    private var replay by mutableStateOf(ReplayUiState())
    private var seconds by mutableStateOf(5)
    private var previewsCreated = 0
    private var replaysCreated = 0

    private fun show(state: CameraUiState, liveIsWide: Boolean = false, showDetails: Boolean = false) = screen.setContent {
        CameraScreen(
            state, replay, liveIsWide = liveIsWide, showDetails = showDetails, replaySeconds = seconds, attachPreview = { previewsCreated++ }, attachReplay = { replaysCreated++ },
            actions = CameraActions(
                record = { taps += "record" }, pause = { taps += "pause" }, recheck = { taps += "recheck" },
                retry = { taps += "retry" }, replayLength = { taps += "length $it"; seconds = (seconds + it).coerceIn(1, 30) },
                openReplay = { taps += "open" }, closeReplay = { taps += "close" }, step = { taps += "step $it" },
                deleteLast = { taps += "delete" }, play = { taps += "play" }, speed = { taps += "speed" },
                seek = { taps += "seek $it" }, saveFrame = { taps += "photo" }, saveReplay = { taps += "video" }, moveControls = { taps += it.name },
                toggleDetails = { taps += "details" },
            ),
        )
    }

    private val openReplay = ReplayUiState(open = true, position = 213, count = 600, timeFromEndUs = -3_217_000)

    private fun tap(description: String) = screen.onNodeWithContentDescription(description).performClick()

    private fun checkSplitScreen(liveIsWide: Boolean) {
        val state = CameraUiState(Status.RECORDING, mode, listOf(mode), recordedUs = 61_000_000, replayUs = 5_000_000)
        show(state, liveIsWide)
        replay = openReplay
        screen.onNodeWithText("-3.217 s").assertIsDisplayed()
        screen.onNodeWithText("214/600").assertIsDisplayed()
        screen.onNodeWithText("REC  1:01").assertIsDisplayed()
        val controls = listOf("Previous frame", "Next frame", "Play replay", "Replay speed",
            "Pause recording", "Stop recording", "Close replay")
        controls.forEach { screen.onNodeWithContentDescription(it).assertIsDisplayed() }
        for (name in controls) {
            val size = screen.onNodeWithContentDescription(name).fetchSemanticsNode().size
            val dp = screen.density.density
            assertTrue("$name is squeezed: $size", size.width / dp >= 44 && size.height / dp in 40f..60f)
        }
        screen.onNodeWithText("Close Replay").assertIsDisplayed()
        screen.onNodeWithText("Latest").assertDoesNotExist()
        controls.forEach(::tap)
        assertEquals(listOf("step -1", "step 1", "play", "speed", "pause", "record", "close"), taps)
        assertEquals("opening replay must not recreate the live preview", 1, previewsCreated)
    }

    @Config(qualifiers = "w360dp-h760dp-port")
    @Test fun `split screen fits an upright S10e`() = checkSplitScreen(liveIsWide = false)

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `split screen fits a sideways S10e`() = checkSplitScreen(liveIsWide = true)

    @Config(qualifiers = "w800dp-h1280dp-port")
    @Test fun `split screen fits an upright tablet`() = checkSplitScreen(liveIsWide = false)

    @Config(qualifiers = "w1280dp-h800dp-land")
    @Test fun `split screen fits a sideways tablet`() = checkSplitScreen(liveIsWide = true)

    private val clip = SavedClip(Uri.parse("content://media/7"), "Replay_1.mp4")

    @Test fun `delete last asks first and names the video`() {
        show(CameraUiState(Status.READY, mode, listOf(mode), lastClip = clip))
        screen.onNodeWithText("Delete last").performClick()
        screen.onNodeWithText("Replay_1.mp4", substring = true).assertIsDisplayed()
        assertEquals("must not delete before the answer", emptyList<String>(), taps)
        screen.onNodeWithText("Keep").performClick()
        assertEquals(emptyList<String>(), taps)
        screen.onNodeWithText("Delete last").performClick()
        screen.onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete"), taps)
        screen.onNodeWithText("Delete the last video?").assertDoesNotExist()
    }

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `split screen shows only the most urgent warning`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), heat = Heat.HOT, noSoundReason = "microphone stopped"), true)
        replay = openReplay
        screen.onNodeWithText("Phone is hot").assertIsDisplayed()
        screen.onNodeWithText("No sound", substring = true).assertDoesNotExist()
        screen.onNodeWithContentDescription("Close replay").assertIsDisplayed()
    }

    private val recording = CameraUiState(Status.RECORDING, mode, listOf(mode), recordedUs = 61_000_000, replayUs = 5_000_000)
    private val picture get() = screen.onNodeWithContentDescription("Replay picture")

    private fun checkLargeReplay(wide: Boolean) {
        show(recording, wide)
        replay = openReplay.copy(aspect = if (wide) 16f / 9 else 9f / 16)
        val before = picture.fetchSemanticsNode().size
        picture.performClick()
        val after = picture.fetchSemanticsNode().size
        assertTrue("$before to $after", after.width * after.height > 2 * before.width * before.height)
        screen.onNodeWithText("REC  1:01").assertIsDisplayed()
        val bounds = picture.fetchSemanticsNode().boundsInRoot
        for (name in listOf("Stop recording", "Previous frame", "Play replay", "Next frame", "Close replay", "Replay position")) {
            val button = screen.onNodeWithContentDescription(name).assertIsDisplayed().fetchSemanticsNode()
            assertTrue("$name covers the picture", !button.boundsInRoot.overlaps(bounds))
            assertTrue("$name is squeezed", button.size.width / screen.density.density >= 44)
        }
        tap("Stop recording")
        tap("Next frame")
        assertEquals(listOf("record", "step 1"), taps)
        picture.performClick()
        assertEquals(before, picture.fetchSemanticsNode().size)
        assertEquals("must not recreate the live preview", 1, previewsCreated)
        assertEquals("must not recreate the replay", 1, replaysCreated)
    }

    @Config(qualifiers = "w360dp-h760dp-port")
    @Test fun `large replay on an upright S10e`() = checkLargeReplay(wide = false)

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `large replay on a sideways S10e`() = checkLargeReplay(wide = true)

    @Config(qualifiers = "w800dp-h1280dp-port")
    @Test fun `large replay on an upright tablet`() = checkLargeReplay(wide = false)

    @Test fun `back leaves the large replay first, and closing resets it`() {
        show(recording)
        replay = openReplay
        val before = picture.fetchSemanticsNode().size
        picture.performClick()
        screen.waitForIdle()
        screen.runOnUiThread { screen.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(before, picture.fetchSemanticsNode().size)
        picture.performClick()
        replay = ReplayUiState()
        screen.waitForIdle()
        replay = openReplay
        assertEquals(before, picture.fetchSemanticsNode().size)
    }

    @Test fun `dragging sideways steps through frames and does not enlarge`() {
        show(recording)
        replay = openReplay
        val before = picture.fetchSemanticsNode().size
        picture.performTouchInput {
            down(center)
            repeat(30) { moveBy(Offset(-4.dp.toPx(), 0f)) }
            up()
        }
        val seeks = taps.map { it.removePrefix("seek ").toInt() }
        assertTrue("$seeks", seeks.size in 10..15 && seeks.first() == 212)
        assertEquals("one frame at a time", seeks.indices.map { 212 - it }, seeks)
        assertEquals(before, picture.fetchSemanticsNode().size)
    }

    @Test fun `pinch zooms, survives stepping, and can be reset`() {
        show(recording)
        replay = openReplay
        screen.onNodeWithContentDescription("Reset zoom").assertDoesNotExist()
        picture.performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(60f, 0f), center + Offset(20f, 0f), center + Offset(60f, 0f))
        }
        assertEquals("a pinch is neither a tap nor a step", emptyList<String>(), taps)
        screen.onNodeWithContentDescription("Reset zoom").assertIsDisplayed()
        replay = openReplay.copy(position = 100)
        tap("Reset zoom")
        screen.onNodeWithContentDescription("Reset zoom").assertDoesNotExist()
    }

    @Test fun `saves a frame or the replay and shows the result`() {
        show(recording)
        replay = openReplay
        tap("Save from replay")
        screen.onNodeWithText("Save this frame as a photo").performClick()
        tap("Save from replay")
        screen.onNodeWithText("Save this replay as a video").performClick()
        assertEquals(listOf("photo", "video"), taps)
        replay = openReplay.copy(saving = true)
        screen.onNodeWithText("Saving…").assertIsDisplayed()
        replay = ReplayUiState(notice = "Saved to Pictures")
        screen.onNodeWithText("Saved to Pictures").assertIsDisplayed()
    }

    @Test fun `technical details are hidden unless chosen, but a slow camera always warns`() {
        show(CameraUiState(Status.READY, mode, listOf(mode), 97.0))
        screen.onNodeWithText("Only 97 fps").assertIsDisplayed()
        replay = openReplay.copy(stepMs = 42)
        screen.onNodeWithText("42 ms").assertDoesNotExist()
        replay = ReplayUiState()
        screen.onNodeWithText("1080p · 120 fps  ▾").performClick()
        screen.onNodeWithText("Show technical details").performClick()
        assertEquals(listOf("details"), taps)
    }

    @Test fun `technical details can be shown`() {
        show(CameraUiState(Status.READY, mode, listOf(mode), 119.8), showDetails = true)
        screen.onNodeWithText("measured 120").assertIsDisplayed()
        replay = openReplay.copy(stepMs = 42)
        screen.onNodeWithText("42 ms").assertIsDisplayed()
    }

    private val recordButton get() = screen.onNodeWithContentDescription("Start recording")

    /** Center of the record button, as a fraction of the screen. */
    private fun recordPosition(): Offset {
        screen.waitForIdle()
        val all = screen.onRoot().fetchSemanticsNode().size
        val center = recordButton.fetchSemanticsNode().boundsInRoot.center
        return Offset(center.x / all.width, center.y / all.height)
    }

    private fun dragRecord(xDp: Int, yDp: Int) = recordButton.performTouchInput {
        down(center)
        repeat(20) { moveBy(Offset(xDp.dp.toPx() / 20, yDp.dp.toPx() / 20)) }
        up()
    }

    private val ready = CameraUiState(Status.READY, mode, listOf(mode), replayUs = 5_000_000, lastClip = clip, message = "Saved to Movies")

    /** Everything must be visible, inside the screen, and not on top of anything else. */
    private fun checkNothingOverlaps(vararg names: String) {
        val screenBounds = screen.onRoot().fetchSemanticsNode().boundsInRoot
        val bounds = names.associateWith {
            val node = screen.onNode(hasContentDescription(it) or hasText(it, substring = true)).assertIsDisplayed().fetchSemanticsNode()
            val box = node.boundsInRoot
            assertTrue("$it is cut off", screenBounds.contains(box.topLeft) && box.right <= screenBounds.right && box.bottom <= screenBounds.bottom)
            box
        }
        for ((a, boxA) in bounds) for ((b, boxB) in bounds) if (a < b) assertTrue("$a covers $b", !boxA.overlaps(boxB))
    }

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `sideways controls start bottom right and snap to the nearest corner`() {
        show(ready, liveIsWide = true)
        val everything = arrayOf("Start recording", "Shorter replay", "Longer replay", "Delete last", "Replay 5 s", "Saved to Movies", "1080p")
        assertTrue("${recordPosition()}", recordPosition().let { it.x > 0.9f && it.y > 0.8f })
        checkNothingOverlaps(*everything)
        dragRecord(-500, -20)
        assertTrue("${recordPosition()}", recordPosition().let { it.x < 0.1f && it.y > 0.8f })
        checkNothingOverlaps(*everything)
        dragRecord(40, -200)
        assertTrue("${recordPosition()}", recordPosition().let { it.x < 0.1f && it.y < 0.2f })
        checkNothingOverlaps(*everything)
        fun menuY() = screen.onNodeWithText("1080p", substring = true).fetchSemanticsNode().boundsInRoot.center.y /
            screen.onRoot().fetchSemanticsNode().size.height
        assertTrue(menuY() < 0.3f)
        dragRecord(620, 0) // switches places with the menu
        assertTrue("${recordPosition()}", recordPosition().let { it.x > 0.9f && it.y < 0.2f })
        assertTrue(menuY() > 0.7f)
        checkNothingOverlaps(*everything)
        screen.onNodeWithText("1080p", substring = true).performClick()
        screen.onNodeWithText("Diagnostics").assertIsDisplayed()
        screen.onNodeWithText("Check camera speeds again").performClick()
        assertEquals("recheck", taps.removeAt(taps.lastIndex))
        dragRecord(0, 250)
        assertTrue("${recordPosition()}", recordPosition().let { it.x > 0.9f && it.y > 0.8f })
        assertTrue("the menu must return", menuY() < 0.3f)
        dragRecord(-60, -30)
        assertTrue("${recordPosition()}", recordPosition().let { it.x > 0.9f && it.y > 0.8f })
        assertEquals("a drag must not start a recording",
            listOf("BOTTOM_LEFT", "TOP_LEFT", "TOP_RIGHT", "BOTTOM_RIGHT", "BOTTOM_RIGHT"), taps)
        recordButton.performClick()
        tap("Longer replay")
        assertEquals(listOf("record", "length 1"), taps.takeLast(2))
    }

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `sideways recording controls fit in every corner and survive a replay`() {
        show(recording.copy(heat = Heat.HOT, message = "Low storage: room for 9:59"), true)
        val everything = arrayOf("Stop recording", "Pause recording", "Longer replay", "REC", "Low storage", "1080p")
        checkNothingOverlaps(*everything)
        for ((x, y) in listOf(0 to -250, -600 to 250, 0 to -250)) {
            screen.onNodeWithContentDescription("Stop recording").performTouchInput {
                down(center); repeat(10) { moveBy(Offset(x.dp.toPx() / 10, y.dp.toPx() / 10)) }; up()
            }
            screen.waitForIdle()
            checkNothingOverlaps(*everything)
        }
        replay = openReplay
        screen.waitForIdle()
        replay = ReplayUiState()
        screen.waitForIdle()
        val box = screen.onNodeWithContentDescription("Stop recording").fetchSemanticsNode().boundsInRoot
        assertTrue("$box", box.left < 100 && box.top < 100)
        assertEquals(listOf("TOP_RIGHT", "BOTTOM_LEFT", "TOP_LEFT"), taps)
    }

    @Config(qualifiers = "w360dp-h760dp-port")
    @Test fun `upright controls stay centered and cannot be dragged`() {
        show(ready)
        dragRecord(-100, -300)
        assertEquals(0.5f, recordPosition().x, 0.01f)
        assertTrue(taps.none { it.contains("LEFT") })
    }

    private fun checkZoomScale(corner: Corner) {
        val wide = mode.copy(cameraId = "2", fps = 30, highSpeed = false, view = 0.47f)
        val marks = listOf(0.47f, 0.6f, 0.7f, 0.8f, 0.9f, 1f)
        var state by mutableStateOf(CameraUiState(Status.READY, mode, listOf(mode), lastClip = clip, replayUs = 1, zoomMarks = marks))
        val zooms = mutableListOf<Float>()
        val actions = CameraActions(
            // Like the engine, which restarts the camera for another lens.
            zoom = { zooms += it; state = state.copy(zoom = it, status = Status.STARTING) },
            mode = { taps += "mode ${it.fps}" }, clearLensNotice = { state = state.copy(notice = null) })
        screen.setContent { CameraScreen(state, replay, 5, {}, {}, actions, liveIsWide = true, firstCorner = corner) }
        fun swipe(dp: Int) {
            screen.onNodeWithContentDescription("Camera zoom").performTouchInput {
                down(center)
                repeat(20) { moveBy(Offset(dp.dp.toPx() / 20, 0f)) }
                up()
            }
            screen.waitForIdle()
        }
        fun bounds(text: String) = screen.onNodeWithText(text, substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        screen.onNodeWithText("1×").assertIsDisplayed()
        tap("Camera zoom")
        assertEquals("a tap shows everything", listOf(0.47f), zooms)
        screen.onNodeWithText("0.5×").assertIsDisplayed()
        tap("Camera zoom")
        assertEquals(1f, zooms.last())
        zooms.clear()
        swipe(-44) // the first part only tells a swipe from a tap
        assertEquals("one mark after the other, also while the camera restarts", listOf(0.9f, 0.8f, 0.7f), zooms)
        swipe(-200)
        assertEquals(0.47f, zooms.last())
        swipe(60)
        assertEquals("there must be enough room up to the edge", 1f, zooms.last())

        state = state.copy(
            status = Status.READY, zoom = 0.47f, mode = wide, mainLensOnly = listOf(mode),
            notice = "Ultrawide has no 1080p · 120 fps.\nUsing 1080p · 30 fps.")
        val shown = listOf(bounds("1080p · 30 fps  ▾"), bounds("Ultrawide has no")) +
            listOf("Camera zoom", "Shorter replay", "Longer replay", "Start recording").map {
                screen.onNodeWithContentDescription(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            }
        for (a in shown) for (b in shown) if (a !== b) assertTrue("$a covers $b", !a.overlaps(b))
        screen.onNodeWithText("1080p · 30 fps  ▾").performClick()
        screen.onNodeWithText("1080p · 120 fps  (1× only)  ✓").performClick()
        assertEquals("picking the replaced mode again must work", "mode 120", taps.last())
        screen.mainClock.advanceTimeBy(4_500)
        screen.onNodeWithText("Ultrawide has no", substring = true).assertDoesNotExist()

        state = state.copy(status = Status.RECORDING)
        val before = zooms.size
        tap("Camera zoom") // the engine answers with a message
        assertEquals(before + 1, zooms.size)
        state = state.copy(status = Status.READY, zoomMarks = emptyList())
        screen.onNodeWithContentDescription("Camera zoom").assertDoesNotExist()
    }

    @Config(qualifiers = "w360dp-h760dp-port")
    @Test fun `zoom scale on an upright S10e`() = checkZoomScale(Corner.BOTTOM_RIGHT)

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `zoom scale on a sideways S10e`() = checkZoomScale(Corner.BOTTOM_RIGHT)

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `zoom scale next to a menu at the bottom`() = checkZoomScale(Corner.TOP_RIGHT)

    @Test fun `no delete button without a clip`() {
        show(CameraUiState(Status.READY, mode, listOf(mode)))
        screen.onNodeWithText("Delete last").assertDoesNotExist()
    }

    @Test fun `no delete button while recording`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), lastClip = clip))
        screen.onNodeWithText("Delete last").assertDoesNotExist()
    }

    @Test fun `recording shows heat and missing sound`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), heat = Heat.HOT, noSoundReason = "microphone not allowed"))
        screen.onNodeWithText("Phone is hot").assertIsDisplayed()
        screen.onNodeWithText("No sound: microphone not allowed").assertIsDisplayed()
    }

    @Test fun `replay length and replay button`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), replayUs = 1_000_000))
        screen.onNodeWithText("Replay 5 s").assertIsDisplayed()
        tap("Longer replay")
        tap("Shorter replay")
        screen.onNodeWithText("Replay").performClick()
        assertEquals(listOf("length 1", "length -1", "open"), taps)
    }

    private fun hold(description: String, ms: Long) {
        screen.onNodeWithContentDescription(description).performTouchInput { down(center); advanceEventTime(ms) }
        screen.mainClock.advanceTimeBy(ms)
        screen.onNodeWithContentDescription(description).performTouchInput { up() }
        screen.waitForIdle()
    }

    private fun swipeLength(dp: Int) {
        screen.onNodeWithText("Replay $seconds s").performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(dp.dp.toPx() / 20, 0f)) }
            up()
        }
        screen.waitForIdle()
    }

    @Test fun `holding plus or minus keeps changing the length and stops at the limits`() {
        show(CameraUiState(Status.READY, mode, listOf(mode)))
        hold("Longer replay", 1_000)
        assertTrue("$seconds", seconds in 10..14)
        val released = seconds
        screen.mainClock.advanceTimeBy(1_000)
        assertEquals("must stop when released", released, seconds)
        hold("Longer replay", 4_000)
        assertEquals(30, seconds)
        val changes = taps.size
        tap("Longer replay")
        assertEquals("no change at the limit", changes, taps.size)
        hold("Shorter replay", 5_000)
        assertEquals(1, seconds)
        screen.onNodeWithText("Replay 1 s").assertIsDisplayed()
    }

    @Test fun `swiping on the text changes the length`() {
        show(CameraUiState(Status.READY, mode, listOf(mode)))
        swipeLength(80)
        assertTrue("$seconds", seconds in 12..15)
        assertTrue("one second at a time", taps.all { it == "length 1" })
        swipeLength(-40)
        assertTrue("$seconds", seconds in 8..12)
        swipeLength(-400)
        assertEquals(1, seconds)
        swipeLength(400)
        assertEquals(30, seconds)
    }

    @Config(qualifiers = "w760dp-h360dp-land")
    @Test fun `swiping the length sideways does not move the controls`() {
        show(ready, liveIsWide = true)
        swipeLength(-200)
        assertEquals(1, seconds)
        assertTrue(recordPosition().let { it.x > 0.9f && it.y > 0.8f })
    }

    @Test fun `no replay button before there is video`() {
        show(CameraUiState(Status.READY, mode, listOf(mode)))
        screen.onNodeWithText("Replay").assertDoesNotExist()
    }

    @Test fun `play button changes to pause while playing`() {
        show(recording)
        replay = openReplay.copy(playing = true)
        tap("Pause replay")
        assertEquals(listOf("play"), taps)
        screen.onNodeWithContentDescription("Play replay").assertDoesNotExist()
    }

    @Test fun `holding a step button repeats`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode)))
        replay = openReplay
        screen.onNodeWithContentDescription("Next frame").performTouchInput { down(center); advanceEventTime(900) }
        screen.mainClock.advanceTimeBy(900)
        screen.onNodeWithContentDescription("Next frame").performTouchInput { up() }
        screen.waitForIdle()
        assertTrue("only ${taps.size} steps", taps.size in 5..10)
    }

    @Test fun `ready shows record but not pause`() {
        show(CameraUiState(Status.READY, mode, listOf(mode), 119.8))
        screen.onNodeWithText("measured", substring = true).assertDoesNotExist()
        screen.onNodeWithContentDescription("Pause recording").assertDoesNotExist()
        screen.onNodeWithContentDescription("Start recording").performClick()
        assertEquals(listOf("record"), taps)
    }

    @Test fun `recording shows timer, pause, stop and the storage warning`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), 120.0, recordedUs = 575_000_000, limitUs = 600_000_000))
        screen.onNodeWithText("REC  9:35").assertIsDisplayed()
        screen.onNodeWithText("Stops in 0:25").assertIsDisplayed()
        screen.onNodeWithContentDescription("Pause recording").performClick()
        screen.onNodeWithContentDescription("Stop recording").performClick()
        assertEquals(listOf("pause", "record"), taps)
    }

    @Test fun `no warning after ten minutes when there is storage`() {
        show(CameraUiState(Status.RECORDING, mode, listOf(mode), recordedUs = 4_000_000_000, limitUs = 9_000_000_000))
        screen.onNodeWithText("REC  1:06:40").assertIsDisplayed()
        screen.onNodeWithText("Stops in", substring = true).assertDoesNotExist()
    }

    @Test fun `paused offers resume`() {
        show(CameraUiState(Status.PAUSED, mode, listOf(mode), recordedUs = 61_000_000))
        screen.onNodeWithText("PAUSED  1:01").assertIsDisplayed()
        screen.onNodeWithContentDescription("Resume recording").assertIsDisplayed()
    }

    @Test fun `mode menu opens and can recheck`() {
        show(CameraUiState(Status.READY, mode, listOf(mode)))
        screen.onNodeWithText("1080p · 120 fps  ▾").performClick()
        screen.onNodeWithText("Check camera speeds again").performClick()
        assertEquals(listOf("recheck"), taps)
    }

    @Test fun `error offers a retry`() {
        show(CameraUiState(Status.ERROR, message = "camera was taken by another app"))
        screen.onNodeWithText("Try again").performClick()
        assertEquals(listOf("retry"), taps)
    }
}
