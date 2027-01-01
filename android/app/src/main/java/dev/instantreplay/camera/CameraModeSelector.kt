package dev.instantreplay.camera

/**
 * Applies the product rules to the modes that passed a real recording test:
 *  - default is 1080p at its fastest working rate
 *  - larger sizes are offered only at 60 fps or faster
 *  - 120 and 60 fps are also offered for sizes that can go faster
 *  - sizes below 1080p are never offered
 */
object CameraModeSelector {
    private const val DEFAULT_WIDTH = 1920
    private const val DEFAULT_HEIGHT = 1080
    const val DEFAULT_PIXELS = DEFAULT_WIDTH * DEFAULT_HEIGHT
    const val STANDARD_FPS = 60

    /** Also offered if a size can go faster. Lower rates make smaller files and brighter pictures. */
    val LOWER_RATES = listOf(120, STANDARD_FPS)

    /** If both session types reach the same rate, prefer normal: it has fewer restrictions. */
    val FASTEST_FIRST: Comparator<CameraMode> =
        compareByDescending<CameraMode> { it.fps }.thenBy { it.highSpeed }

    data class Selection(
        val default: CameraMode?,
        /** Sizes above 1080p, smallest first, each at its fastest working rate. */
        val higherResolutions: List<CameraMode>,
        /** Everything the user can choose: the default first, then by size, fastest first. */
        val menu: List<CameraMode>,
        /** Set when a size below 1080p runs faster than the default does. */
        val fasterBelowDefault: CameraMode?,
    )

    fun select(working: List<CameraMode>): Selection {
        val default = working
            .filter { it.width == DEFAULT_WIDTH && it.height == DEFAULT_HEIGHT }
            .minWithOrNull(FASTEST_FIRST)

        val higher = working
            .filter { it.pixels > DEFAULT_PIXELS && it.fps >= STANDARD_FPS }
            .groupBy { it.width to it.height }
            .map { (_, modes) -> modes.minWith(FASTEST_FIRST) }
            .sortedBy { it.pixels }

        val fasterBelow = working
            .filter { it.pixels < DEFAULT_PIXELS && it.fps > (default?.fps ?: 0) }
            .minWithOrNull(FASTEST_FIRST)

        val menu = (listOfNotNull(default) + higher).flatMap { fastest ->
            listOf(fastest) + LOWER_RATES.filter { it < fastest.fps }.mapNotNull { rate ->
                working.firstOrNull { it.width == fastest.width && it.height == fastest.height && it.fps == rate }
            }
        }

        return Selection(default, higher, menu, fasterBelow)
    }
}
