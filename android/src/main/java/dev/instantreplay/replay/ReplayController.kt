package dev.instantreplay.replay

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ReplayUiState(
    val open: Boolean = false,
    /** Position within the visible frames, from 0 to count - 1. */
    val position: Int = 0,
    val count: Int = 0,
    val timeFromEndUs: Long = 0,
    val aspect: Float = 9f / 16,
    val playing: Boolean = false,
    val speed: Float = ReplayController.SPEEDS[1],
    val stepMs: Long = 0,
    /** A requested frame is still being decoded. */
    val busy: Boolean = false,
    val error: String? = null,
    /** A frame or clip is being saved. */
    val saving: Boolean = false,
    /** Result of saving. Stays when the replay is closed. */
    val notice: String? = null,
)

/** Connects the buffer, the player and the replay pane. Call everything on the main thread. */
class ReplayController(private val buffer: ReplayBuffer, private val exporter: ReplayExporter) {
    private val saver = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow(ReplayUiState())
    val state: StateFlow<ReplayUiState> = _state

    @Volatile private var clip: ReplayClip? = null
    private var player: ReplayPlayer? = null
    private var view: TextureView? = null
    private var surface: Surface? = null

    /** Opens on the newest frame. Also used to jump to the latest video while already open. */
    fun openLatest() {
        val latest = buffer.snapshot() ?: return
        stopPlayer()
        clip = latest
        _state.update {
            ReplayUiState(
                open = true, position = latest.visibleCount - 1, count = latest.visibleCount,
                aspect = latest.source.uprightAspect, speed = it.speed,
                saving = it.saving, notice = it.notice,
            )
        }
        startPlayer(latest.lastIndex)
    }

    fun close() {
        stopPlayer()
        clip = null // frees the memory
        _state.update { ReplayUiState(speed = it.speed, saving = it.saving, notice = it.notice) }
    }

    /** Frees everything. A save that has started still completes. */
    fun shutdown() {
        close()
        saver.shutdown()
    }

    /** Saves the frame that is on screen. */
    fun saveFrame() {
        val position = _state.value.position
        save { exporter.saveFrame(it, it.firstVisible + position) }
    }

    fun saveReplay() = save(exporter::saveReplay)

    private fun save(export: (ReplayClip) -> String) {
        val clip = clip ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, notice = null) }
        saver.execute {
            val result = try {
                export(clip)
            } catch (e: Exception) {
                "Could not save: ${e.message ?: e.javaClass.simpleName}"
            }
            _state.update { it.copy(saving = false, notice = result) }
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    fun step(frames: Int) = player?.step(frames) ?: Unit
    fun seek(position: Int) = clip?.let { player?.seek(it.firstVisible + position) } ?: Unit
    fun togglePlay() = player?.togglePlay() ?: Unit

    fun nextSpeed() {
        val speed = SPEEDS[(SPEEDS.indexOf(_state.value.speed) + 1) % SPEEDS.size]
        _state.update { it.copy(speed = speed) }
        player?.setSpeed(speed)
    }

    fun attach(textureView: TextureView) {
        view = textureView
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                if (view !== textureView) return
                surface = Surface(texture)
                clip?.let { startPlayer(it.firstVisible + _state.value.position) }
            }

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                if (view === textureView) {
                    stopPlayer() // must be done with the surface before this returns
                    surface?.release()
                    surface = null
                }
                return true
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
    }

    private fun startPlayer(index: Int) {
        val clip = clip ?: return
        val surface = surface ?: return // onSurfaceTextureAvailable will call again
        stopPlayer()
        player = ReplayPlayer(
            clip, index, _state.value.speed,
            openStepper = { FrameStepper(clip, HardwareFrameDecoder(clip, surface)) },
            onState = { new -> show(clip, new) },
        )
    }

    private fun stopPlayer() {
        player?.close()
        player = null
        _state.update { it.copy(playing = false, busy = false) }
    }

    private fun show(from: ReplayClip, new: ReplayPlayer.State) = _state.update {
        if (clip !== from) return@update it // late news from a clip that was already replaced
        val index = if (new.index >= 0) new.index else from.firstVisible + it.position
        it.copy(
            position = index - from.firstVisible,
            timeFromEndUs = from.timeFromEndUs(index),
            playing = new.playing, stepMs = new.stepMs, busy = new.busy, error = new.error,
        )
    }

    companion object {
        val SPEEDS = listOf(1f / 8, 1f / 4, 1f / 2, 1f)
    }
}
