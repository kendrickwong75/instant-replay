package dev.instantreplay.camera

/** One way to look through a camera. Phones offer their ultrawide lens in different ways. */
data class Lens(
    val cameraId: String,
    /** Size of things in the picture, compared with the main lens: 0.5 shows twice as much in each direction. */
    val view: Float = 1f,
    /** The camera switches to its ultrawide lens at a zoom below 1. */
    val zoomRatio: Float = 1f,
    /** A lens that can only be reached through the camera it belongs to. */
    val physicalId: String? = null,
) {
    companion object {
        /** Lenses that are only slightly wider are not worth a button. */
        private const val WIDE = 0.8f

        /** What decides how much a lens sees. */
        data class Optics(val id: String, val focalLengthMm: Float, val sensorWidthMm: Float)

        private fun view(main: Optics, other: Optics) =
            main.sensorWidthMm / main.focalLengthMm / (other.sensorWidthMm / other.focalLengthMm)

        fun isUltrawide(main: Optics, other: Optics): Boolean = view(main, other) < WIDE

        /**
         * Every way to use the ultrawide lens, best first. [minZoom] is the lowest zoom of the main camera.
         * [separate] are the other rear cameras. [inside] are the lenses that the main camera combines.
         */
        fun ultrawides(main: Optics, minZoom: Float, separate: List<Optics>, inside: List<Optics>): List<Lens> {
            fun widest(lenses: List<Optics>) = lenses.filter { isUltrawide(main, it) }.minByOrNull { view(main, it) }

            // A separate camera is certain to use its own lens. With a zoom, the phone decides.
            val own = listOfNotNull(
                widest(separate)?.let { Lens(it.id, view(main, it)) },
                if (minZoom < WIDE) Lens(main.id, view = minZoom, zoomRatio = minZoom) else null,
            )
            // The most limited way, so only if there is no other.
            return own.ifEmpty { listOfNotNull(widest(inside)?.let { Lens(main.id, view(main, it), physicalId = it.id) }) }
        }
    }
}
