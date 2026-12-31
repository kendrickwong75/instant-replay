import XCTest
@testable import ReplayCore

final class CameraModeTests: XCTestCase {
    private func format(_ width: Int, _ height: Int, _ fps: Int, binned: Bool = false) -> FormatInfo {
        FormatInfo(width: width, height: height, maxFps: fps, isBinned: binned)
    }

    func testTypicalIPhone() {
        let formats = [
            format(1280, 720, 240), format(1920, 1080, 30), format(1920, 1080, 60),
            format(1920, 1080, 120, binned: true), format(1920, 1080, 240, binned: true),
            format(1920, 1440, 60), format(3840, 2160, 30), format(3840, 2160, 60), format(4032, 3024, 60),
        ]
        XCTAssertEqual(CameraMode.menu(from: formats), [
            CameraMode(width: 1920, height: 1080, fps: 240, formatIndex: 4),
            CameraMode(width: 1920, height: 1080, fps: 120, formatIndex: 3),
            CameraMode(width: 1920, height: 1080, fps: 60, formatIndex: 2),
            CameraMode(width: 3840, height: 2160, fps: 60, formatIndex: 7),
        ])
    }

    func testSharpFormatWinsATie() {
        let menu = CameraMode.menu(from: [format(1920, 1080, 60, binned: true), format(1920, 1080, 60)])
        XCTAssertEqual(menu.map(\.formatIndex), [1])
    }

    func test4KAbove60AlsoOffers60() {
        let menu = CameraMode.menu(from: [format(1920, 1080, 240), format(3840, 2160, 60), format(3840, 2160, 120)])
        XCTAssertEqual(menu.map(\.label), ["1080p · 240 fps", "1080p · 120 fps", "1080p · 60 fps", "4K · 120 fps", "4K · 60 fps"])
        XCTAssertEqual(menu.map(\.formatIndex), [0, 0, 0, 2, 1])
    }

    func testSlowCameraStillWorks() {
        XCTAssertEqual(CameraMode.menu(from: [format(1920, 1080, 30), format(3840, 2160, 30)]).map(\.label), ["1080p · 30 fps"])
        XCTAssertEqual(CameraMode.menu(from: []), [])
    }
}

final class LensTests: XCTestCase {
    private func format(_ height: Int, _ fps: Int) -> FormatInfo {
        FormatInfo(width: height * 16 / 9, height: height, maxFps: fps, isBinned: false)
    }

    /// The combined camera stops at 60 fps and the ultrawide lens at 120 fps.
    private var plan: LensPlan {
        LensPlan(main: [format(1080, 60), format(1080, 240), format(2160, 60)],
                 ultraWide: [format(1080, 60), format(1080, 120)], both: [format(1080, 60)])
    }
    private var fast: CameraMode { plan.menu[0] }

    func testSixtyFpsZoomsThroughAllLensesAlsoWhileRecording() {
        let chosen = plan.menu.first { $0.fps == 60 && $0.height == 1080 }!
        for zoom in [0.5, 0.9, 1, 4] { XCTAssertEqual(plan.source(for: chosen, zoom: zoom, current: .both).lens, .both) }
        XCTAssertEqual(plan.zoomRange(on: .both, canChangeLens: false), 0.5...8)
        XCTAssertEqual(plan.factor(zoom: 0.5, on: .both), 1)
        XCTAssertEqual(plan.factor(zoom: 1, on: .both), 2)
    }

    func testFastModeChangesTheLensAndUsesItsBestRate() {
        XCTAssertEqual(plan.source(for: fast, zoom: 1, current: nil), Source(lens: .main, mode: fast))
        let wide = plan.source(for: fast, zoom: 0.5, current: .main)
        XCTAssertEqual(wide.lens, .ultraWide)
        XCTAssertEqual(wide.mode.fps, 120)
        XCTAssertEqual(wide.mode.formatIndex, 1)
        XCTAssertEqual(plan.source(for: fast, zoom: 1, current: .ultraWide).mode.fps, 240)
    }

