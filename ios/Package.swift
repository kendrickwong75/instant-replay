// swift-tools-version:5.9
// Only for testing the logic in Core without a phone: run `swift test`. The app itself is InstantReplay.xcodeproj.
import PackageDescription

let package = Package(
    name: "ReplayCore",
    targets: [
        .target(name: "ReplayCore", path: "Core"),
        .testTarget(name: "ReplayCoreTests", dependencies: ["ReplayCore"], path: "CoreTests"),
    ]
)
