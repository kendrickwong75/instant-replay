package dev.instantreplay.ui

import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.view.HapticFeedbackConstants
import android.view.SurfaceView
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.Heat
import dev.instantreplay.codec.SavedClip
import dev.instantreplay.replay.ReplayLength
import dev.instantreplay.replay.ReplayUiState
import dev.instantreplay.ui.CameraUiState.Status
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val RecordRed = Color(0xFFE53935)
private val Warning = Color(0xFFFFB300)
internal val LARGE_PANEL_HEIGHT = 116.dp
internal val SIDE_BUTTONS_WIDTH = 88.dp
internal val SLIDER_HEIGHT = 44.dp
internal val Scrim = Color.Black.copy(alpha = 0.55f)

/** Everything the user can do. The defaults do nothing, which keeps previews and tests short. */
class CameraActions(
    val record: () -> Unit = {},
    val pause: () -> Unit = {},
    val mode: (CameraMode) -> Unit = {},
    val ultrawide: (Boolean) -> Unit = {},
    val clearLensNotice: () -> Unit = {},
    val recheck: () -> Unit = {},
    val retry: () -> Unit = {},
    val diagnostics: () -> Unit = {},
    val deleteLast: () -> Unit = {},
    val replayLength: (deltaSeconds: Int) -> Unit = {},
    val openReplay: () -> Unit = {},
    val closeReplay: () -> Unit = {},
    val step: (frames: Int) -> Unit = {},
    val seek: (position: Int) -> Unit = {},
    val play: () -> Unit = {},
    val speed: () -> Unit = {},
    val saveFrame: () -> Unit = {},
    val saveReplay: () -> Unit = {},
    val clearNotice: () -> Unit = {},
    val toggleDetails: () -> Unit = {},
    val moveControls: (Corner) -> Unit = {},
)