    /// The ultrawide lens of this phone has 4K, but not at 120 fps.
    func testIPhone17ProMax() {
        let phone = LensPlan(
            main: [format(1080, 60), format(1080, 240), format(2160, 60), format(2160, 120)],
            ultraWide: [format(1080, 60), format(1080, 240), format(2160, 60)], both: [format(1080, 60), format(2160, 60)])
        XCTAssertEqual(phone.menu.filter(phone.isMainLensOnly).map(\.label), ["4K · 120 fps"])
        let chosen = phone.menu.first { $0.label == "4K · 120 fps" }!
        let used = phone.source(for: chosen, zoom: 0.5, current: .main).mode
        XCTAssertEqual(LensPlan.notice(chosen: chosen, used: used), "Ultrawide has no 4K · 120 fps.\nUsing 1080p · 120 fps.")
        XCTAssertEqual(phone.source(for: chosen, zoom: 1, current: .ultraWide).mode, chosen)
        let same = phone.source(for: phone.menu[0], zoom: 0.5, current: .main)
        XCTAssertEqual(same.lens, .ultraWide)
        XCTAssertNil(LensPlan.notice(chosen: phone.menu[0], used: same.mode))
    }

    func testModesAreNotMarkedWithoutAnUltraWideLens() {
        let old = LensPlan(main: [format(1080, 240)])
        XCTAssertFalse(old.isMainLensOnly(old.menu[0]))
        XCTAssertTrue(plan.isMainLensOnly(fast))
    }

    func testSmallMovementsDoNotChangeTheLens() {
        XCTAssertEqual(plan.source(for: fast, zoom: 0.97, current: .main).lens, .main)
        XCTAssertEqual(plan.source(for: fast, zoom: 0.97, current: .ultraWide).lens, .ultraWide)
    }

    func testTheLensStaysTheSameWhileRecording() {
        XCTAssertEqual(plan.zoomRange(on: .main, canChangeLens: false), 1...8)
        XCTAssertEqual(plan.zoomRange(on: .ultraWide, canChangeLens: false), 0.5...8)
        XCTAssertEqual(plan.zoomRange(on: .main, canChangeLens: true), 0.5...8)
        XCTAssertEqual(plan.factor(zoom: 0.97, on: .main), 1)
    }

    func testUltraWideWithoutTheChosenSizeUses1080p() {
        let large = plan.menu.first { $0.height == 2160 }!
        let wide = plan.source(for: large, zoom: 0.5, current: .main).mode
        XCTAssertEqual([wide.height, wide.fps], [1080, 60])
    }

    func testPhonesWithoutUltraWideOnlyZoomIn() {
        let old = LensPlan(main: [format(1080, 240)])
        XCTAssertEqual(old.zoomRange(on: .main, canChangeLens: true), 1...8)
        XCTAssertEqual(old.scale, 10...10)
        XCTAssertEqual(old.zoom(atMark: 10), 1)
        XCTAssertEqual(old.source(for: old.menu[0], zoom: 0.5, current: .main).lens, .main)
    }

    func testZoomScaleHasAMarkForEachTenth() {
        XCTAssertEqual(plan.scale.map(plan.zoom(atMark:)), [0.5, 0.6, 0.7, 0.8, 0.9, 1])
        var uneven = plan
        uneven.widest = 0.48
        XCTAssertEqual(uneven.scale.map(uneven.zoom(atMark:)), [0.48, 0.6, 0.7, 0.8, 0.9, 1])
    }

    func testZoomLabels() {
        XCTAssertEqual([0.5, 0.96, 1, 1.26, 8].map(LensPlan.label), ["0.5×", "1×", "1×", "1.3×", "8×"])
    }
}

final class RecordingClockTests: XCTestCase {
    func testPauseIsRemovedAndResumesOnAKeyframe() {
        var clock = RecordingClock(fps: 100, maxUs: .max)
        XCTAssertNil(clock.accept(90_000, isKeyframe: false))
        XCTAssertTrue(clock.needsKeyframe)
        XCTAssertEqual(clock.accept(100_000, isKeyframe: true), 0)
        XCTAssertEqual(clock.accept(110_000, isKeyframe: false), 10_000)
        XCTAssertFalse(clock.isDecided(soundUs: 115_000))
        clock.pause()
        XCTAssertFalse(clock.needsKeyframe)
        XCTAssertNil(clock.accept(120_000, isKeyframe: true))
        clock.resume()
        XCTAssertNil(clock.accept(500_000, isKeyframe: false))
        XCTAssertEqual(clock.accept(510_000, isKeyframe: true), 20_000)
        XCTAssertEqual(clock.recordedUs, 30_000)
        // Sound that waited until after the pause.
        XCTAssertNil(clock.soundFileTime(90_000, durationUs: 5_000))
        XCTAssertEqual(clock.soundFileTime(105_000, durationUs: 5_000), 5_000)
        XCTAssertEqual(clock.soundFileTime(115_000, durationUs: 5_000), 15_000)
        XCTAssertNil(clock.soundFileTime(125_000, durationUs: 5_000))
        XCTAssertNil(clock.soundFileTime(505_000, durationUs: 5_000))
        XCTAssertEqual(clock.soundFileTime(512_000, durationUs: 5_000), 22_000)
    }

