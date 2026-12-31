/// Position and size on screen, in points.
struct Pane: Equatable {
    var x: Double
    var y: Double
    var width: Double
    var height: Double

    /// The largest box with this shape (width / height), centered in this area.
    func fit(aspect: Double) -> Pane {
        let fittedWidth = min(width, height * aspect)
        let fittedHeight = fittedWidth / aspect
        return Pane(x: x + (width - fittedWidth) / 2, y: y + (height - fittedHeight) / 2,
                    width: fittedWidth, height: fittedHeight)
    }

    fileprivate var area: Double { width * height }
}

/// Places the live and replay videos so that both are as large as possible.
enum SplitLayout {
    private static let gap = 4.0

    static func arrange(width: Double, height: Double, liveAspect: Double, replayAspect: Double) -> (live: Pane, replay: Pane) {
        let halfWidth = (width - gap) / 2
        let sideBySide = (
            live: Pane(x: 0, y: 0, width: halfWidth, height: height).fit(aspect: liveAspect),
            replay: Pane(x: halfWidth + gap, y: 0, width: halfWidth, height: height).fit(aspect: replayAspect))
        let halfHeight = (height - gap) / 2
        let stacked = (
            live: Pane(x: 0, y: 0, width: width, height: halfHeight).fit(aspect: liveAspect),
            replay: Pane(x: 0, y: halfHeight + gap, width: width, height: halfHeight).fit(aspect: replayAspect))
        let sideArea = sideBySide.live.area + sideBySide.replay.area
        return sideArea >= stacked.live.area + stacked.replay.area ? sideBySide : stacked
    }

    /// The replay as large as possible, with a small live picture in its top right corner.
    static func enlarge(width: Double, height: Double, liveAspect: Double, replayAspect: Double) -> (live: Pane, replay: Pane) {
        let replay = Pane(x: 0, y: 0, width: width, height: height).fit(aspect: replayAspect)
        let longSide = min(120, max(replay.width, replay.height) / 4)
        var live = Pane(x: 0, y: 0, width: longSide, height: longSide).fit(aspect: liveAspect)
        live.x = replay.x + replay.width - live.width - gap
        live.y = replay.y + gap
        return (live, replay)
    }
}
