package dev.instantreplay.codec

/** There is no fixed time limit. A recording can only run out of storage. */
object RecordingLimit {
    /** Shortest recording worth starting. */
    const val MIN_START_US = 10 * 1_000_000L

    /** Tell the user how much room is left if it is less than this. */
    const val LOW_STORAGE_US = 10 * 60 * 1_000_000L

    /** Space left free for the system and for completing the file. */
    private const val RESERVE_BYTES = 300_000_000L

    /** How much longer a recording can run. Zero if there is no room. */
    fun remainingUs(freeBytes: Long, bitRate: Int): Long {
        val roomBytes = (freeBytes - RESERVE_BYTES).coerceAtLeast(0)
        // Encoders can overshoot the requested rate, so plan for 10% more.
        return (roomBytes / (bitRate / 8.0 * 1.1) * 1_000_000).toLong()
    }
}