    func testStopsAtTheLimit() {
        var clock = RecordingClock(fps: 100, maxUs: 20_000)
        XCTAssertEqual(clock.accept(0, isKeyframe: true), 0)
        XCTAssertEqual(clock.accept(10_000, isKeyframe: false), 10_000)
        XCTAssertNil(clock.accept(20_000, isKeyframe: false))
        XCTAssertTrue(clock.limitReached)
        XCTAssertEqual(clock.recordedUs, 20_000)
    }

    func testSoundStaysInSyncThroughManyPauses() {
        var clock = RecordingClock(fps: 240, maxUs: .max)
        var video: [Int64: Int64] = [:]
        var sound: [(heard: Int64, saved: Int64)] = []
        var waiting: [Int64] = []
        var nextSound: Int64 = 3_000
        for i in 0..<Int64(24_000) {
            if i % 1400 == 600 { clock.pause() }
            if i % 1400 == 900 { clock.resume() }
            let now = i * 4_166
            if let saved = clock.accept(now, isKeyframe: i % 15 == 0) { video[now] = saved }
            while nextSound < now + 50_000 { waiting.append(nextSound); nextSound += 21_333 }
            while let first = waiting.first, clock.isDecided(soundUs: first) {
                waiting.removeFirst()
                if let saved = clock.soundFileTime(first, durationUs: 21_333) { sound.append((first, saved)) }
            }
        }
        XCTAssertGreaterThan(sound.count, 3_000)
        for (a, b) in zip(sound, sound.dropFirst()) {
            XCTAssertGreaterThanOrEqual(b.saved - a.saved, 20_333, "pieces must not overlap")
            XCTAssertLessThan(b.saved - a.saved, 3 * 21_333, "no long silence after a pause")
        }
        for piece in sound {
            let frame = piece.heard / 4_166 * 4_166
            XCTAssertEqual(piece.heard - frame, piece.saved - video[frame]!)
        }
    }

    func testStorageLimit() {
        XCTAssertEqual(RecordingLimit.remainingUs(freeBytes: 200_000_000, bitRate: 50_000_000), 0)
        let minutes = Double(RecordingLimit.remainingUs(freeBytes: 50_000_000_000, bitRate: 50_000_000)) / 60_000_000
        XCTAssertEqual(minutes, 120.5, accuracy: 0.5)
    }

    func testFpsMeter() {
        var meter = FpsMeter()
        XCTAssertEqual(meter.fps, 0)
        for i in 0..<Int64(1000) { meter.add(i * 1_000_000 / 240) }
        XCTAssertEqual(meter.fps, 240, accuracy: 0.5)
    }
}

final class ReplayTests: XCTestCase {
    /// 100 fps, a keyframe every 10 frames, 1 byte per frame.
    private func buffer(seconds: Int64, frames: Int, maxBytes: Int = .max) -> ReplayBuffer<Int> {
        var buffer = ReplayBuffer<Int>(maxBytes: maxBytes, lengthUs: seconds * 1_000_000)
        for i in 0..<frames { buffer.add(frame(i)) }
        return buffer
    }

    private func frame(_ i: Int) -> EncodedFrame<Int> {
        EncodedFrame(data: i, bytes: 1, timeUs: Int64(i) * 10_000, isKeyframe: i % 10 == 0)
    }

    func testShowsExactlyTheChosenLength() {
        let clip = buffer(seconds: 5, frames: 2_005).snapshot()!
        XCTAssertEqual(clip.visibleCount, 500)
        XCTAssertTrue(clip.frames[0].isKeyframe)
        XCTAssertEqual(clip.frames.last!.data, 2_004)
        XCTAssertLessThan(clip.frames.count, 515)
    }

