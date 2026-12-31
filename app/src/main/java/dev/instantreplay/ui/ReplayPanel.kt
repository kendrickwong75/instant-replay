package dev.instantreplay.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.instantreplay.replay.ReplayUiState
import dev.instantreplay.ui.CameraUiState.Status
import kotlin.math.roundToInt

/** Controls under the split screen: frame position, stepping, playback, and the recording itself. */
@Composable
internal fun ReplayPanel(
    state: CameraUiState, replay: ReplayUiState, actions: CameraActions, oneRow: Boolean, showDetails: Boolean,
    modifier: Modifier,
) {
    Column(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        PositionRow(replay, actions, showDetails)
        if (oneRow) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                RecordingControls(state, actions)
                StepControls(replay, actions)
                CloseButton(actions)
            }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) { StepControls(replay, actions) }
            Row(Modifier.fillMaxWidth(), Arrangement.Center) { CloseButton(actions) }
            RecordingControls(state, actions)
        }
    }
}

/** Frame position. Drag the slider for large jumps. */
@Composable
private fun PositionRow(replay: ReplayUiState, actions: CameraActions, showDetails: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            replay.error ?: formatOffset(replay.timeFromEndUs),
            color = if (replay.error != null) Color(0xFFFFB300) else Color.White, fontSize = 14.sp,
        )
        if (replay.error == null) {
            Slider(
                value = replay.position.toFloat(),
                onValueChange = { actions.seek(it.roundToInt()) },
                valueRange = 0f..(replay.count - 1).coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f).height(36.dp).semantics { contentDescription = "Replay position" },
            )
            Column(horizontalAlignment = Alignment.End) {
                Text("${replay.position + 1}/${replay.count}", color = Color.White, fontSize = 12.sp)
                if (showDetails) Text("${replay.stepMs} ms", color = Color.Gray, fontSize = 10.sp)
            }
        }
    }
}

/** Only the most important buttons, so the picture gets the space. A tap on the picture shows all of them. */
@Composable
internal fun BoxScope.LargeReplayControls(
    state: CameraUiState, replay: ReplayUiState, actions: CameraActions, buttonsBeside: Boolean, showDetails: Boolean,
) {
    val buttons: @Composable () -> Unit = {
        if (state.isRecording || state.status == Status.READY) {
            RecordButton(state.isRecording, actions.record, Modifier, diameter = 52.dp)
        }
        StepButton("◀|", "Previous frame", replay.busy) { actions.step(-1) }
        PlayButton(replay, actions)
        StepButton("|▶", "Next frame", replay.busy) { actions.step(1) }
        CloseButton(actions, narrow = true)
    }
    if (state.isRecording) Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { Timer(state, compact = true) }
    if (buttonsBeside) {
        PositionRow(
            replay, actions, showDetails,
            Modifier.align(Alignment.BottomStart).padding(end = SIDE_BUTTONS_WIDTH).padding(horizontal = 12.dp).height(SLIDER_HEIGHT),
        )
        Column(
            Modifier.align(Alignment.CenterEnd).width(SIDE_BUTTONS_WIDTH).fillMaxHeight(),
            Arrangement.SpaceEvenly, Alignment.CenterHorizontally,
        ) { buttons() }
    } else {
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp).fillMaxWidth().height(LARGE_PANEL_HEIGHT).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            PositionRow(replay, actions, showDetails)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { buttons() }
        }
    }
}

@Composable
private fun PlayButton(replay: ReplayUiState, actions: CameraActions) {
    val color = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = actions.play)
            .semantics { contentDescription = if (replay.playing) "Pause replay" else "Play replay" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            if (replay.playing) {
                val bar = Size(size.width * 0.3f, size.height)
                drawRect(color, Offset(size.width * 0.08f, 0f), bar)
                drawRect(color, Offset(size.width * 0.62f, 0f), bar)
            } else {
                drawPath(Path().apply {
                    moveTo(size.width * 0.12f, 0f)
                    lineTo(size.width, size.height / 2)
                    lineTo(size.width * 0.12f, size.height)
                    close()
                }, color)
            }
        }
    }
}

@Composable
private fun StepControls(replay: ReplayUiState, actions: CameraActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton("◀|", "Previous frame", replay.busy) { actions.step(-1) }
        PlayButton(replay, actions)
        StepButton("|▶", "Next frame", replay.busy) { actions.step(1) }
        SmallButton(speedLabel(replay.speed), "Replay speed", actions.speed)
    }
}

@Composable
private fun RecordingControls(state: CameraUiState, actions: CameraActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val ready = state.isRecording || state.status == Status.READY
        if (ready) RecordButton(state.isRecording, actions.record, Modifier, diameter = 52.dp)
        if (state.isRecording) {
            PauseButton(state.status == Status.PAUSED, actions.pause, Modifier)
            Timer(state, compact = true)
        }
    }
}

/** [narrow] puts the text on two lines. */
@Composable
private fun CloseButton(actions: CameraActions, narrow: Boolean = false) =
    SmallButton(if (narrow) "Close\nReplay" else "Close Replay", "Close replay", actions.closeReplay, lines = if (narrow) 2 else 1)

@Composable
private fun SmallButton(text: String, description: String, onClick: () -> Unit, lines: Int = 1) = TextButton(
    onClick, Modifier.semantics { contentDescription = description },
    contentPadding = PaddingValues(horizontal = 10.dp),
) { Text(text, fontSize = 15.sp, lineHeight = 18.sp, maxLines = lines, softWrap = false, textAlign = TextAlign.Center) }

/** One frame per tap. Holding it down repeats, but only after the previous frame is on screen. */
@Composable
private fun StepButton(text: String, description: String, busy: Boolean, onStep: () -> Unit) {
    Box(
        Modifier
            .size(72.dp, 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF37474F))
            .holdToRepeat(everyMs = 70, ready = !busy, onStep)
            .semantics {
                contentDescription = description
                role = Role.Button
                onClick { onStep(); true } // for screen readers
            },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 22.sp) }
}

private fun speedLabel(speed: Float) = if (speed >= 1f) "1×" else "1/${(1 / speed).roundToInt()}×"