@Composable
fun CameraScreen(
    state: CameraUiState,
    replay: ReplayUiState,
    replaySeconds: Int,
    attachPreview: (SurfaceView) -> Unit,
    attachReplay: (TextureView) -> Unit,
    actions: CameraActions,
    /** True if the camera picture is wider than tall on this screen right now. */
    liveIsWide: Boolean,
    showDetails: Boolean = false,
    /** Where the controls start when the phone is sideways. The user can move them. */
    firstCorner: Corner = Corner.BOTTOM_RIGHT,
) = MaterialTheme(colorScheme = darkColorScheme()) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val left = insets.calculateLeftPadding(direction)
        val top = insets.calculateTopPadding()
        val safeWidth = maxWidth - left - insets.calculateRightPadding(direction)
        val safeHeight = maxHeight - top - insets.calculateBottomPadding()
        val liveAspect = if (liveIsWide) 16f / 9 else 9f / 16
        val oneRow = safeWidth >= 640.dp // sideways phones and all tablets
        val panelHeight = if (oneRow) 116.dp else 268.dp

        var large by remember(replay.open) { mutableStateOf(false) }
        var corner by remember { mutableStateOf(firstCorner) }
        val sideways = safeWidth > safeHeight
        val split = if (large) {
            SplitLayout.enlarge(
                (safeWidth - if (sideways) SIDE_BUTTONS_WIDTH else 0.dp).value,
                (safeHeight - if (sideways) SLIDER_HEIGHT else LARGE_PANEL_HEIGHT).value.coerceAtLeast(1f),
                liveAspect, replay.aspect)
        } else {
            SplitLayout.arrange(
                safeWidth.value, (safeHeight - panelHeight).value.coerceAtLeast(1f), liveAspect, replay.aspect)
        }
        val live = if (replay.open) split.live else SplitLayout.fit(0f, 0f, maxWidth.value, maxHeight.value, liveAspect)

        fun Modifier.at(pane: Pane, inSafeArea: Boolean) = this
            .offset(pane.x.dp + if (inSafeArea) left else 0.dp, pane.y.dp + if (inSafeArea) top else 0.dp)
            .size(pane.width.dp, pane.height.dp)

        // This view must stay in one place in the code and only change size. If Compose created
        // a new one, Android would destroy its surface and that would end the recording.
        // The higher zIndex keeps the small live picture on top of a large replay.
        AndroidView(
            factory = { SurfaceView(it).also(attachPreview) },
            modifier = Modifier.at(live, inSafeArea = replay.open).zIndex(1f),
        )

        if (replay.open) {
            BackHandler(enabled = large) { large = false }
            ReplayPicture(
                replay, large, actions, attachReplay, onTap = { large = !large },
                Modifier.at(split.replay, inSafeArea = true),
            )
            PaneLabel("LIVE", Modifier.zIndex(2f).offset(left + split.live.x.dp, top + split.live.y.dp))
            if (!large) PaneLabel("REPLAY", Modifier.offset(left + split.replay.x.dp, top + split.replay.y.dp))
        }

        Box(Modifier.zIndex(2f).fillMaxSize().safeDrawingPadding()) {
            if (replay.open && large) {
                LargeReplayControls(state, replay, actions, buttonsBeside = sideways, showDetails)
            } else if (replay.open) {
                ReplayPanel(
                    state, replay, actions, oneRow, showDetails,
                    Modifier.align(Alignment.BottomCenter).widthIn(max = 900.dp).fillMaxWidth().height(panelHeight),
                )
            } else {
                val canRecord = state.status == Status.READY || state.isRecording
                if (canRecord && sideways) {
                    CornerControls(state, replaySeconds, actions, corner, onCorner = { corner = it; actions.moveControls(it) })
                }
                val menuAtBottom = sideways && canRecord && corner == Corner.TOP_RIGHT
                Row(
                    Modifier.align(if (menuAtBottom) Alignment.BottomEnd else Alignment.TopEnd).then(if (sideways) Modifier else Modifier.fillMaxWidth()).padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (state.isRecording && !sideways) Timer(state) else Box(Modifier)
                    ModeMenu(state, actions, showDetails)
                }
                if (canRecord && !sideways) {
                    Controls(
                        state, replaySeconds, actions,
                        Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 480.dp),
                    )
                }
            }
            replay.notice?.let { Notice(it, actions.clearNotice, Modifier.align(Alignment.TopCenter)) }
            if (!replay.open) state.notice?.let {
                // Keeps clear of the menu, whose text just changed, and of the controls.
                val place = when {
                    !sideways -> Modifier.align(Alignment.TopCenter).padding(top = 72.dp)
                    corner.isTop -> Modifier.align(Alignment.Center)
                    else -> Modifier.align(Alignment.TopCenter)
                }
                Notice(it, actions.clearLensNotice, place.widthIn(max = 320.dp))
            }
            when (state.status) {
                Status.STARTING, Status.CHECKING ->
                    if (!replay.open) Progress(state, Modifier.align(Alignment.Center))
                Status.ERROR -> Column(
                    Modifier.align(Alignment.Center).background(Scrim, RoundedCornerShape(12.dp)).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.message.orEmpty(), color = Color.White, textAlign = TextAlign.Center)
                    Button(actions.retry, Modifier.padding(top = 12.dp)) { Text("Try again") }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun PaneLabel(text: String, modifier: Modifier) =
    Text(text, modifier.background(Scrim).padding(horizontal = 6.dp, vertical = 2.dp), Color.White, fontSize = 11.sp)

/** Shows the result of saving for a few seconds. */
@Composable
private fun Notice(text: String, onDone: () -> Unit, modifier: Modifier) {
    LaunchedEffect(text) {
        delay(4_000)
        onDone()
    }
    Text(
        text, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
        modifier = modifier.padding(12.dp).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(8.dp)).padding(12.dp, 8.dp),
    )
}

/** [compact] leaves room for one short warning, so it shows only the most urgent. */
@Composable
internal fun Timer(state: CameraUiState, compact: Boolean = false) {
    val paused = state.status == Status.PAUSED
    val warnings = listOfNotNull(
        if (state.nearLimit) "Stops in ${formatTime((state.limitUs - state.recordedUs).coerceAtLeast(0))}" else null,
        if (state.heat != Heat.OK) "Phone is hot" else null,
        state.noSoundReason?.let { if (compact) "No sound" else "No sound: $it" },
    )
    Column(Modifier.background(Scrim, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 6.dp)) {
        Text(
            (if (paused) "PAUSED  " else "REC  ") + formatTime(state.recordedUs),
            color = if (paused) Color.White else RecordRed,
            fontSize = 18.sp,
            lineHeight = 21.sp,
        )
        warnings.take(if (compact) 1 else warnings.size).forEach { Text(it, color = Warning, fontSize = 13.sp, lineHeight = 16.sp) }
    }
}