    func testClipSurvivesNewFramesAndClear() {
        var buffer = buffer(seconds: 1, frames: 300)
        let clip = buffer.snapshot()!
        for i in 300..<900 { buffer.add(frame(i)) }
        buffer.clear()
        XCTAssertNil(buffer.snapshot())
        XCTAssertEqual(buffer.availableUs, 0)
        XCTAssertEqual(clip.frames.last!.data, 299)
    }

    func testLengthChangeAndMemoryLimit() {
        var changed = buffer(seconds: 5, frames: 1_000)
        changed.lengthUs = 2_000_000
        XCTAssertEqual(changed.snapshot()!.visibleCount, 200)
        XCTAssertLessThanOrEqual(buffer(seconds: 30, frames: 5_000, maxBytes: 400).snapshot()!.frames.count, 400)
    }

    func testLongerLengthWorksAtOnceAlsoWhilePaused() {
        var buffer = buffer(seconds: 5, frames: 600)
        let first = buffer.snapshot()!
        for i in 600..<1_600 { buffer.add(frame(i)) }
        buffer.lengthUs = 10_000_000 // paused: no more frames arrive
        XCTAssertEqual(buffer.snapshot()!.visibleCount, 1_000)
        XCTAssertEqual(first.visibleCount, 500)
    }

    func testNeverKeepsMoreThanTheLongestLength() {
        var buffer = buffer(seconds: 1, frames: 7_500)
        buffer.lengthUs = 60_000_000
        XCTAssertTrue((30_000_000...30_200_000).contains(buffer.availableUs))
    }

    func testSoundIsKeptAsLongAsItsVideo() {
        var buffer = ReplayBuffer<Int>(maxBytes: .max, lengthUs: 2_000_000)
        buffer.add(sound: SoundPiece(data: -1, timeUs: 0)) // before any video
        for i in 0..<5_000 {
            buffer.add(frame(i))
            if i % 2 == 0 { buffer.add(sound: SoundPiece(data: i, timeUs: Int64(i) * 10_000 + 1)) }
        }
        let clip = buffer.snapshot()!
        XCTAssertGreaterThanOrEqual(clip.sound[0].timeUs, clip.frames[0].timeUs)
        XCTAssertEqual(clip.sound.count, clip.frames.count / 2)
        buffer.clear()
        buffer.add(frame(0))
        XCTAssertTrue(buffer.snapshot()!.sound.isEmpty)
    }

    func testFramesBeforeTheFirstKeyframeAreIgnored() {
        var buffer = ReplayBuffer<Int>(maxBytes: .max, lengthUs: 1_000_000)
        buffer.add(frame(5))
        XCTAssertNil(buffer.snapshot())
    }

    func testStepsReachEveryFrameBothWaysAndDecodeLittle() throws {
        let clip = buffer(seconds: 1, frames: 205).snapshot()!
        var decodes = 0
        let stepper = FrameStepper<Int, String>(clip: clip, groupsToKeep: 2) { group in
            decodes += 1
            XCTAssertEqual(group[0] % 10, 0, "must start at a keyframe")
            return group.map { "picture \($0)" }
        }
        let all = Array(clip.firstVisible...clip.lastIndex)
        for index in all + all.reversed() {
            XCTAssertEqual(try stepper.image(at: index), "picture \(clip.frames[index].data)")
        }
        XCTAssertLessThanOrEqual(decodes, 2 * (all.count / 10 + 2))
        decodes = 0
        for _ in 0..<20 { // back and forth across a keyframe
            _ = try stepper.image(at: 19)
            _ = try stepper.image(at: 20)
        }
        XCTAssertLessThanOrEqual(decodes, 2)
    }

    func testBrokenFrameIsAnErrorNotACrash() {
        let clip = buffer(seconds: 1, frames: 30).snapshot()!
        let stepper = FrameStepper<Int, Int>(clip: clip, groupsToKeep: 1) { $0.map { $0 == 13 ? nil : $0 } }
        XCTAssertThrowsError(try stepper.image(at: 13))
        XCTAssertEqual(try stepper.image(at: 14), 14)
    }

