/// Frame rate over the most recent second of video.
struct FpsMeter {
    private var timesUs: [Int64] = []

    mutating func add(_ timeUs: Int64) {
        timesUs.append(timeUs)
        let old = timesUs.prefix { timeUs - $0 > 1_000_000 }.count
        timesUs.removeFirst(old)
    }

    var fps: Double {
        guard let first = timesUs.first, let last = timesUs.last, last > first else { return 0 }
        return Double(timesUs.count - 1) * 1_000_000 / Double(last - first)
    }
}
