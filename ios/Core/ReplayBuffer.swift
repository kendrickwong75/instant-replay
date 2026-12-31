/// A compressed frame. `Data` is the video data itself; tests use something simpler.
struct EncodedFrame<Data> {
    let data: Data
    let bytes: Int
    let timeUs: Int64
    let isKeyframe: Bool
}

/// A piece of sound. Only used when a replay is saved; the replay itself is silent.
struct SoundPiece<Data> {
    let data: Data
    let timeUs: Int64
}

/// Keeps the most recent seconds of compressed video in memory. Frames are stored in groups that
/// each start with a keyframe, and old video is dropped one whole group at a time, because the
/// rest of a group cannot be decoded without its keyframe. Not thread-safe.
///
/// It always keeps the longest time a user can choose. The chosen length only decides how much a
/// replay shows, so a longer length works at once, even while the recording is paused.
struct ReplayBuffer<Data> {
    static var secondsRange: ClosedRange<Int> { 1...30 }
    private static var keepUs: Int64 { Int64(secondsRange.upperBound) * 1_000_000 }

    private var groups: [[EncodedFrame<Data>]] = []
    private var sound: [SoundPiece<Data>] = []
    private var bytes = 0
    private let maxBytes: Int

    /// Used from the next replay on.
    var lengthUs: Int64

    init(maxBytes: Int, lengthUs: Int64) {
        self.maxBytes = maxBytes
        self.lengthUs = lengthUs
    }

    mutating func clear() {
        groups = []
        sound = []
        bytes = 0
    }

    mutating func add(_ frame: EncodedFrame<Data>) {
        if frame.isKeyframe {
            groups.append([frame])
        } else {
            guard !groups.isEmpty else { return }
            groups[groups.count - 1].append(frame)
        }
        bytes += frame.bytes
        dropOld()
    }

    /// Sound is kept for as long as the video around it.
    mutating func add(sound piece: SoundPiece<Data>) {
        if !groups.isEmpty { sound.append(piece) }
    }

    /// How much video can be replayed now.
    var availableUs: Int64 {
        guard let first = groups.first?.first, let newest = groups.last?.last else { return 0 }
        return min(lengthUs, newest.timeUs - first.timeUs)
    }

    /// Nil if there is nothing to replay. The clip stays valid while recording continues.
    func snapshot() -> ReplayClip<Data>? {
        guard let newest = groups.last?.last else { return nil }
        let startUs = newest.timeUs - lengthUs
        // Leave out groups that are too old, so an open replay does not hold their memory.
        let firstGroup = groups.lastIndex { $0[0].timeUs <= startUs } ?? 0
        let frames = groups[firstGroup...].flatMap { $0 }
        return ReplayClip(
            frames: frames, firstVisible: frames.firstIndex { $0.timeUs > startUs } ?? 0,
            sound: sound.filter { $0.timeUs >= frames[0].timeUs })
    }

    private mutating func dropOld() {
        guard let newestUs = groups.last?.last?.timeUs else { return }
        while groups.count > 1 {
            let coveredWithoutOldest = newestUs - groups[1][0].timeUs
            if coveredWithoutOldest < Self.keepUs && bytes <= maxBytes { return }
            bytes -= groups.removeFirst().reduce(0) { $0 + $1.bytes }
            let oldestUs = groups[0][0].timeUs
            sound.removeFirst(sound.firstIndex { $0.timeUs >= oldestUs } ?? sound.count)
        }
    }
}

/// A frozen copy of the replay buffer. The first few frames may be older than the user asked for:
/// they are needed to decode the first visible one, but are not shown.
struct ReplayClip<Data> {
    let frames: [EncodedFrame<Data>]
    let firstVisible: Int
    var sound: [SoundPiece<Data>] = []

    var lastIndex: Int { frames.count - 1 }
    var visibleCount: Int { frames.count - firstVisible }

    /// The frames from the keyframe at or before `index` up to the next keyframe. They decode together.
    func group(containing index: Int) -> Range<Int> {
        var start = index
        while start > 0 && !frames[start].isKeyframe { start -= 1 }
        var end = index + 1
        while end < frames.count && !frames[end].isKeyframe { end += 1 }
        return start..<end
    }

    /// Time of a frame compared with the newest one. Zero or negative.
    func timeFromEndUs(_ index: Int) -> Int64 { frames[index].timeUs - frames[lastIndex].timeUs }

    /// The frame on screen when `elapsedUs` of video has played since frame `start`.
    func index(from start: Int, afterUs elapsedUs: Int64) -> Int {
        let dueUs = frames[start].timeUs + elapsedUs
        var index = start
        while index < lastIndex && frames[index + 1].timeUs <= dueUs { index += 1 }
        return index
    }
}
