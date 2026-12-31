import Foundation

enum Lens: Equatable {
    case main, ultraWide
    /// A combined camera of iOS, which changes between its lenses without a gap.
    case both
}

/// One lens, and the format to use it with.
struct Source: Equatable {
    let lens: Lens
    let mode: CameraMode
}

/// Decides which lens to use for a zoom. Zoom is counted as in Apple's camera app: 1 is the
/// main lens, and the ultrawide lens starts at about 0.5.
///
/// The combined camera zooms smoothly through all lenses, but it often lacks the fastest frame
/// rates. For those, the app changes the lens itself, which restarts the camera and is therefore
/// not possible during a recording.
struct LensPlan {
    static let maxZoom = 8.0

    var main: [FormatInfo]
    var ultraWide: [FormatInfo] = []
    var both: [FormatInfo] = []
    /// Zoom at which the ultrawide lens shows its full picture.
    var widest = 0.5

    var menu: [CameraMode] { CameraMode.menu(from: main) }

    /// `current` is the lens in use. It is kept near the limit, so shaky fingers do not change it all the time.
    func source(for chosen: CameraMode, zoom: Double, current: Lens?) -> Source {
        if let mode = CameraMode.match(both, height: chosen.height, fps: chosen.fps) { return Source(lens: .both, mode: mode) }
        if zoom < (current == .ultraWide ? 1 : 0.95), let mode = ultraWideMode(for: chosen) {
            return Source(lens: .ultraWide, mode: mode)
        }
        return Source(lens: .main, mode: chosen)
    }

    /// The same size and frame rate if possible. Otherwise the fastest 1080p, but not faster than chosen.
    private func ultraWideMode(for chosen: CameraMode) -> CameraMode? {
        if let same = CameraMode.match(ultraWide, height: chosen.height, fps: chosen.fps) { return same }
        guard let fastest = CameraMode.menu(from: ultraWide).first else { return nil }
        return fastest.fps <= chosen.fps ? fastest : CameraMode.match(ultraWide, height: fastest.height, fps: chosen.fps)
    }

    func zoomRange(on lens: Lens, canChangeLens: Bool) -> ClosedRange<Double> {
        let reachesWide = lens != .main || (canChangeLens && !CameraMode.menu(from: ultraWide).isEmpty)
        return (reachesWide ? widest : 1)...Self.maxZoom
    }

    /// iOS counts from the widest picture of the camera in use.
    func factor(zoom: Double, on lens: Lens) -> Double { max(1, lens == .main ? zoom : zoom / widest) }

    /// The zooms with their own button.
    var presets: [Double] { CameraMode.menu(from: ultraWide).isEmpty ? [1] : [widest, 1] }

    /// Such as "0.5×" or "1×".
    static func label(_ zoom: Double) -> String {
        let tenths = Int((zoom * 10).rounded())
        return tenths % 10 == 0 ? "\(tenths / 10)×" : "\(tenths / 10).\(tenths % 10)×"
    }
}
