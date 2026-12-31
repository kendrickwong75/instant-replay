package dev.instantreplay.ui

/** Position and size on screen, in dp. */
data class Pane(val x: Float, val y: Float, val width: Float, val height: Float)

/** Places the live and replay videos so that both are as large as possible. */
object SplitLayout {
    data class Split(val live: Pane, val replay: Pane)

    private const val GAP = 4f

    fun arrange(width: Float, height: Float, liveAspect: Float, replayAspect: Float): Split {
        val halfWidth = (width - GAP) / 2
        val sideBySide = Split(
            fit(0f, 0f, halfWidth, height, liveAspect),
            fit(halfWidth + GAP, 0f, halfWidth, height, replayAspect),
        )
        val halfHeight = (height - GAP) / 2
        val stacked = Split(
            fit(0f, 0f, width, halfHeight, liveAspect),
            fit(0f, halfHeight + GAP, width, halfHeight, replayAspect),
        )
        return if (area(sideBySide) >= area(stacked)) sideBySide else stacked
    }

    /** The replay as large as possible, with a small live picture in its top right corner. */
    fun enlarge(width: Float, height: Float, liveAspect: Float, replayAspect: Float): Split {
        val replay = fit(0f, 0f, width, height, replayAspect)
        val longSide = minOf(120f, maxOf(replay.width, replay.height) / 4)
        val live = fit(0f, 0f, longSide, longSide, liveAspect)
        return Split(live.copy(x = replay.x + replay.width - live.width - GAP, y = replay.y + GAP), replay)
    }

    /** The largest box with this shape (width / height), centered in the given area. */
    fun fit(x: Float, y: Float, width: Float, height: Float, aspect: Float): Pane {
        val fittedWidth = minOf(width, height * aspect)
        val fittedHeight = fittedWidth / aspect
        return Pane(x + (width - fittedWidth) / 2, y + (height - fittedHeight) / 2, fittedWidth, fittedHeight)
    }

    private fun area(split: Split) =
        split.live.width * split.live.height + split.replay.width * split.replay.height
}
