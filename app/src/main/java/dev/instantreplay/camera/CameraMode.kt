package dev.instantreplay.camera

/** One way to record: a size, a fixed frame rate, and the camera session it needs. */
data class CameraMode(
    val cameraId: String,
    val width: Int,
    val height: Int,
    /** Frame rate of the saved video. */
    val fps: Int,
    /** True if Android only offers this rate through a constrained high-speed session. */
    val highSpeed: Boolean,
    /** Frame rate of the camera. If it is higher than [fps], the extra frames are dropped before encoding. */
    val cameraFps: Int = fps,
) {
    val pixels: Int get() = width * height
    val sizeLabel: String get() = if (height == 2160) "4K" else "${height}p"
    val label: String
        get() = "${width}x$height @ $fps fps (${if (highSpeed) "high-speed" else "normal"} session)"

    /** The same camera setup, saved at a lower rate. Null if frames could not be dropped evenly. */
    fun savedAt(lowerFps: Int): CameraMode? =
        if (lowerFps < cameraFps && cameraFps % lowerFps == 0) copy(fps = lowerFps) else null
}