@Composable
private fun ModeMenu(state: CameraUiState, actions: CameraActions, showDetails: Boolean) {
    val mode = state.mode ?: return
    var open by remember { mutableStateOf(false) }
    val enabled = state.status == Status.READY
    Box {
        Column(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Scrim)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Change resolution or frame rate") { open = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(mode.shortLabel + if (enabled) "  ▾" else "", color = if (state.isReplaced) Warning else Color.White)
            val fps = state.measuredFps.roundToInt()
            if (state.fpsIsLow) Text("Only $fps fps", color = Warning, fontSize = 12.sp)
            else if (showDetails) Text("measured $fps", color = Color.LightGray, fontSize = 12.sp)
        }
        DropdownMenu(open && enabled, onDismissRequest = { open = false }) {
            state.modes.forEach {
                DropdownMenuItem(
                    text = {
                        Text(it.shortLabel + (if (it in state.mainLensOnly) "  (1× only)" else "") +
                            if (it == state.chosen) "  ✓" else "")
                    },
                    // Picking the replaced mode again means: use the lens that has it.
                    onClick = { open = false; if (it != state.chosen || state.isReplaced) actions.mode(it) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Check camera speeds again") }, onClick = { open = false; actions.recheck() })
            DropdownMenuItem(
                text = { Text("Show technical details" + if (showDetails) "  ✓" else "") },
                onClick = { open = false; actions.toggleDetails() },
            )
            DropdownMenuItem(text = { Text("Diagnostics") }, onClick = { open = false; actions.diagnostics() })
        }
    }
}

@Composable
private fun Progress(state: CameraUiState, modifier: Modifier) {
    Column(
        modifier.background(Scrim, RoundedCornerShape(12.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator()
        if (state.status == Status.CHECKING) {
            Text("Finding this phone's fastest camera speed", color = Color.White)
            Text(state.message.orEmpty(), color = Color.LightGray)
        }
    }
}

/** Used when the phone is upright. Sideways, see CornerControls. */
@Composable
private fun Controls(state: CameraUiState, replaySeconds: Int, actions: CameraActions, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.message?.let { Message(it, Modifier) }
        LensButtons(state, actions)
        ReplayLengthControl(replaySeconds, actions)
        Box(Modifier.fillMaxWidth()) {
            PauseOrDeleteButton(
                state, actions, Modifier.align(Alignment.CenterStart).padding(start = if (state.isRecording) 24.dp else 0.dp))
            RecordButton(state.isRecording, actions.record, Modifier.align(Alignment.Center))
            Box(Modifier.align(Alignment.CenterEnd)) { OpenReplayButton(state, actions) }
        }
    }
}

@Composable
internal fun Message(text: String, modifier: Modifier) = Text(
    text, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
    modifier = modifier.background(Scrim, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
)

/** While recording, the other lens is only dimmed: a tap explains why it cannot be used. */
@Composable
internal fun LensButtons(state: CameraUiState, actions: CameraActions) {
    val view = state.ultrawideView ?: return
    val ultrawide = state.mode?.isUltrawide == true
    Row(Modifier.background(Scrim, RoundedCornerShape(24.dp))) {
        LensButton("${(view * 10).roundToInt() / 10f}×", "Ultrawide lens", ultrawide, state.isRecording) { actions.ultrawide(true) }
        LensButton("1×", "Main lens", !ultrawide, state.isRecording) { actions.ultrawide(false) }
    }
}

@Composable
private fun LensButton(text: String, description: String, selected: Boolean, locked: Boolean, onClick: () -> Unit) = Box(
    Modifier
        .size(52.dp, 48.dp)
        .clip(CircleShape)
        .selectable(selected, enabled = !selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = description },
    contentAlignment = Alignment.Center,
) {
    val color = if (selected) Warning else if (locked) Color.White.copy(alpha = 0.4f) else Color.White
    Text(text, color = color, fontSize = 14.sp)
}

/** Tap or hold − and +, or swipe sideways on the text between them. */
@Composable
internal fun ReplayLengthControl(seconds: Int, actions: CameraActions) {
    val view = LocalView.current
    val currentSeconds by rememberUpdatedState(seconds)
    val change by rememberUpdatedState { delta: Int ->
        actions.replayLength(delta)
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        Unit
    }
    Row(Modifier.background(Scrim, RoundedCornerShape(24.dp)), verticalAlignment = Alignment.CenterVertically) {
        LengthButton("−", "Shorter replay", enabled = seconds > ReplayLength.RANGE.first) { change(-1) }
        Box(
            Modifier
                .height(48.dp)
                .widthIn(min = 100.dp) // the same for one and two digits, so the buttons do not move
                .pointerInput(Unit) {
                    var last = 0
                    var stepper: DragStepper? = null
                    detectHorizontalDragGestures(
                        onDragStart = {
                            last = currentSeconds
                            stepper = DragStepper(8.dp.toPx(), last - ReplayLength.RANGE.first, ReplayLength.MAX - ReplayLength.RANGE.first)
                        },
                    ) { touch, amount ->
                        touch.consume()
                        stepper?.drag(amount)?.let {
                            val chosen = it + ReplayLength.RANGE.first
                            change(chosen - last)
                            last = chosen
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Text("Replay $seconds s", color = Color.White) }
        LengthButton("+", "Longer replay", enabled = seconds < ReplayLength.RANGE.last) { change(1) }
    }
}

@Composable
private fun LengthButton(text: String, description: String, enabled: Boolean, onStep: () -> Unit) = Box(
    Modifier
        .size(58.dp, 48.dp)
        .clip(CircleShape)
        .holdToRepeat(everyMs = 100, ready = enabled) { if (enabled) onStep() }
        .semantics {
            contentDescription = description
            role = Role.Button
            if (enabled) onClick { onStep(); true } else disabled()
        },
    contentAlignment = Alignment.Center,
) { Text(text, color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.38f), fontSize = 20.sp) }

@Composable
internal fun OpenReplayButton(state: CameraUiState, actions: CameraActions) {
    if (state.replayUs > 0) Button(actions.openReplay) { Text("Replay") }
}

@Composable
internal fun PauseOrDeleteButton(state: CameraUiState, actions: CameraActions, modifier: Modifier) {
    if (state.isRecording) PauseButton(state.status == Status.PAUSED, actions.pause, modifier)
    else if (state.lastClip != null) DeleteLastButton(state.lastClip, actions.deleteLast, modifier)
}

/** Asks first, because a deleted video cannot be restored. */
@Composable
private fun DeleteLastButton(clip: SavedClip, onDelete: () -> Unit, modifier: Modifier) {
    var asking by remember { mutableStateOf(false) }
    FilledTonalButton({ asking = true }, modifier, contentPadding = PaddingValues(horizontal = 14.dp)) {
        Text("Delete last", maxLines = 1, softWrap = false)
    }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Delete the last video?") },
        text = { Text("${clip.name} will be permanently deleted from your phone.") },
        confirmButton = {
            TextButton({ asking = false; onDelete() }) { Text("Delete", color = RecordRed) }
        },
        dismissButton = { TextButton({ asking = false }) { Text("Keep") } },
    )
}

@Composable
internal fun RecordButton(recording: Boolean, onClick: () -> Unit, modifier: Modifier, diameter: Dp = 76.dp) {
    Box(
        modifier
            .size(diameter)
            .clip(CircleShape)
            .background(Scrim)
            .border(4.dp, Color.White, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (recording) "Stop recording" else "Start recording" },
        contentAlignment = Alignment.Center,
    ) {
        if (recording) Box(Modifier.size(diameter * 0.4f).background(RecordRed, RoundedCornerShape(6.dp)))
        else Box(Modifier.size(diameter * 0.76f).background(RecordRed, CircleShape))
    }
}

/** Two bars to pause, a red dot to continue recording. */
@Composable
internal fun PauseButton(paused: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Scrim)
            .border(2.dp, Color.White, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (paused) "Resume recording" else "Pause recording" },
        contentAlignment = Alignment.Center,
    ) {
        if (paused) {
            Box(Modifier.size(24.dp).background(RecordRed, CircleShape))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { Box(Modifier.size(6.dp, 20.dp).background(Color.White)) }
            }
        }
    }
}

@Composable
fun PermissionScreen(denied: Boolean, onAllow: () -> Unit, onSettings: () -> Unit) =
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Instant Replay needs the camera to record video, and the microphone to record sound.", color = Color.White, textAlign = TextAlign.Center)
            Button(onAllow) { Text("Allow") }
            // After two refusals Android stops showing its own dialog.
            if (denied) TextButton(onSettings) { Text("Open app settings") }
        }
    }
