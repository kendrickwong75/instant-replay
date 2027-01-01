package dev.instantreplay.codec

/**
 * Decides which frames and sound are saved and what time each gets in the file. Paused time is
 * removed, so the saved video has no gap. Every section starts on a keyframe, or it could not be
 * decoded. Video leads: sound is kept only where there is video, so both always stay in sync.
 */
class RecordingClock(fps: Int, maxUs: Long) {
    /** A stretch of recording between pauses, in camera time. */
    private class Section(val startUs: Long, val offsetUs: Long) {
        var endUs = startUs
    }

    /** Longest allowed video. Can change during a recording as free storage changes. */
    @get:Synchronized @set:Synchronized var maxUs = maxUs

    private val frameUs = 1_000_000L / fps

    /** Oldest first. Past sections stay until the sound, which arrives later, has caught up. */
    private val sections = ArrayDeque<Section>()

    /** False while paused, and while waiting for a keyframe to start a section. */
    private var sectionOpen = false
    private var latestCameraUs = Long.MIN_VALUE

    /** Saved length so far. Excludes paused time. */
    @get:Synchronized var recordedUs = 0L
        private set

    @get:Synchronized var isPaused = false
        private set

    @get:Synchronized var limitReached = false
        private set

    @Synchronized fun pause() {
        isPaused = true
        sectionOpen = false
    }

    @Synchronized fun resume() {
        isPaused = false
    }

    /** Returns the frame's time in the file, or null if the frame must not be saved. */
    @Synchronized fun accept(cameraTimeUs: Long, isKeyframe: Boolean): Long? {
        latestCameraUs = cameraTimeUs
        if (isPaused || limitReached) return null
        if (!sectionOpen) {
            if (!isKeyframe) return null
            sections.addLast(Section(cameraTimeUs, offsetUs = cameraTimeUs - recordedUs))
            sectionOpen = true
        }
        val section = sections.last()
        val fileTimeUs = cameraTimeUs - section.offsetUs
        if (fileTimeUs >= maxUs) {
            limitReached = true
            return null
        }
        recordedUs = fileTimeUs + frameUs
        section.endUs = cameraTimeUs + frameUs
        return fileTimeUs
    }

    /** False if video has not reached this moment yet, so nobody knows if it will be saved. */
    @Synchronized fun isDecided(audioTimeUs: Long) = audioTimeUs <= latestCameraUs

    /** Returns the time in the file for a decided piece of sound, or null if it must not be saved. */
    @Synchronized fun audioFileTime(audioTimeUs: Long): Long? {
        while (sections.size > 1 && audioTimeUs >= sections[1].startUs) sections.removeFirst()
        val section = sections.firstOrNull() ?: return null
        if (audioTimeUs < section.startUs || audioTimeUs >= section.endUs) return null
        return audioTimeUs - section.offsetUs
    }
}
