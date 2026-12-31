package dev.instantreplay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Where the record button can be when the phone is held sideways. */
enum class Corner(val label: String, val isLeft: Boolean, val isTop: Boolean) {
    BOTTOM_RIGHT("bottom right", isLeft = false, isTop = false),
    BOTTOM_LEFT("bottom left", isLeft = true, isTop = false),
    TOP_LEFT("top left", isLeft = true, isTop = true),

    /** The menu is normally here, so it moves to the bottom right. */
    TOP_RIGHT("top right", isLeft = false, isTop = true);

    /** Center of the record button, when its center stays [inset] away from both edges. */
    fun home(width: Float, height: Float, inset: Float) =
        Offset(if (isLeft) inset else width - inset, if (isTop) inset else height - inset)

    companion object {
        fun nearest(point: Offset, width: Float, height: Float, inset: Float): Corner =
            entries.minBy { (it.home(width, height, inset) - point).getDistanceSquared() }
    }
}

private val EDGE = 16.dp
private val RECORD_SIZE = 76.dp

/**
 * The main controls for a phone held sideways, together in one corner for one-handed use.
 * Dragging the record button moves them all. On release they snap to the nearest corner.
 */
@Composable
internal fun CornerControls(
    state: CameraUiState, replaySeconds: Int, actions: CameraActions, corner: Corner, onCorner: (Corner) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val scope = rememberCoroutineScope()
    val moved = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var dragging by remember { mutableStateOf(false) }
    val currentCorner by rememberUpdatedState(corner)
    val currentOnCorner by rememberUpdatedState(onCorner)

    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()

    val drag = Modifier.pointerInput(width, height) {
        val inset = (EDGE + RECORD_SIZE / 2).toPx()
        fun release() {
            val dropped = currentCorner.home(width, height, inset) + moved.value
            val target = Corner.nearest(dropped, width, height, inset)
            dragging = false
            // Start the slide from where the button is now, at once, so it does not jump first.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                moved.snapTo(dropped - target.home(width, height, inset))
                currentOnCorner(target)
                moved.animateTo(Offset.Zero)
            }
        }
        detectDragGestures(
            onDragStart = { dragging = true },
            onDragEnd = ::release,
            onDragCancel = ::release,
        ) { change, amount ->
            change.consume()
            scope.launch(start = CoroutineStart.UNDISPATCHED) { moved.snapTo(moved.value + amount) }
        }
    }.semantics {
        customActions = Corner.entries.filter { it != corner }.map {
            CustomAccessibilityAction("Move to ${it.label}") { onCorner(it); true }
        }
    }

    if (dragging) {
        Corner.entries.forEach {
            Box(Modifier.align(it.alignment).padding(EDGE).size(RECORD_SIZE).border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape))
        }
    }

    // Shown in the corners that the controls and the menu leave free.
    if (state.isRecording) {
        Box(Modifier.align(if (corner == Corner.TOP_LEFT) AbsoluteAlignment.BottomLeft else AbsoluteAlignment.TopLeft).padding(EDGE)) { Timer(state) }
    }
    state.message?.let {
        val free = if (!corner.isLeft) AbsoluteAlignment.BottomLeft else AbsoluteAlignment.BottomRight
        Message(it, Modifier.align(free).padding(EDGE).widthIn(max = 300.dp))
    }

    Column(
        Modifier.align(corner.alignment).absoluteOffset { moved.value.round() }.padding(EDGE),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = if (corner.isLeft) AbsoluteAlignment.Left else AbsoluteAlignment.Right,
    ) {
        val length: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!corner.isLeft) LensButtons(state, actions)
                ReplayLengthControl(replaySeconds, actions)
                if (corner.isLeft) LensButtons(state, actions)
            }
        }
        if (!corner.isTop) length()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val buttons = listOf<@Composable () -> Unit>(
                { RecordButton(state.isRecording, actions.record, drag, RECORD_SIZE) },
                { OpenReplayButton(state, actions) },
                { PauseOrDeleteButton(state, actions, Modifier) },
            )
            (if (corner.isLeft) buttons else buttons.reversed()).forEach { it() }
        }
        if (corner.isTop) length()
    }
}

private val Corner.alignment
    get() = when (this) {
        Corner.BOTTOM_RIGHT -> AbsoluteAlignment.BottomRight
        Corner.BOTTOM_LEFT -> AbsoluteAlignment.BottomLeft
        Corner.TOP_LEFT -> AbsoluteAlignment.TopLeft
        Corner.TOP_RIGHT -> AbsoluteAlignment.TopRight
    }
