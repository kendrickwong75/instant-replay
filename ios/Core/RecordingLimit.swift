/// There is no fixed time limit. A recording can only run out of storage.
enum RecordingLimit {
    /// Shortest recording worth starting.
    static let minStartUs: Int64 = 10_000_000

    /// Space left free for iOS and for completing the file.
    private static let reserveBytes: Int64 = 300_000_000

    /// How much longer a recording can run. Zero if there is no room.
    static func remainingUs(freeBytes: Int64, bitRate: Int) -> Int64 {
        let room = max(0, freeBytes - reserveBytes)
        // Encoders can overshoot the requested rate, so plan for 10% more.
        return Int64(Double(room) / (Double(bitRate) / 8 * 1.1) * 1_000_000)
    }
}
