/// How far the replay picture is enlarged and moved. Positions are fractions of the picture's size
/// on screen, measured from its center, so a zoom stays correct when the pane changes size.
struct Zoom: Equatable {
    private static let maxScale = 8.0

    var scale = 1.0
    var x = 0.0
    var y = 0.0

    var isActive: Bool { scale > 1.01 }

    /// Enlarges around the point between the fingers, then moves along with them.
    func changed(by factor: Double, centerX: Double, centerY: Double, moveX: Double, moveY: Double) -> Zoom {
        let newScale = min(max(scale * factor, 1), Self.maxScale)
        let real = newScale / scale
        let limit = (newScale - 1) / 2 // the picture must always fill its pane
        func inside(_ value: Double) -> Double { min(max(value, -limit), limit) }
        return Zoom(
            scale: newScale,
            x: inside(centerX - (centerX - x) * real + moveX),
            y: inside(centerY - (centerY - y) * real + moveY))
    }
}

/// Turns a sideways drag into steps. Stops at both ends, and turning back works at once.
struct DragStepper {
    private let pointsPerStep: Double
    private(set) var position: Int
    private let range: ClosedRange<Int>
    private var used = 0.0

    init(position: Int, in range: ClosedRange<Int>, pointsPerStep: Double = 8) {
        self.pointsPerStep = pointsPerStep
        self.position = position
        self.range = range
    }

    /// `total` is the distance since the drag began. Returns the new position, or nil if it did not change.
    mutating func drag(to total: Double) -> Int? {
        let steps = Int((total - used) / pointsPerStep)
        used += Double(steps) * pointsPerStep
        let target = min(max(position + steps, range.lowerBound), range.upperBound)
        guard target != position else { return nil }
        position = target
        return target
    }
}

/// Where the record button can be when the phone is held sideways.
enum Corner: String, CaseIterable {
    case bottomRight = "bottom right"
    case bottomLeft = "bottom left"
    case topLeft = "top left"
    /// The menu is normally here, so it moves to the bottom right.
    case topRight = "top right"

    var isLeft: Bool { self == .bottomLeft || self == .topLeft }
    var isTop: Bool { self == .topLeft || self == .topRight }

    /// Center of the record button, when its center stays `inset` away from both edges.
    func home(width: Double, height: Double, inset: Double) -> (x: Double, y: Double) {
        (isLeft ? inset : width - inset, isTop ? inset : height - inset)
    }

    static func nearest(x: Double, y: Double, width: Double, height: Double, inset: Double) -> Corner {
        func distance(_ corner: Corner) -> Double {
            let home = corner.home(width: width, height: height, inset: inset)
            return (home.x - x) * (home.x - x) + (home.y - y) * (home.y - y)
        }
        return allCases.min { distance($0) < distance($1) }!
    }
}
