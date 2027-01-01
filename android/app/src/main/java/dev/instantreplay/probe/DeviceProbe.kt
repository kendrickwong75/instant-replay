package dev.instantreplay.probe

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.PowerManager
import dev.instantreplay.camera.CameraMode
import dev.instantreplay.camera.CameraModeFinder
import dev.instantreplay.camera.CameraModeSelector
import dev.instantreplay.camera.Lens
import dev.instantreplay.camera.ModeCalibrator
import dev.instantreplay.camera.PreviewHost
import java.util.Locale

/**
 * Records in every candidate mode and measures the frame rate that really arrives.
 * run() blocks for several seconds per mode, so call it from a worker thread.
 * Interrupt that thread to cancel.
 */
class DeviceProbe(
    private val context: Context,
    preview: PreviewHost,
    private val log: (String) -> Unit,
) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val finder = CameraModeFinder(manager)
    private val tester = ModeTester(manager, preview)

    fun run() {
        log("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        log("\n== What the phone advertises ==\n${finder.describeAll().trimEnd()}")

        val cameraId = finder.mainCameraId() ?: return log("\nNo camera found.")
        val candidates = finder.candidates(Lens(cameraId))
        log("\n== Recording tests on camera $cameraId (${candidates.size} modes) ==")
        val selection = CameraModeSelector.select(testAll(candidates))
        val ultrawides = finder.ultrawideLenses(cameraId).map { lens ->
            val modes = finder.candidates(lens)
            log("\n== Recording tests on the ultrawide lens: $lens (${modes.size} modes) ==")
            testAll(modes)
        }
        val fastestAdvertised = candidates
            .filter { it.width == 1920 && it.height == 1080 }
            .maxByOrNull { it.fps }
        if (fastestAdvertised != null && fastestAdvertised.fps > (selection.default?.fps ?: 0)) {
            diagnose(fastestAdvertised)
        }
        logSummary(selection, CameraModeSelector.select(ModeCalibrator.firstWorking(ultrawides.asSequence())))
    }

    /** Returns the modes that delivered what they promise. */
    private fun testAll(candidates: List<CameraMode>): List<CameraMode> {
        val working = mutableListOf<CameraMode>()
        candidates.forEachIndexed { i, mode ->
            log("\n[${i + 1}/${candidates.size}] ${mode.label}")
            try {
                if (test(mode, TestSetup.STANDARD)) working += mode
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                log("  FAIL: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        return working
    }

    /** Retries a failed mode with different settings to find what limits it. */
    private fun diagnose(mode: CameraMode) {
        log("\n== Why did ${mode.label} fail? ==")
        logEncoderLimits(mode)
        val fixes = mutableListOf<String>()
        TestSetup.DIAGNOSIS.forEachIndexed { i, setup ->
            log("\n[${i + 1}/${TestSetup.DIAGNOSIS.size}] ${setup.label}")
            try {
                if (test(mode, setup)) fixes += setup.label
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                log("  FAIL: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        log("\nSetups that reached ${mode.fps} fps: ${fixes.joinToString().ifEmpty { "none" }}")
    }

    private fun logEncoderLimits(mode: CameraMode) {
        for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (!info.isEncoder || !info.isHardwareAccelerated) continue
            for (type in info.supportedTypes) {
                if (type != MediaFormat.MIMETYPE_VIDEO_AVC && type != MediaFormat.MIMETYPE_VIDEO_HEVC) continue
                val video = info.getCapabilitiesForType(type).videoCapabilities ?: continue
                val rates = runCatching {
                    "claims ${video.getSupportedFrameRatesFor(mode.width, mode.height)}, " +
                        "typical ${video.getAchievableFrameRatesFor(mode.width, mode.height) ?: "not stated"}"
                }.getOrDefault("size not supported")
                log("  ${info.name}: $rates fps")
            }
        }
    }

    private fun logSummary(selection: CameraModeSelector.Selection, ultrawide: CameraModeSelector.Selection) {
        log("\n== Result ==")
        log("Default (1080p): ${selection.default?.label ?: "NONE WORKED"}")
        log("Higher resolutions at 60+ fps: " +
            (selection.higherResolutions.joinToString { it.label }.ifEmpty { "none" }))
        log("Ultrawide: " + ultrawide.menu.joinToString { it.label }.ifEmpty { "none" })
        selection.fasterBelowDefault?.let { log("Note: a smaller size runs faster: ${it.label}") }
    }

    /** Returns true if the mode delivered its promised frame rate. */
    private fun test(mode: CameraMode, setup: TestSetup): Boolean {
        val result = tester.measure(mode, MEASURE_MS, setup)
        val heat = context.getSystemService(PowerManager::class.java).currentThermalStatus
        log(String.format(
            Locale.US,
            "  %s: measured %.1f fps, %d frames, %d missed, longest gap %.1f ms",
            if (result.passed) "PASS" else "FAIL",
            result.encoded.measuredFps, result.encoded.frames, result.encoded.missedFrames, result.encoded.longestGapMs,
        ))
        log(String.format(
            Locale.US,
            "  %.1f MB/s, %d keyframes, encoder %s, heat level %d of 6",
            result.bytesPerSecond / 1_000_000, result.keyframes, result.encoderName, heat,
        ))
        log(String.format(
            Locale.US, "  camera itself reported %.1f fps (%d frames)",
            result.camera.measuredFps, result.camera.frames,
        ))
        log("  reported zoom ${result.zoom ?: "none"}, active lens ${result.activeLens ?: "not stated"}")
        return result.passed
    }

    private companion object {
        const val MEASURE_MS = 5_000L
    }
}
