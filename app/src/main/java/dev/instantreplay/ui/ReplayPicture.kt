package dev.instantreplay.ui

import android.view.HapticFeedbackConstants
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.instantreplay.replay.ReplayUiState
import kotlin.math.abs

/**
 * The replay video. Tap: larger or smaller. One finger sideways: step through frames.
 * Two fingers: zoom and move. The zoom stays while stepping.
 */
@Composable
internal fun ReplayPicture(
    replay: ReplayUiState, large: Boolean, actions: CameraActions,
    attach: (TextureView) -> Unit, onTap: () -> Unit, modifier: Modifier,
) {
    var zoom by remember { mutableStateOf(Zoom()) }
    val currentReplay by rememberUpdatedState(replay)
    val currentActions by rememberUpdatedState(actions)
    val currentTap by rememberUpdatedState(onTap)
    val view = LocalView.current

    Box(modifier.clipToBounds()) {
        AndroidView(
            factory = { TextureView(it).also(attach) },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.x * size.width
                translationY = zoom.y * size.height
            },
        )
        Box(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Replay picture"
                    onClick(if (large) "Show split screen" else "Enlarge") { currentTap(); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        var moved = Offset.Zero
                        var zooming = false
                        var stepper: DragStepper? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > 1) {
                                zooming = true
                                val center = event.calculateCentroid(useCurrent = false)
                                val move = event.calculatePan()
                                if (center != Offset.Unspecified) {
                                    zoom = zoom.change(
                                        event.calculateZoom(),
                                        center.x / size.width - 0.5f, center.y / size.height - 0.5f,
                                        move.x / size.width, move.y / size.height,
                                    )
                                }
                            } else if (!zooming) {
                                val change = pressed[0].positionChange()
                                moved += change
                                val steps = stepper
                                if (steps != null) {
                                    steps.drag(change.x)?.let {
                                        currentActions.seek(it)
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                } else if (abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) {
                                    stepper = DragStepper(8.dp.toPx(), currentReplay.position, currentReplay.count - 1)
                                }
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (!zooming && moved.getDistance() <= viewConfiguration.touchSlop) currentTap()
                    }
                },
        )
        if (zoom.isActive) {
            PictureButton("%.1f×  ✕".format(java.util.Locale.US, zoom.scale), "Reset zoom", Modifier.align(Alignment.BottomStart)) {
                zoom = Zoom()
            }
        }
        SaveMenu(replay, actions, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun SaveMenu(replay: ReplayUiState, actions: CameraActions, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        PictureButton(if (replay.saving) "Saving…" else "Save", "Save from replay", Modifier) {
            if (!replay.saving) open = true
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Save this frame as a photo") }, onClick = { open = false; actions.saveFrame() })
            DropdownMenuItem(text = { Text("Save this replay as a video") }, onClick = { open = false; actions.saveReplay() })
        }
    }
}

@Composable
private fun PictureButton(text: String, description: String, modifier: Modifier, onClick: () -> Unit) = TextButton(
    onClick, modifier.padding(4.dp).semantics { contentDescription = description },
    shape = RoundedCornerShape(8.dp),
    colors = ButtonDefaults.textButtonColors(containerColor = Scrim, contentColor = Color.White),
    contentPadding = PaddingValues(horizontal = 10.dp),
) { Text(text, fontSize = 14.sp, maxLines = 1, softWrap = false) }
