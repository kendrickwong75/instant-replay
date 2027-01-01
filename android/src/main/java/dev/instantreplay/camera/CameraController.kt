package dev.instantreplay.camera

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Size
import android.view.Surface
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One open camera. The constructor, startCapture() and close() all block until the phone has
 * finished the step, so use them from a worker thread. The caller must hold camera permission.
 */
class CameraController(
    manager: CameraManager,
    private val mode: CameraMode,
    /** Called at most once, if the camera fails after it has opened. */
    private val onError: (String) -> Unit = {},
) : AutoCloseable {
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val closed = CountDownLatch(1)
    private val device: CameraDevice

    /** Many ultrawide lenses have a fixed focus. */
    private val canFocus = manager.getCameraCharacteristics(mode.physicalId ?: mode.cameraId)[
        CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true

    private val sensor: Rect? =
        manager.getCameraCharacteristics(mode.cameraId)[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE]

    private var session: CameraCaptureSession? = null
    private var surfaces = emptyList<Surface>()
    private var callback: CameraCaptureSession.CaptureCallback? = null

    @Volatile var error: String? = null
        private set

    init {
        val opened = CompletableFuture<CameraDevice>()
        try {
            openDevice(manager, opened)
            device = opened.await("camera open")
        } catch (e: Exception) {
            thread.quitSafely()
            throw e
        }
    }

    @SuppressLint("MissingPermission") // Documented as the caller's duty.
    private fun openDevice(manager: CameraManager, opened: CompletableFuture<CameraDevice>) {
        manager.openCamera(mode.cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                // complete() returns false if we already gave up waiting.
                if (!opened.complete(camera)) camera.close()
            }

            override fun onDisconnected(camera: CameraDevice) = fail(camera, "camera was taken by another app")

            override fun onError(camera: CameraDevice, code: Int) = fail(camera, "camera error code $code")

            override fun onClosed(camera: CameraDevice) = closed.countDown()

            private fun fail(camera: CameraDevice, reason: String) {
                val firstFailure = error == null
                error = reason
                val failedWhileOpening = opened.completeExceptionally(IllegalStateException(reason))
                camera.close()
                if (firstFailure && !failedWhileOpening) onError(reason)
            }
        }, handler)
    }

    fun startCapture(
        surfaces: List<Surface>,
        callback: CameraCaptureSession.CaptureCallback? = null,
        rateAtSessionSetup: Boolean = true,
        /** See [Lens.view]. */
        view: Float = mode.view,
    ) {
        this.surfaces = surfaces
        this.callback = callback
        val request = request(view)
        val ready = CompletableFuture<CameraCaptureSession>()
        val config = SessionConfiguration(
            if (mode.highSpeed) SessionConfiguration.SESSION_HIGH_SPEED else SessionConfiguration.SESSION_REGULAR,
            surfaces.map { surface ->
                OutputConfiguration(surface).apply { mode.physicalId?.let(::setPhysicalCameraId) }
            },
            Executor { handler.post(it) },
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    ready.complete(session)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    ready.completeExceptionally(IllegalStateException("phone refused this session setup"))
                }
            },
        )
        // Telling the camera the frame rate up front avoids a mid-stream reconfiguration.
        if (rateAtSessionSetup) config.sessionParameters = request
        device.createCaptureSession(config)

        session = ready.await("session setup")
        repeat(request)
    }

    /** Changes the zoom while the camera keeps running. */
    fun setView(view: Float) {
        if (session != null) repeat(request(view))
    }

    private fun request(view: Float): CaptureRequest =
        device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            surfaces.forEach(::addTarget)
            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(mode.cameraFps, mode.cameraFps))
            if (canFocus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            val zoom = mode.cameraZoom(view)
            if (zoom == 1f) return@apply
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
            else if (sensor != null) set(CaptureRequest.SCALER_CROP_REGION, centerOf(sensor, zoom))
        }.build()

    private fun repeat(request: CaptureRequest) {
        val session = checkNotNull(session)
        if (mode.highSpeed) {
            val burst = (session as CameraConstrainedHighSpeedCaptureSession).createHighSpeedRequestList(request)
            session.setRepeatingBurst(burst, callback, handler)
        } else {
            session.setRepeatingRequest(request, callback, handler)
        }
    }

    override fun close() {
        device.close()
        // Cleanup must finish even when the caller was cancelled by an interrupt.
        val wasInterrupted = Thread.interrupted()
        try {
            closed.await(TIMEOUT_S, TimeUnit.SECONDS)
        } finally {
            thread.quitSafely()
            if (wasInterrupted) Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val TIMEOUT_S = 5L

        /**
         * High-speed sessions need preview and encoder to be the same size.
         * Normal sessions only guarantee a preview of up to 1080p.
         */
        fun previewSize(mode: CameraMode): Size =
            if (mode.highSpeed) Size(mode.width, mode.height)
            else Size(minOf(mode.width, 1920), minOf(mode.height, 1080))

        /** The middle of the sensor, which fills the picture at this zoom. For Android 10. */
        fun centerOf(sensor: Rect, zoom: Float): Rect {
            val width = (sensor.width() / zoom).toInt()
            val height = (sensor.height() / zoom).toInt()
            val left = (sensor.width() - width) / 2
            val top = (sensor.height() - height) / 2
            return Rect(left, top, left + width, top + height)
        }

        private fun <T> CompletableFuture<T>.await(step: String): T = try {
            get(TIMEOUT_S, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            cancel(false)
            throw IllegalStateException("$step timed out")
        } catch (e: InterruptedException) {
            cancel(false)
            throw e
        } catch (e: ExecutionException) {
            throw IllegalStateException(e.cause?.message ?: "$step failed")
        }
    }
}
