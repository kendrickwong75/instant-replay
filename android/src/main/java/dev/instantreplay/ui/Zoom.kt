package dev.instantreplay.ui

/**
 * How far the replay picture is enlarged and moved. Positions are fractions of the picture's size
 * on screen, measured from its center, so a zoom stays correct when the pane changes size.
 */
data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    val isActive get() = scale > 1.01f

    /** Enlarges around the point between the fingers, then moves along with them. */
    fun change(factor: Float, centerX: Float, centerY: Float, moveX: Float, moveY: Float): Zoom {
        val newScale = (scale * factor).coerceIn(1f, MAX)
        val real = newScale / scale
        val limit = (newScale - 1) / 2 // the picture must always fill its pane
        return Zoom(
            newScale,
            (centerX - (centerX - x) * real + moveX).coerceIn(-limit, limit),
            (centerY - (centerY - y) * real + moveY).coerceIn(-limit, limit),
        )
    }

    private companion object {
        const val MAX = 8f
    }
}

/** Turns a sideways drag into frame steps. Stops at both ends, and turning back works at once. */
class DragStepper(private val pixelsPerFrame: Float, private var position: Int, private val lastPosition: Int) {
    private var rest = 0f

    /** Returns the new position, or null if the finger has not moved far enough. */
    fun drag(pixels: Float): Int? {
        rest += pixels
        val frames = (rest / pixelsPerFrame).toInt()
        rest -= frames * pixelsPerFrame
        val target = (position + frames).coerceIn(0, lastPosition)
        if (target == position) return null
        position = target
        return target
    }
}
