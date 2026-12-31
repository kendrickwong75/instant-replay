/// Decides which frames and sound are saved and what time each gets in the file. Paused time is
/// removed, so the saved video has no gap. Every section starts on a keyframe, or it could not be
/// decoded. Video leads: sound is kept only where there is video, so both always stay in sync.
/// All times are in microseconds. Not thread-safe.
struct RecordingClock {
    /// A stretch of recording between pauses, in camera time.
    private struct Section {
        let startUs: Int64
        let offsetUs: Int64
        var endUs: Int64
    }

    /// Longest allowed video. Changes during a recording as free storage changes.
    var maxUs: Int64

    private let frameUs: Int64
    /// Oldest first. Past sections stay until the sound, which arrives earlier but waits, has caught up.
    private var sections: [Section] = []
    /// False while paused, and while waiting for a keyframe to start a section.
    private var sectionOpen = false
    private var latestCameraUs = Int64.min
    private var soundEndUs = Int64.min

    /// Saved length so far. Excludes paused time.
    private(set) var recordedUs: Int64 = 0
    private(set) var isPaused = false
    private(set) var limitReached = false

    init(fps: Int, maxUs: Int64) {
        frameUs = 1_000_000 / Int64(fps)
        self.maxUs = maxUs
    }

    /// The next frame can only be saved if it is a keyframe.
    var needsKeyframe: Bool { !isPaused && !sectionOpen && !limitReached }

    mutating func pause() {
        isPaused = true
        sectionOpen = false
    }

    mutating func resume() { isPaused = false }

    /// Returns the frame's time in the file, or nil if the frame must not be saved.
    mutating func accept(_ cameraUs: Int64, isKeyframe: Bool) -> Int64? {
        latestCameraUs = cameraUs
        if isPaused || limitReached { return nil }
        if !sectionOpen {
            guard isKeyframe else { return nil }
            sections.append(Section(startUs: cameraUs, offsetUs: cameraUs - recordedUs, endUs: cameraUs))
            sectionOpen = true
        }
        let last = sections.count - 1
        let fileUs = cameraUs - sections[last].offsetUs
        if fileUs >= maxUs {
            limitReached = true
            return nil
        }
        recordedUs = fileUs + frameUs
        sections[last].endUs = cameraUs + frameUs
        return fileUs
    }

    /// False if video has not reached this moment yet, so nobody knows if it will be saved.
    func isDecided(soundUs: Int64) -> Bool { soundUs <= latestCameraUs }

    /// Returns the time in the file for a decided piece of sound, or nil if it must not be saved.
    /// After a pause, a piece that would overlap the previous one is skipped (about 20 ms).
    mutating func soundFileTime(_ soundUs: Int64, durationUs: Int64) -> Int64? {
        while sections.count > 1 && soundUs >= sections[1].startUs { sections.removeFirst() }
        guard let section = sections.first, soundUs >= section.startUs, soundUs < section.endUs else { return nil }
        let fileUs = soundUs - section.offsetUs
        if soundEndUs != .min && fileUs < soundEndUs - 1_000 { return nil }
        soundEndUs = fileUs + durationUs
        return fileUs
    }
}
