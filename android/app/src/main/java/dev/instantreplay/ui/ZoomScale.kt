package dev.instantreplay.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.instantreplay.camera.ZoomMarks
import dev.instantreplay.ui.CameraUiState.Status
import kotlin.math.roundToInt

/**
 * The zoom from ultrawide to the main lens. Swipe on it to zoom. Tap it to go to 1×, or from
 * there to the ultrawide lens. It must stay on screen while the lens changes, or the swipe would end.
 */
@Composable
internal fun ZoomScale(state: CameraUiState, actions: CameraActions) {
    val marks = state.zoomMarks
    if (marks.size < 2 || state.status == Status.CHECKING) return
    val view = LocalView.current
    val selected = marks.indexOf(ZoomMarks.nearest(marks, state.zoom))
    val currentSelected by rememberUpdatedState(selected)
    val choose by rememberUpdatedState { index: Int ->
        actions.zoom(marks[index])
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        Unit
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Scrim)
            .clickable { choose(if (selected == marks.lastIndex) 0 else marks.lastIndex) }
            .pointerInput(marks) {
                var stepper: DragStepper? = null
                detectHorizontalDragGestures(
                    // Shorter than the marks, because the edge of the screen is close.
                    onDragStart = { stepper = DragStepper(8.dp.toPx(), currentSelected, marks.lastIndex) },
                ) { touch, amount ->
                    touch.consume()
                    stepper?.drag(amount)?.let { choose(it) }
                }
            }
            .semantics {
                contentDescription = "Camera zoom"
                stateDescription = ZoomMarks.label(state.zoom)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    selected.toFloat(), 0f..marks.lastIndex.toFloat(), steps = marks.size - 2)
                setProgress { choose(it.roundToInt().coerceIn(0, marks.lastIndex)); true }
            }
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(ZoomMarks.label(state.zoom), color = Warning, fontSize = 14.sp, lineHeight = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            marks.indices.forEach { index ->
                val isEnd = index == 0 || index == marks.lastIndex
                Box(Modifier.size(if (marks.size == 2) 35.dp else 14.dp, 16.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(if (index == selected) 3.dp else 2.dp, if (index == selected) 16.dp else if (isEnd) 12.dp else 8.dp)
                            .background(if (index == selected) Warning else Color.White.copy(alpha = if (isEnd) 0.9f else 0.5f)),
                    )
                }
            }
        }
    }
}
