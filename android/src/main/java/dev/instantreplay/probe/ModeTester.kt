package dev.instantreplay.probe

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import dev.instantreplay.camera.CameraController
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.CameraModeFinder
import dev.instantreplay.camera.PreviewHost
import kotlin.math.abs

/** Runs the camera and encoder in one mode for a few seconds and measures what arrives. */
class ModeTester(private val manager: CameraManager, private val preview: PreviewHost) {

    data class Result(
        val encoded: FrameStats,
        /** Counted before the encoder, to show where frames get lost. */
        val camera: FrameStats,
        val bytesPerSecond: Double,
        val keyframes: Int,
        val encoderName: String,
        val passed: Boolean,
        /** What the camera says about its zoom and lens. Null if it says nothing. */
        val zoom: Float?,
        val activeLens: String?,
    )

    /** Blocks. Throws if the phone refuses the mode, or InterruptedException if cancelled. */
    fun measure(mode: CameraMode, measureMs: Long, setup: TestSetup = TestSetup.STANDARD): Result {
        EncoderSink(mode, setup).use { encoder ->
            val surfaces = buildList {
                if (setup.withPreview) {
                    val size = CameraController.previewSize(mode)
                    add(preview.surfaceOfSize(size.width, size.height))
                }
                add(encoder.inputSurface)
            }
            CameraController(manager, mode).use { camera ->
                val cameraFrames = CameraFrameLog()
                camera.startCapture(surfaces, cameraFrames, setup.rateAtSessionSetup)

                Thread.sleep(WARM_UP_MS)
                encoder.startMeasuring()
                cameraFrames.start()
                Thread.sleep(measureMs)
                val encoded = encoder.stopMeasuring()
                val cameraTimes = cameraFrames.stop()

                (camera.error ?: encoder.error)?.let { throw IllegalStateException(it) }
                if (mode.zoomRatio != 1f) {
                    check(abs((cameraFrames.zoom ?: 1f) - mode.zoomRatio) < 0.05f) { "the camera ignored the ultrawide zoom" }
                    // The reported zoom alone is not proof: the lens must have changed too.
                    val lens = cameraFrames.activeLens
                    check(lens == null || CameraModeFinder(manager).isUltrawide(mode.cameraId, lens) != false) {
                        "the camera zoomed out, but kept lens $lens"
                    }
                }
                val stats = FrameStats.from(encoded.timestampsUs, mode.fps)
                return Result(
                    encoded = stats,
                    camera = FrameStats.from(cameraTimes, mode.cameraFps),
                    bytesPerSecond = encoded.bytes * 1000.0 / measureMs,
                    keyframes = encoded.keyframes,
                    encoderName = encoder.name,
                    passed = stats.meets(mode.fps),
                    zoom = cameraFrames.zoom,
                    activeLens = cameraFrames.activeLens,
                )
            }
        }
    }

    /** Collects the time of every frame the camera starts. */
    private class CameraFrameLog : CameraCaptureSession.CaptureCallback() {
        private val timesUs = mutableListOf<Long>()
        private var measuring = false

        /** The zoom the camera says it used. */
        @Volatile var zoom: Float? = null
            private set

        /** The lens a combined camera says it used. */
        @Volatile var activeLens: String? = null
            private set

        override fun onCaptureCompleted(
            session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) zoom = result[CaptureResult.CONTROL_ZOOM_RATIO] ?: zoom
            activeLens = result[CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID] ?: activeLens
        }

        @Synchronized fun start() {
            measuring = true
        }

        @Synchronized fun stop(): List<Long> {
            measuring = false
            return timesUs.toList()
        }

        @Synchronized override fun onCaptureStarted(
            session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long,
        ) {
            if (measuring) timesUs += timestamp / 1_000
        }
    }

    private companion object {
        const val WARM_UP_MS = 1_000L
    }
}
