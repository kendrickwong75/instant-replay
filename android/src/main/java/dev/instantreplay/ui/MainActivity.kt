package dev.instantreplay.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.instantreplay.probe.ProbeActivity

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    private var hasPermission by mutableStateOf(false)
    private var wasDenied by mutableStateOf(false)

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        wasDenied = !model.hasPermission
        hasPermission = model.hasPermission
        model.openIfPossible()
    }

    /** Records either way. Without the microphone, the video has no sound. */
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.toggleRecording()
    }

    private fun recordOrStop() {
        val starting = !model.state.value.isRecording
        if (starting && !model.hasMicrophone) askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        else model.toggleRecording()
    }

    private val actions by lazy {
        CameraActions(
            record = ::recordOrStop,
            pause = model::togglePause,
            mode = model::changeMode,
            ultrawide = model::useLens,
            clearLensNotice = model::clearLensNotice,
            recheck = model::recheckModes,
            retry = model::openIfPossible,
            diagnostics = { startActivity(Intent(this, ProbeActivity::class.java)) },
            deleteLast = model::deleteLastClip,
            replayLength = model::changeReplayLength,
            openReplay = model.replay::openLatest,
            closeReplay = model.replay::close,
            step = model.replay::step,
            seek = model.replay::seek,
            play = model.replay::togglePlay,
            speed = model.replay::nextSpeed,
            saveFrame = model.replay::saveFrame,
            saveReplay = model.replay::saveReplay,
            clearNotice = model.replay::clearNotice,
            toggleDetails = model::toggleDetails,
            moveControls = { model.controlsCorner = it },
        )
    }

    private lateinit var rotationListener: OrientationEventListener

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // The screen can lag behind or skip upside-down, so read the real rotation from the sensor.
        rotationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) model.deviceRotation = (degrees + 45) / 90 * 90 % 360
            }
        }

        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val replay by model.replay.state.collectAsStateWithLifecycle()
            val replaySeconds by model.replaySeconds.collectAsStateWithLifecycle()
            val showDetails by model.showDetails.collectAsStateWithLifecycle()
            // Compare the camera's mounting with the screen, because on a tablet or in a split window
            // the shape of the app's window does not tell which way the picture goes.
            LocalConfiguration.current // read again after every rotation
            val screenRotation = (LocalView.current.display?.rotation ?: 0) * 90
            val liveIsWide = (state.sensorRotation - screenRotation + 360) % 180 == 0
            BackHandler(enabled = replay.open) { model.replay.close() }
            if (hasPermission) {
                CameraScreen(
                    state = state,
                    replay = replay,
                    replaySeconds = replaySeconds,
                    attachPreview = model.preview::attach,
                    attachReplay = model.replay::attach,
                    actions = actions,
                    liveIsWide = liveIsWide,
                    showDetails = showDetails,
                    firstCorner = model.controlsCorner,
                )
            } else {
                PermissionScreen(
                    denied = wasDenied,
                    onAllow = { askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                    onSettings = {
                        startActivity(Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        hasPermission = model.hasPermission // may have changed in system settings
        rotationListener.enable()
    }

    override fun onStop() {
        rotationListener.disable()
        super.onStop()
    }
}
