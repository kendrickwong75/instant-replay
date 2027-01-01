package dev.instantreplay.camera

/** Decides what the ultrawide lens records when it cannot do everything the main lens can. */
object LensRule {
    /** The frame rate matters most, because the app is made for looking at fast movements. Then the size. */
    fun ultrawideFor(chosen: CameraMode, ultrawide: List<CameraMode>): CameraMode? {
        val notLarger = ultrawide.filter { it.pixels <= chosen.pixels }
        val rate = notLarger.filter { it.fps <= chosen.fps }.maxOfOrNull { it.fps }
            ?: notLarger.minOfOrNull { it.fps }
        return notLarger.filter { it.fps == rate }.maxByOrNull { it.pixels }
    }

    fun isSame(a: CameraMode, b: CameraMode) = a.width == b.width && a.height == b.height && a.fps == b.fps

    /** Tells the user what changed. Null if nothing did. */
    fun notice(chosen: CameraMode, used: CameraMode): String? =
        if (isSame(chosen, used)) null
        else "Ultrawide has no ${chosen.shortLabel}.\nUsing ${used.shortLabel}."
}
