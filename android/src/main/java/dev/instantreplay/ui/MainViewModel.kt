package dev.instantreplay.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.instantreplay.camera.CameraEngine
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.PreviewHost
import dev.instantreplay.replay.ReplayBuffer
import dev.instantreplay.replay.ReplayController
import dev.instantreplay.replay.ReplayExporter
import dev.instantreplay.replay.ReplayLength
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val preview: PreviewHost = PreviewHost(onReady = ::openIfPossible, onLost = { engine.closeAndWait() })
    private val replayLength = ReplayLength(app)
    private val buffer = ReplayBuffer(ReplayBuffer.memoryBudget(), replayLength.seconds * 1_000_000L)
    private val engine = CameraEngine(app, preview, buffer)
    val replay = ReplayController(buffer, ReplayExporter(app))
    val state = engine.state
    val replaySeconds = MutableStateFlow(replayLength.seconds)

    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Measured frame rate and decoding time. Only useful for testing. */
    val showDetails = MutableStateFlow(prefs.getBoolean(KEY_DETAILS, false))

    /** How far the phone is turned clockwise from upright. */
    var deviceRotation = 0

    init {
        viewModelScope.launch {
            while (true) {
                if (preview.isReady) engine.refreshReadings()
                delay(200)
            }
        }
    }

    val hasPermission: Boolean
        get() = getApplication<Application>()
            .checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    val hasMicrophone: Boolean
        get() = getApplication<Application>()
            .checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun openIfPossible() {
        if (hasPermission && preview.isReady) engine.open()
    }

    fun changeMode(mode: CameraMode) = engine.changeMode(mode)
    fun useLens(ultrawide: Boolean) = engine.useLens(ultrawide)
    fun clearLensNotice() = engine.clearNotice()
    fun recheckModes() = engine.recheckModes()
    fun deleteLastClip() = engine.deleteLastClip()

    fun toggleRecording() {
        if (state.value.isRecording) engine.stopRecording() else engine.startRecording(deviceRotation)
    }

    fun togglePause() {
        if (state.value.status == CameraUiState.Status.PAUSED) engine.resume() else engine.pause()
    }

    /** Works during a recording. A replay that is already open does not change. */
    fun changeReplayLength(deltaSeconds: Int) {
        replayLength.seconds += deltaSeconds
        replaySeconds.value = replayLength.seconds
        buffer.setLength(replayLength.seconds * 1_000_000L)
    }

    /** Where the controls are when the phone is sideways. Remembered between launches. */
    var controlsCorner: Corner
        get() = Corner.entries.find { it.name == prefs.getString(KEY_CORNER, null) } ?: Corner.BOTTOM_RIGHT
        set(value) = prefs.edit().putString(KEY_CORNER, value.name).apply()

    fun toggleDetails() {
        showDetails.value = !showDetails.value
        prefs.edit().putBoolean(KEY_DETAILS, showDetails.value).apply()
    }

    override fun onCleared() {
        replay.shutdown()
        engine.shutdown()
    }

    private companion object {
        const val KEY_DETAILS = "show_details"
        const val KEY_CORNER = "controls_corner"
    }
}