    func testPlaybackPosition() {
        let clip = buffer(seconds: 1, frames: 100).snapshot()!
        XCTAssertEqual(clip.index(from: 10, afterUs: 0), 10)
        XCTAssertEqual(clip.index(from: 10, afterUs: 25_000), 12)
        XCTAssertEqual(clip.index(from: 10, afterUs: 99_000_000), 99)
        XCTAssertEqual(clip.timeFromEndUs(98), -10_000)
    }
}

final class ScreenTests: XCTestCase {
    func testLayoutUsesTheSpace() {
        let phone = SplitLayout.arrange(width: 390, height: 500, liveAspect: 9.0 / 16, replayAspect: 9.0 / 16)
        XCTAssertEqual(phone.live.y, phone.replay.y)
        XCTAssertGreaterThanOrEqual(phone.replay.x, phone.live.x + phone.live.width)
        let wideVideoOnTallScreen = SplitLayout.arrange(width: 390, height: 500, liveAspect: 16.0 / 9, replayAspect: 16.0 / 9)
        XCTAssertGreaterThanOrEqual(wideVideoOnTallScreen.replay.y, wideVideoOnTallScreen.live.y + wideVideoOnTallScreen.live.height)
        XCTAssertEqual(wideVideoOnTallScreen.live.width, 390, accuracy: 0.01)
    }

    func testEnlargedReplayHasASmallLiveCorner() {
        let split = SplitLayout.enlarge(width: 756, height: 330, liveAspect: 16.0 / 9, replayAspect: 16.0 / 9)
        XCTAssertEqual(split.replay.height, 330, accuracy: 0.01)
        XCTAssertEqual(split.live.width, 120, accuracy: 0.01)
        XCTAssertEqual(split.live.x + split.live.width, split.replay.x + split.replay.width - 4, accuracy: 0.01)
    }

    func testZoomKeepsThePointUnderTheFingers() {
        let zoom = Zoom().changed(by: 2, centerX: 0.2, centerY: -0.1, moveX: 0, moveY: 0)
        // The picture point that was at 0.2 is still there.
        XCTAssertEqual(0.2 * zoom.scale + zoom.x, 0.2, accuracy: 1e-9)
        XCTAssertEqual(-0.1 * zoom.scale + zoom.y, -0.1, accuracy: 1e-9)
        XCTAssertEqual(zoom.changed(by: 1, centerX: 0, centerY: 0, moveX: 9, moveY: -9), Zoom(scale: 2, x: 0.5, y: -0.5))
        XCTAssertEqual(zoom.changed(by: 0.1, centerX: 0.3, centerY: 0, moveX: 0, moveY: 0), Zoom())
        XCTAssertEqual(zoom.changed(by: 99, centerX: 0, centerY: 0, moveX: 0, moveY: 0).scale, 8)
    }

    func testDraggingStepsAndTurnsBackAtOnce() {
        var stepper = DragStepper(position: 5, in: 1...30)
        XCTAssertNil(stepper.drag(to: 7))
        XCTAssertEqual(stepper.drag(to: 17), 7)
        XCTAssertEqual(stepper.drag(to: -900), 1)
        XCTAssertNil(stepper.drag(to: -1_000))
        XCTAssertEqual(stepper.drag(to: -980), 3)
        XCTAssertEqual(stepper.drag(to: 900), 30)
    }

    func testControlsSnapToTheNearestCorner() {
        func nearest(_ x: Double, _ y: Double) -> Corner { .nearest(x: x, y: y, width: 750, height: 370, inset: 54) }
        XCTAssertEqual(nearest(500, 300), .bottomRight)
        XCTAssertEqual(nearest(100, 300), .bottomLeft)
        XCTAssertEqual(nearest(300, 20), .topLeft)
        XCTAssertEqual(nearest(900, -50), .topRight)
        for corner in Corner.allCases {
            let home = corner.home(width: 750, height: 370, inset: 54)
            XCTAssertEqual(nearest(home.x, home.y), corner)
        }
    }

    func testTimeText() {
        XCTAssertEqual(TimeText.clock(75_900_000), "1:15")
        XCTAssertEqual(TimeText.clock(3_605_000_000), "1:00:05")
        XCTAssertEqual(TimeText.offset(-3_217_000), "-3.217 s")
        XCTAssertEqual(TimeText.offset(0), "0.000 s")
        XCTAssertEqual(TimeText.offset(-8_333), "-0.008 s")
    }
}
