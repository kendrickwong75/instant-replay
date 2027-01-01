package dev.instantreplay.camera

import dev.instantreplay.camera.CameraModeSelector.DEFAULT_PIXELS
import dev.instantreplay.camera.CameraModeSelector.FASTEST_FIRST
import dev.instantreplay.camera.CameraModeSelector.LOWER_RATES
import dev.instantreplay.camera.CameraModeSelector.STANDARD_FPS

/**
 * Finds the modes a phone really delivers, with as few tests as possible. Phones can advertise
 * a rate they do not reach: the Galaxy S10e lists 240 fps but delivers 120.
 */
object ModeCalibrator {
    /** For each size: the fastest working mode, and the lower rates that the menu offers. */
    fun findWorking(candidates: List<CameraMode>, works: (CameraMode) -> Boolean): List<CameraMode> =
        candidates
            .filter { it.pixels >= DEFAULT_PIXELS }
            .filter { it.pixels == DEFAULT_PIXELS || it.fps >= STANDARD_FPS }
            .groupBy { it.width to it.height }
            .toSortedMap(compareBy { it.first * it.second })
            .values
            .flatMap { sameSize ->
                val fastest = sameSize.sortedWith(FASTEST_FIRST).firstOrNull(works)
                    ?: return@flatMap emptyList()
                listOf(fastest) + LOWER_RATES.filter { it < fastest.fps }.mapNotNull { rate ->
                    // Some phones, such as the S10e, have no 60 fps mode: use the faster one and drop frames.
                    val choices = sameSize.filter { it.fps == rate }.sortedWith(FASTEST_FIRST) +
                        listOfNotNull(fastest.savedAt(rate))
                    choices.firstOrNull(works)
                }
            }

    /** Of several ways to use the same lens, the first that works at 1080p. Later ones are not even tested. */
    fun firstWorking(workingPerLens: Sequence<List<CameraMode>>): List<CameraMode> =
        workingPerLens.firstOrNull { CameraModeSelector.select(it).default != null }.orEmpty()
}
