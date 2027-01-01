package dev.instantreplay.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodec
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import dev.instantreplay.codec.AudioClock
import dev.instantreplay.codec.AudioRecorder
import dev.instantreplay.codec.ClipStore
import dev.instantreplay.codec.EncodedFrame
import dev.instantreplay.codec.FpsMeter
import dev.instantreplay.codec.RecordingClock
import dev.instantreplay.codec.RecordingLimit
import dev.instantreplay.codec.RecordingWriter
import dev.instantreplay.codec.SavedClip
import dev.instantreplay.codec.VideoEncoder
import dev.instantreplay.probe.ModeTester
import dev.instantreplay.replay.ReplayBuffer
import dev.instantreplay.replay.SoundPacket
import dev.instantreplay.replay.VideoSource
import dev.instantreplay.ui.CameraUiState
import dev.instantreplay.ui.CameraUiState.Status
import dev.instantreplay.ui.formatTime
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Connects the camera, the encoder and the file. All slow camera work runs in order on one
 * worker thread. The encoder runs whenever the preview does, and its output is thrown away
 * unless a recording is active. That lets recording start, pause and resume without
 * restarting the camera.
 */
class CameraEngine(
    private val context: Context,
    private val preview: PreviewHost,
    private val replayBuffer: ReplayBuffer,
) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val store = ModeStore(context)
    private val clips = ClipStore(context)
    private val power = context.getSystemService(PowerManager::class.java)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "camera-worker") }
    private var opening: Future<*>? = null // main thread only

    private class Running(
        val mode: CameraMode, val encoder: VideoEncoder, val camera: CameraController, val fps: FpsMeter,
    )

    private class Recording(
        val clock: RecordingClock, val writer: RecordingWriter, val sound: AudioRecorder?, val bitRate: Int,
    ) {
        /** Sound that is ahead of the video. Audio thread only. */
        val waitingSound = ArrayDeque<Pair<ByteArray, Long>>()
    }

    private var running: Running? = null // worker thread only

    /** See [ZoomMarks]. Not remembered between launches, because the ultrawide lens is often slower. */
    @Volatile private var zoom = 1f

    /** True if both lenses belong to one running camera, so the lens can change at any time. */
    @Volatile private var lensChangesLive = false

    /** Only after a tap, not each time the app comes back. */
    @Volatile private var announceChange = false
    private val recording = AtomicReference<Recording?>()

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state

    @Volatile private var fpsMeter: FpsMeter? = null

    /** Difference between the video's clock and the microphone's clock. */
    @Volatile private var videoClockOffsetUs = 0L

    /** Why the app stopped the last recording by itself. Null if the user stopped it. */
    @Volatile private var stopReason: String? = null
    private var lastStorageCheckMs = 0L // main thread only

    private val heatListener = PowerManager.OnThermalStatusChangedListener { status ->
        val heat = Heat.from(status)
        _state.update { it.copy(heat = heat) }
        if (heat == Heat.TOO_HOT) stopRecording("Stopped: the phone is too hot. Let it cool down.")
    }

    init {
        power.addThermalStatusListener(heatListener)
    }

    /** Opens the camera. Checks which modes work first, if this phone has not been checked yet. */
    fun open() {
        opening?.cancel(true)
        opening = worker.submit { attempt { openNow() } }
    }

    fun changeMode(mode: CameraMode) {
        val now = _state.value
        if (now.isRecording) return
        store.chosen = mode
        // The menu was tapped last, so it wins over the lens.
        if (mode in now.mainLensOnly) zoom = 1f
        open()
    }

    /** [wanted] is one of the zoom marks. Below 1, the ultrawide lens is used. */
    fun setZoom(wanted: Float) {
        val restart = (wanted < 1f) != (zoom < 1f) && !lensChangesLive
        if (restart && _state.value.isRecording) {
            _state.update { it.copy(notice = "Stop recording to change the lens.") }
            return
        }
        zoom = wanted
        _state.update { it.copy(zoom = wanted) }
        if (restart) {
            announceChange = wanted < 1f
            open()
        } else {
            // If the camera is just starting, this waits for it.
            worker.submit {
                try {
                    running?.camera?.setView(zoom)
                } catch (e: Exception) {
                    _state.update { it.copy(notice = "Could not zoom: ${e.message}") }
                }
            }
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    fun recheckModes() {
        if (_state.value.isRecording) return
        store.clear()
        open()
    }

    /** Saves any recording and frees the camera. Waits, because Android needs the surface back. */
    fun closeAndWait() {
        opening?.cancel(true)
        val closing = worker.submit {
            closeNow()
            _state.update { it.copy(status = Status.STARTING) }
        }
        runCatching { closing.get(3, TimeUnit.SECONDS) }
    }

    /** Frees the worker thread. The engine cannot be used afterwards. */
    fun shutdown() {
        power.removeThermalStatusListener(heatListener)
        closeAndWait()
        worker.shutdown()
    }

    /** [deviceRotation] is how far the phone is turned clockwise from upright: 0, 90, 180 or 270. */
    fun startRecording(deviceRotation: Int) {
        worker.submit {
            try {
                startRecordingNow(deviceRotation)
            } catch (e: Exception) {
                _state.update { it.copy(message = "Could not start recording: ${e.message}") }
            }
        }
    }

    fun pause() {
        val active = recording.get() ?: return
        active.clock.pause()
        _state.update { if (it.isRecording) it.copy(status = Status.PAUSED) else it }
    }

    fun resume() {
        val active = recording.get() ?: return
        active.clock.resume()
        worker.submit { running?.encoder?.requestKeyframe() }
        _state.update { if (it.isRecording) it.copy(status = Status.RECORDING) else it }
    }

    fun stopRecording(reason: String? = null) {
        // Only one caller can take the recording, so it is never finished twice.
        val active = recording.getAndSet(null) ?: return
        stopReason = reason
        _state.update {
            it.copy(
                status = if (it.isRecording) Status.READY else it.status,
                recordedUs = active.clock.recordedUs,
                message = listOfNotNull(reason, "Saving…").joinToString("\n"),
            )
        }
        active.sound?.stop()
        active.writer.finish()
    }

    /** Permanently deletes the last saved video, and its frames that can still be replayed. */
    fun deleteLastClip() {
        val clip = _state.value.lastClip ?: return
        worker.submit {
            if (recording.get() != null) return@submit
            val result = try {
                if (clips.delete(clip)) "Deleted ${clip.name}" else "${clip.name} was already deleted."
            } catch (e: Exception) {
                "Could not delete ${clip.name}."
            }
            replayBuffer.clear()
            _state.update { it.copy(lastClip = clips.lastSaved(), message = result) }
        }
    }

    /** Refreshes the numbers that change constantly. Call a few times per second. */
    fun refreshReadings() {
        val fps = fpsMeter?.fps() ?: 0.0
        val active = recording.get()
        active?.let(::checkStorage)
        val replayUs = replayBuffer.availableUs()
        _state.update {
            it.copy(
                measuredFps = fps,
                recordedUs = active?.clock?.recordedUs ?: it.recordedUs,
                limitUs = active?.clock?.maxUs ?: it.limitUs,
                replayUs = replayUs,
            )
        }
    }

    /** Free space can change at any time, because other apps use it too. */
    private fun checkStorage(active: Recording) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastStorageCheckMs < STORAGE_CHECK_MS) return
        lastStorageCheckMs = now
        active.clock.maxUs = active.clock.recordedUs +
            RecordingLimit.remainingUs(freeBytes(), active.bitRate)
    }

    private fun freeBytes() = StatFs((context.getExternalFilesDir(null) ?: context.filesDir).path).availableBytes

    private fun attempt(work: () -> Unit) {
        try {
            work()
        } catch (_: InterruptedException) {
            closeNow() // cancelled because the preview went away or a newer request arrived
        } catch (e: Exception) {
            closeNow()
            _state.update { it.copy(status = Status.ERROR, message = e.message ?: "The camera failed to start.") }
        }
    }

    private fun openNow() {
        closeNow()
        // Keep "Saved" messages: the app may have been in the background when the save finished.
        _state.update { it.copy(status = Status.STARTING, message = if (it.status == Status.ERROR) null else it.message, notice = null) }
        if (recoveryDone.compareAndSet(false, true)) recoverInterrupted()
        _state.update { it.copy(lastClip = clips.lastSaved()) } // it may have been deleted in the gallery
        val (wideModes, mainModes) = (store.loadWorking() ?: findWorkingModes()).partition { it.isUltrawide }
        val main = CameraModeSelector.select(mainModes)
        val mainDefault = checkNotNull(main.default) {
            "No 1080p mode passed the camera check. Close other camera apps and try again."
        }
        val ultrawide = CameraModeSelector.select(wideModes)
        val chosen = store.chosen?.takeIf { it in main.menu } ?: mainDefault
        val mainLensOnly = if (ultrawide.default == null) emptyList()
            else main.menu.filter { mode -> ultrawide.menu.none { LensRule.isSame(it, mode) } }
        val wide = LensRule.ultrawideFor(chosen, ultrawide.menu)
        val marks = ZoomMarks.from(wide?.view, canCrop = wide != null && CameraModeFinder(manager).canCrop(wide))
        if (zoom !in marks) zoom = ZoomMarks.nearest(marks, zoom)
        lensChangesLive = wide != null && wide.sharesSession(chosen)
        _state.update {
            it.copy(zoomMarks = marks, zoom = zoom, chosen = chosen, modes = main.menu, mainLensOnly = mainLensOnly)
        }
        val used = if (zoom < 1f && wide != null) wide else chosen
        startPreview(used)
        if (announceChange) _state.update { it.copy(notice = LensRule.notice(chosen, used)) }
        announceChange = false
    }

    private fun recoverInterrupted() {
        val recovered = runCatching { clips.recoverInterrupted() }.getOrDefault(emptyList())
        if (recovered.isEmpty()) return
        _state.update { it.copy(message = "Recovered an interrupted recording: ${recovered.joinToString { clip -> clip.name }}") }
    }

    private fun findWorkingModes(): List<CameraMode> {
        val finder = CameraModeFinder(manager)
        val cameraId = checkNotNull(finder.mainCameraId()) { "This device has no camera." }
        val tester = ModeTester(manager, preview)
        fun works(lens: Lens) = ModeCalibrator.findWorking(finder.candidates(lens)) { mode ->
            val name = if (mode.isUltrawide) "ultrawide ${mode.sizeLabel}" else mode.sizeLabel
            _state.update { it.copy(status = Status.CHECKING, message = "Testing $name at ${mode.fps} fps") }
            try {
                tester.measure(mode, CHECK_MS).passed
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
        val main = works(Lens(cameraId))
        val working = if (main.isEmpty()) main
            else main + ModeCalibrator.firstWorking(finder.ultrawideLenses(cameraId).asSequence().map(::works))
        _state.update { it.copy(message = null) }
        if (working.isNotEmpty()) store.saveWorking(working)
        return working
    }

    private fun startPreview(mode: CameraMode) {
        val meter = FpsMeter()
        var clockChecked = false
        val encoder = VideoEncoder(VideoEncoder.formatFor(mode), object : VideoEncoder.Listener {
            override fun onFrame(data: ByteBuffer, info: MediaCodec.BufferInfo) {
                if (!clockChecked) {
                    clockChecked = true
                    videoClockOffsetUs = AudioClock.videoOffsetUs(
                        info.presentationTimeUs, System.nanoTime() / 1000, SystemClock.elapsedRealtimeNanos() / 1000)
                }
                meter.add(info.presentationTimeUs)
                recording.get()?.let { save(it, data, info) }
            }

            override fun onError(message: String) = failLater(message)
        })
        var camera: CameraController? = null
        try {
            val size = CameraController.previewSize(mode)
            val surface = preview.surfaceOfSize(size.width, size.height)
            camera = CameraController(manager, mode, ::failLater)
            camera.startCapture(listOf(surface, encoder.inputSurface), view = zoom)
        } catch (e: Exception) {
            camera?.close()
            encoder.close()
            throw e
        }
        running = Running(mode, encoder, camera, meter)
        fpsMeter = meter
        _state.update { it.copy(status = Status.READY, mode = mode, sensorRotation = sensorRotation(mode)) }
    }

    /** Runs on the encoder thread for every frame. */
    private fun save(active: Recording, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        val isKeyframe = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        val fileTimeUs = active.clock.accept(info.presentationTimeUs, isKeyframe)
        if (fileTimeUs != null) {
            val frame = EncodedFrame.copyOf(data, info, fileTimeUs)
            active.writer.write(frame)
            replayBuffer.add(frame)
        } else if (active.clock.limitReached) {
            stopRecording("Stopped: storage is almost full.")
        }
    }

    private val soundListener = object : AudioRecorder.Listener {
        /** Holds sound back until the video shows whether that moment is saved or paused. */
        override fun onSound(data: ByteArray, monotonicUs: Long) {
            val active = recording.get() ?: return
            active.waitingSound.addLast(data to monotonicUs + videoClockOffsetUs)
            while (active.waitingSound.isNotEmpty() && active.clock.isDecided(active.waitingSound.first().second)) {
                val (sound, timeUs) = active.waitingSound.removeFirst()
                active.clock.audioFileTime(timeUs)?.let {
                    active.writer.writeSound(sound, it)
                    replayBuffer.addSound(SoundPacket(sound, it))
                }
            }
        }

        override fun onSoundError() = _state.update { it.copy(noSoundReason = "microphone stopped") }
    }

    private fun sensorRotation(mode: CameraMode) =
        manager.getCameraCharacteristics(mode.physicalId ?: mode.cameraId)[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0

    private fun startRecordingNow(deviceRotation: Int) {
        val current = running ?: return
        if (recording.get() != null) return
        val format = checkNotNull(current.encoder.outputFormat) { "the camera is still starting, try again" }

        val bitRate = VideoEncoder.bitRateFor(current.mode)
        val limitUs = RecordingLimit.remainingUs(freeBytes(), bitRate)
        check(limitUs >= RecordingLimit.MIN_START_US) { "storage is almost full" }
        check(Heat.from(power.currentThermalStatus) != Heat.TOO_HOT) { "the phone is too hot" }

        val uprightRotation = (sensorRotation(current.mode) + deviceRotation) % 360
        // A video without sound is better than no video.
        var noSoundReason: String? = null
        var sound: AudioRecorder? = null
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            noSoundReason = "microphone not allowed"
        } else {
            try {
                sound = AudioRecorder(soundListener)
            } catch (e: Exception) {
                noSoundReason = "microphone not available"
            }
        }
        val writer = try {
            RecordingWriter(context, clips, format, uprightRotation, withSound = sound != null, writerListener)
        } catch (e: Exception) {
            sound?.stop()
            throw e
        }
        replayBuffer.start(VideoSource(format, current.mode.width, current.mode.height, uprightRotation))
        _state.update {
            it.copy(
                status = Status.RECORDING, recordedUs = 0, limitUs = limitUs, noSoundReason = noSoundReason,
                message = if (limitUs < RecordingLimit.LOW_STORAGE_US) "Low storage: room for ${formatTime(limitUs)}" else null,
            )
        }
        recording.set(Recording(RecordingClock(current.mode.fps, limitUs), writer, sound, bitRate))
        current.encoder.requestKeyframe()
    }

    private val writerListener = object : RecordingWriter.Listener {
        override fun onWriteError(message: String) = stopRecording("Stopped: $message.")

        override fun onFinished(clip: SavedClip?) {
            val saved = if (clip != null) "Saved to Movies/InstantReplay: ${clip.name}" else "The video could not be saved."
            val result = listOfNotNull(stopReason, saved).joinToString("\n")
            if (clip != null) _state.update { it.copy(lastClip = clip) }
            _state.update {
                when {
                    it.isRecording -> it // a new recording has already started
                    it.status == Status.ERROR -> it.copy(message = "${it.message}\n$result")
                    else -> it.copy(message = result)
                }
            }
        }
    }

    /** For errors reported on camera or encoder threads, which must not wait for cleanup. */
    private fun failLater(message: String) {
        worker.submit {
            closeNow()
            _state.update { it.copy(status = Status.ERROR, message = message) }
        }
    }

    private fun closeNow() {
        stopRecording()
        fpsMeter = null
        running?.let {
            it.camera.close()
            it.encoder.close()
        }
        running = null
    }

    private companion object {
        /** Once per app start. Later, a hidden video could be one that is still being written. */
        val recoveryDone = AtomicBoolean()
        const val CHECK_MS = 2_000L
        const val STORAGE_CHECK_MS = 3_000L
    }
}
