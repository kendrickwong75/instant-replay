/// One camera format of this iPhone, reduced to what the choice depends on.
struct FormatInfo {
    let width: Int
    let height: Int
    let maxFps: Int
    /// Binned formats combine sensor pixels, which is faster but less sharp.
    let isBinned: Bool
}

/// One way to record: a size, a frame rate, and the camera format that provides it.
struct CameraMode: Hashable, Codable {
    let width: Int
    let height: Int
    let fps: Int
    /// Position in the camera's list of formats.
    let formatIndex: Int

    var label: String { "\(height == 2160 ? "4K" : "\(height)p") · \(fps) fps" }

    /// Every 15th frame is a keyframe, which costs extra, so these rates are higher than usual.
    var bitRate: Int { min(max(width * height * fps / 10, 20_000_000), 80_000_000) }

    /// The camera format does not matter to the user.
    func looksLike(_ other: CameraMode) -> Bool { height == other.height && fps == other.fps }

    /// The simplest format that reaches this rate. It usually has the best picture.
    static func match(_ formats: [FormatInfo], height: Int, fps: Int) -> CameraMode? {
        formats.enumerated()
            .filter { $1.height == height && $1.width * 9 == height * 16 && $1.maxFps >= fps }
            .min { a, b in (a.element.maxFps, a.element.isBinned ? 1 : 0) < (b.element.maxFps, b.element.isBinned ? 1 : 0) }
            .map { CameraMode(width: $1.width, height: height, fps: fps, formatIndex: $0) }
    }

    /// The default first: 1080p at its fastest rate, then 1080p at 120 and 60 fps, then larger sizes
    /// that reach at least 60 fps. Sizes below 1080p are never offered.
    static func menu(from formats: [FormatInfo]) -> [CameraMode] {
        let usable = formats.enumerated().filter { _, format in
            format.width * 9 == format.height * 16
                && (format.height == 1080 || (format.height > 1080 && format.maxFps >= 60))
        }
        return Set(usable.map(\.element.height)).sorted().flatMap { height -> [CameraMode] in
            let sameSize = usable.filter { $0.element.height == height }
            func mode(_ choice: (offset: Int, element: FormatInfo), fps: Int) -> CameraMode {
                CameraMode(width: choice.element.width, height: height, fps: fps, formatIndex: choice.offset)
            }
            let fastest = sameSize.max { a, b in
                (a.element.maxFps, a.element.isBinned ? 0 : 1) < (b.element.maxFps, b.element.isBinned ? 0 : 1)
            }!
            var modes = [mode(fastest, fps: fastest.element.maxFps)]
            modes += [120, 60].filter { $0 < fastest.element.maxFps }.compactMap { match(formats, height: height, fps: $0) }
            return modes
        }
    }
}
