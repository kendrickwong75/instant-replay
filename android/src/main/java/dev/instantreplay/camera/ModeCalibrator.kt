package dev.instantreplay.camera

import dev.instantreplay.camera.CameraModeSelector.DEFAULT_PIXELS
import dev.instantreplay.camera.CameraModeSelector.FASTEST_FIRST
import dev.instantreplay.camera.CameraModeSelector.STANDARD_FPS

/**
 * Finds the modes a phone really delivers, with as few tests as possible. Phones can advertise
 * a rate they do not reach: the Galaxy S10e lists 240 fps but delivers 120.
 */
object ModeCalibrator {
    /** For each size: the fastest working mode, and a 60 fps mode if the fastest is above that. */
    fun findWorking(candidates: List<CameraMode>, works: (CameraMode) -> Boolean): List<CameraMode> =
        candidates
            .filter { it.pixels >= DEFAULT_PIXELS }
            .filter { it.pixels == DEFAULT_PIXELS || it.fps >= STANDARD_FPS }
            .groupBy { it.width to it.height }
            .toSortedMap(compareBy { it.first * it.second })
            .values
            .flatMap { sameSize ->
                val fastest = sameSize.sortedWith(FASTEST_FIRST).firstOrNull(works)
                val standard = if (fastest != null && fastest.fps > STANDARD_FPS) {
                    // Some phones, such as the S10e, have no 60 fps mode: use the faster one and drop frames.
                    val choices = sameSize.filter { it.fps == STANDARD_FPS }.sortedWith(FASTEST_FIRST) +
                        listOfNotNull(fastest.savedAt(STANDARD_FPS))
                    choices.firstOrNull(works)
                } else null
                listOfNotNull(fastest, standard)
            }

    /** Of several ways to use the same lens, the one with the fastest 1080p. Earlier ones win a tie. */
    fun fastestLens(workingPerLens: List<List<CameraMode>>): List<CameraMode> =
        workingPerLens.maxByOrNull { CameraModeSelector.select(it).default?.fps ?: 0 }.orEmpty()
}
