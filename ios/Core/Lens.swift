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

    /// The same mode if possible. Otherwise the frame rate matters most, because the app is made
    /// for looking at fast movements. Then the size.
    private func ultraWideMode(for chosen: CameraMode) -> CameraMode? {
        let usable = ultraWide.filter {
            $0.width * 9 == $0.height * 16 && $0.height <= chosen.height
                && ($0.height == 1080 || ($0.height > 1080 && $0.maxFps >= 60))
        }
        guard let fastest = usable.map(\.maxFps).max() else { return nil }
        let fps = min(fastest, chosen.fps)
        let height = usable.filter { $0.maxFps >= fps }.map(\.height).max()!
        return CameraMode.match(ultraWide, height: height, fps: fps)
    }

    private var hasUltraWide: Bool { !CameraMode.menu(from: ultraWide).isEmpty }

    /// True if this phone has an ultrawide lens, but not for this mode.
    func isMainLensOnly(_ mode: CameraMode) -> Bool {
        hasUltraWide && CameraMode.match(both, height: mode.height, fps: mode.fps) == nil
            && ultraWideMode(for: mode)?.looksLike(mode) != true
    }

    /// Tells the user what changed. Nil if nothing did.
    static func notice(chosen: CameraMode, used: CameraMode) -> String? {
        used.looksLike(chosen) ? nil : "Ultrawide has no \(chosen.label).\nUsing \(used.label)."
    }

    func zoomRange(on lens: Lens, canChangeLens: Bool) -> ClosedRange<Double> {
        let reachesWide = lens != .main || (canChangeLens && hasUltraWide)
        return (reachesWide ? widest : 1)...Self.maxZoom
    }

    /// iOS counts from the widest picture of the camera in use.
    func factor(zoom: Double, on lens: Lens) -> Double { max(1, lens == .main ? zoom : zoom / widest) }

    /// Marks of the zoom scale, in tenths: 5 is 0.5×. Only one if there is no ultrawide lens.
    var scale: ClosedRange<Int> { (hasUltraWide ? min(Int((widest * 10).rounded()), 10) : 10)...10 }

    /// The first mark is the full picture of the ultrawide lens, which is not always exactly 0.5.
    func zoom(atMark mark: Int) -> Double { mark <= scale.lowerBound && mark < 10 ? widest : Double(mark) / 10 }

    /// Such as "0.5×" or "1×".
    static func label(_ zoom: Double) -> String {
        let tenths = Int((zoom * 10).rounded())
        return tenths % 10 == 0 ? "\(tenths / 10)×" : "\(tenths / 10).\(tenths % 10)×"
    }
}
