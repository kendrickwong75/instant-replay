package dev.instantreplay.codec

/** Frame rate over the most recent second of video. */
class FpsMeter {
    private val timesUs = ArrayDeque<Long>()

    @Synchronized fun add(timeUs: Long) {
        timesUs.addLast(timeUs)
        while (timeUs - timesUs.first() > 1_000_000) timesUs.removeFirst()
    }

    @Synchronized fun fps(): Double {
        if (timesUs.size < 2) return 0.0
        return (timesUs.size - 1) * 1_000_000.0 / (timesUs.last() - timesUs.first())
    }
}
