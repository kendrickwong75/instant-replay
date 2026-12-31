package dev.instantreplay.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Calls [onStep] when pressed, and again every [everyMs] while held. Skips a repeat if not [ready]. */
internal fun Modifier.holdToRepeat(everyMs: Long, ready: Boolean = true, onStep: () -> Unit) = composed {
    val scope = rememberCoroutineScope()
    val currentReady by rememberUpdatedState(ready)
    val currentStep by rememberUpdatedState(onStep)
    pointerInput(everyMs) {
        detectTapGestures(onPress = {
            currentStep()
            val repeat = scope.launch {
                delay(400)
                while (true) {
                    if (currentReady) currentStep()
                    delay(everyMs)
                }
            }
            tryAwaitRelease()
            repeat.cancel()
        })
    }
}
