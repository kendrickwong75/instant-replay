package dev.instantreplay.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaCodec
import android.os.Build
import android.util.Size

/** Reads what the phone claims to support. A claim is not proof, so DeviceProbe tests each mode. */
class CameraModeFinder(private val manager: CameraManager) {

    /** The first rear camera, which is normally the main one. Falls back to any camera. */
    fun mainCameraId(): String? {
        val ids = manager.cameraIdList
        return ids.firstOrNull {
            manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] ==
                CameraMetadata.LENS_FACING_BACK
        } ?: ids.firstOrNull()
    }

    /** Every way to reach the ultrawide lens that belongs to the main camera, best first. */
    fun ultrawideLenses(mainId: String): List<Lens> {
        val main = optics(mainId) ?: return emptyList()
        val info = manager.getCameraCharacteristics(mainId)
        val facing = info[CameraCharacteristics.LENS_FACING]
        val others = manager.cameraIdList.filter {
            it != mainId && manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == facing
        }
        return Lens.ultrawides(
            main, minZoom(info), others.mapNotNull(::optics), info.physicalCameraIds.mapNotNull(::optics))
    }

    /** Whether a lens inside the main camera is the ultrawide one. Null if the phone does not say. */
    fun isUltrawide(mainId: String, insideId: String): Boolean? {
        return Lens.isUltrawide(optics(mainId) ?: return null, optics(insideId) ?: return null)
    }

    /** Null for depth and infrared cameras, which do not make normal pictures. */
    private fun optics(id: String): Lens.Companion.Optics? {
        val info = manager.getCameraCharacteristics(id)
        val normal = info[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true
        val colors = info[CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]
        val isGray = colors == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO ||
            colors == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR
        val focal = info[CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.minOrNull() ?: 0f
        val width = info[CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE]?.width ?: 0f
        if (!normal || isGray || focal <= 0 || width <= 0) return null
        return Lens.Companion.Optics(id, focal, width)
    }

    private fun minZoom(info: CameraCharacteristics): Float =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) 1f
        else info[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE]?.lower ?: 1f

    /** True if the ultrawide picture can be cropped until it shows as much as the main lens. */
    fun canCrop(ultrawide: CameraMode): Boolean {
        if (ultrawide.physicalId != null) return false // Android does not promise this for a lens inside another camera
        val info = manager.getCameraCharacteristics(ultrawide.cameraId)
        val max = (if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) null else info[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE]?.upper)
            ?: info[CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f
        return max >= ultrawide.cameraZoom(1f)
    }

    /** Widescreen modes worth testing, largest and fastest first. */
    fun candidates(lens: Lens): List<CameraMode> {
        val cameraId = lens.cameraId
        val info = manager.getCameraCharacteristics(lens.physicalId ?: cameraId)
        val map = info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: return emptyList()
        val modes = mutableSetOf<CameraMode>()

        // Android does not allow high speed for a lens inside a combined camera. At high speed, the
        // Galaxy S22 keeps the main lens when zooming out, although it reports the lower zoom.
        if (supportsHighSpeed(info) && lens.physicalId == null && lens.zoomRatio == 1f) {
            for (size in map.highSpeedVideoSizes.filter(::isUsableSize)) {
                // Recording with a live preview requires a fixed range, such as [240, 240].
                map.getHighSpeedVideoFpsRangesFor(size)
                    .filter { it.lower == it.upper }
                    .forEach { modes += CameraMode(cameraId, size.width, size.height, it.upper, true) }
            }
        }

        val normalRates = info[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]
            .orEmpty()
            .filter { it.lower == it.upper && it.upper >= 30 }
            .map { it.upper }
        for (size in map.getOutputSizes(MediaCodec::class.java).orEmpty().filter(::isUsableSize)) {
            for (fps in normalRates) {
                // At 30 fps only 1080p matters: it is the last-resort default.
                if (fps < 60 && size != FULL_HD) continue
                modes += CameraMode(cameraId, size.width, size.height, fps, false)
            }
        }
        return modes.map {
            it.copy(view = lens.view, zoomRatio = lens.zoomRatio, physicalId = lens.physicalId)
        }.sortedWith(compareByDescending<CameraMode> { it.pixels }.thenByDescending { it.fps })
    }

    /** Everything each camera advertises, for the report. */
    fun describeAll(): String = buildString {
        for (id in manager.cameraIdList) {
            val info = manager.getCameraCharacteristics(id)
            val facing = when (info[CameraCharacteristics.LENS_FACING]) {
                CameraMetadata.LENS_FACING_BACK -> "back"
                CameraMetadata.LENS_FACING_FRONT -> "front"
                else -> "external"
            }
            val focal = info[CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]
                ?.joinToString("/").orEmpty()
            appendLine("Camera $id ($facing, focal length $focal mm)")
            appendLine("  hardware level: ${levelName(info[CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL])}")
            appendLine("  normal fps ranges: " +
                info[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty().joinToString())
            appendLine("  high-speed capability: ${if (supportsHighSpeed(info)) "yes" else "no"}")
            if (minZoom(info) < 1f) appendLine("  lowest zoom: ${minZoom(info)}")
            if (info.physicalCameraIds.isNotEmpty()) appendLine("  combines lenses: ${info.physicalCameraIds.joinToString { optics(it)?.toString() ?: it }}")
            val map = info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
            if (map == null) {
                appendLine("  no stream sizes listed")
                continue
            }
            for (size in map.highSpeedVideoSizes.orEmpty()) {
                appendLine("  high-speed $size: ${map.getHighSpeedVideoFpsRangesFor(size).joinToString()}")
            }
            for (size in map.getOutputSizes(MediaCodec::class.java).orEmpty().filter(::isUsableSize)) {
                val frameNs = map.getOutputMinFrameDuration(MediaCodec::class.java, size)
                val max = if (frameNs > 0) "${Math.round(1e9 / frameNs)} fps" else "not stated"
                appendLine("  normal $size: advertised maximum $max")
            }
        }
    }

    private fun supportsHighSpeed(info: CameraCharacteristics): Boolean =
        info[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO
        ) == true

    private fun isUsableSize(size: Size): Boolean =
        size.width in 1280..3840 && size.width * 9 == size.height * 16

    private fun levelName(level: Int?): String = when (level) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "unknown"
    }

    private companion object {
        val FULL_HD = Size(1920, 1080)
    }
}
