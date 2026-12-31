enum TimeText {
    /// 75 s is "1:15". An hour or more is "1:00:05".
    static func clock(_ us: Int64) -> String {
        let seconds = us / 1_000_000
        let hours = seconds / 3600
        let minutes = seconds / 60 % 60
        return (hours > 0 ? "\(hours):\(padded(minutes, 2))" : "\(minutes)") + ":\(padded(seconds % 60, 2))"
    }

    /// Time before the newest frame, such as "-3.217 s".
    static func offset(_ us: Int64) -> String {
        let ms = (abs(us) + 500) / 1000
        return "\(ms == 0 ? "" : "-")\(ms / 1000).\(padded(ms % 1000, 3)) s"
    }

    private static func padded(_ value: Int64, _ digits: Int) -> String {
        let text = String(value)
        return String(repeating: "0", count: max(0, digits - text.count)) + text
    }
}
