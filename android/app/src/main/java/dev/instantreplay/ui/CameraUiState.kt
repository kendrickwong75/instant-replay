package dev.instantreplay.ui

import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.Heat
import dev.instantreplay.camera.LensRule
import dev.instantreplay.codec.SavedClip

data class CameraUiState(
    val status: Status = Status.STARTING,
    val mode: CameraMode? = null,
    /** Everything the main lens can do. The 1080p default first, then lower rates and higher resolutions. */
    val modes: List<CameraMode> = emptyList(),
    val measuredFps: Double = 0.0,
    val recordedUs: Long = 0,
    /** Length at which storage runs out. Changes during a recording. */
    val limitUs: Long = Long.MAX_VALUE,
    /** Video that can be replayed now. */
    val replayUs: Long = 0,
    /** Why the current recording has no sound, or null if it has sound. */
    val noSoundReason: String? = null,
    val heat: Heat = Heat.OK,
    /** Can be deleted with one button. Null if there is none, or if it no longer exists. */
    val lastClip: SavedClip? = null,
    /** How the camera is mounted, compared with the device's normal upright position. */
    val sensorRotation: Int = 90,
    /** Result of the last action, such as a saved file. */
    val message: String? = null,
    /** See [dev.instantreplay.camera.ZoomMarks]. Empty if this phone has no ultrawide lens. */
    val zoomMarks: List<Float> = emptyList(),
    /** What the user picked in the menu. The ultrawide lens can replace it with a slower or smaller [mode]. */
    val chosen: CameraMode? = mode,
    /** Modes that the ultrawide lens does not have. */
    val mainLensOnly: List<CameraMode> = emptyList(),
    /** Shown for a few seconds. */
    val notice: String? = null,
    /** One of [zoomMarks], or 1. */
    val zoom: Float = 1f,
) {
    enum class Status { STARTING, CHECKING, READY, RECORDING, PAUSED, ERROR }

    val isRecording get() = status == Status.RECORDING || status == Status.PAUSED
    val isReplaced get() = mode != null && chosen != null && !LensRule.isSame(mode, chosen)
    val fpsIsLow get() = mode != null && measuredFps > 0 && measuredFps < mode.fps * 0.9
    val nearLimit get() = isRecording && limitUs - recordedUs <= 30_000_000
}

/** Formats a time before the newest frame, such as "-3.217 s". */
fun formatOffset(us: Long): String = "%.3f s".format(java.util.Locale.US, us / 1_000_000.0)

/** Formats a time as m:ss, or h:mm:ss from one hour. */
fun formatTime(us: Long): String {
    val seconds = us / 1_000_000
    if (seconds >= 3600) {
        return "%d:%02d:%02d".format(java.util.Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
    }
    return "%d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)
}
