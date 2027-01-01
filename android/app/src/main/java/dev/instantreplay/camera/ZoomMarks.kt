package dev.instantreplay.camera

import kotlin.math.abs
import kotlin.math.roundToInt

/** The zooms on the scale, compared with the main lens: 0.5 shows twice as much in each direction. */
object ZoomMarks {
    /**
     * From the full picture of the ultrawide lens to the main lens, with a mark for each tenth.
     * Only these two if the phone cannot crop the ultrawide picture. Empty without an ultrawide lens.
     */
    fun from(ultrawideView: Float?, canCrop: Boolean): List<Float> {
        if (ultrawideView == null) return emptyList()
        val between = if (canCrop) (ultrawideView * 10).roundToInt() + 1..9 else IntRange.EMPTY
        return listOf(ultrawideView) + between.map { it / 10f } + 1f
    }

    fun nearest(marks: List<Float>, zoom: Float): Float = marks.minByOrNull { abs(it - zoom) } ?: 1f

    /** Such as "0.5×" or "1×". */
    fun label(zoom: Float): String {
        val tenths = (zoom * 10).roundToInt()
        return if (tenths % 10 == 0) "${tenths / 10}×" else "${tenths / 10}.${tenths % 10}×"
    }
}
