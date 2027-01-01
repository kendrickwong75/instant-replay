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
    /** The three values below are explained in [Lens]. */
    val view: Float = 1f,
    val zoomRatio: Float = 1f,
    val physicalId: String? = null,
) {
    val isUltrawide: Boolean get() = view < 1f
    val pixels: Int get() = width * height
    val sizeLabel: String get() = if (height == 2160) "4K" else "${height}p"
    /** The way users see it. */
    val shortLabel: String get() = "$sizeLabel · $fps fps"
    val label: String
        get() = "${width}x$height @ $fps fps (${if (isUltrawide) "ultrawide, " else ""}${if (highSpeed) "high-speed" else "normal"} session)"

    /** The zoom to ask this camera for, so that the picture shows [view]. */
    fun cameraZoom(view: Float): Float = zoomRatio * (view / this.view)

    /** True if the camera can go from one mode to the other by zooming, without a restart. */
    fun sharesSession(other: CameraMode): Boolean =
        physicalId == null && copy(view = other.view, zoomRatio = other.zoomRatio) == other

    /** The same camera setup, saved at a lower rate. Null if frames could not be dropped evenly. */
    fun savedAt(lowerFps: Int): CameraMode? =
        if (lowerFps < cameraFps && cameraFps % lowerFps == 0) copy(fps = lowerFps) else null
}
