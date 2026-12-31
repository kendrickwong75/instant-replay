import XCTest

final class SimTests: XCTestCase {
    let app = XCUIApplication()
    func shot(_ name: String) { try? XCUIScreen.main.screenshot().image.jpegData(compressionQuality: 0.6)?.write(to: URL(fileURLWithPath: "/tmp/simshots/\(name).jpg")) }
    func say(_ text: String) { print("RES \(text)") }
    func b(_ name: String) -> XCUIElement { app.buttons[name].firstMatch }
    func check(_ ok: Bool, _ what: String) { say("\(ok ? "ok  " : "FAIL") \(what)"); if !ok { XCTFail(what) } }
    var seconds: Int { let t = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Replay ' AND label ENDSWITH ' s'")).firstMatch; return Int(t.label.split(separator: " ")[1]) ?? -1 }
    var lengthText: XCUIElement { app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Replay ' AND label ENDSWITH ' s'")).firstMatch }
    /// position, count
    var frame: (Int, Int) { let t = app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9]+/[0-9]+'")).firstMatch.label.split(separator: "/"); return (Int(t[0]) ?? -1, Int(t[1]) ?? -1) }
    var picture: XCUIElement { app.descendants(matching: .any)["Replay picture"].firstMatch }

    func touch(_ name: String) { let e = b(name); say("touch \(name) \(e.frame) hittable \(e.isHittable)"); e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }

    func testEverything() {
        continueAfterFailure = true
        app.launch()
        check(b("Start recording").waitForExistence(timeout: 20), "starts")
        sleep(2)
        shot("1-upright")
        b("Longer replay").press(forDuration: 1.5)
        let held = seconds
        check(held > 7, "hold + gives \(held) s")
        b("Shorter replay").tap(); check(seconds == held - 1, "one tap is one second")
        let mid = lengthText.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        mid.press(forDuration: 0.05, thenDragTo: mid.withOffset(CGVector(dx: -350, dy: 0)))
        check(seconds == 1, "swipe left gives \(seconds) s")
        mid.press(forDuration: 0.05, thenDragTo: mid.withOffset(CGVector(dx: 48, dy: 0)))
        let five = seconds
        check((4...8).contains(five), "swipe right gives \(five) s")

        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(2); shot("2-sideways")
        let size = app.frame.size
        say("screen \(size)")
        func recordAt() -> CGPoint { let f = b("Start recording").frame; return CGPoint(x: f.midX / size.width, y: f.midY / size.height) }
        for (x, y, name) in [(0.1, 0.8, "bottomLeft"), (0.15, 0.1, "topLeft"), (0.85, 0.15, "topRight"), (0.9, 0.9, "bottomRight")] {
            let from = b("Start recording").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)))
            sleep(1)
            let at = recordAt()
            check(abs(at.x - x) < 0.25 && abs(at.y - y) < 0.3, "corner \(name): \(at)"); shot("3-\(name)")
        }
        b("Start recording").tap()
        check(b("Stop recording").waitForExistence(timeout: 5), "records")
        sleep(11)
        b("Replay").tap()
        check(b("Close Replay").waitForExistence(timeout: 5) || b("Close replay").exists, "replay opens")
        check(!b("Latest").exists, "no Latest button")
        sleep(1); shot("4-split")
        let (p0, n0) = frame
        say("frames \(p0)/\(n0) at \(five) s")
        check(p0 == n0 && n0 > 60, "opens on the newest frame")
        b("Previous frame").tap(); sleep(1); check(frame.0 == p0 - 1, "step back \(frame.0)")
        b("Next frame").tap(); sleep(1); check(frame.0 == p0, "step forward")
        b("Previous frame").press(forDuration: 2); sleep(1); check(frame.0 < p0 - 4, "hold steps to \(frame.0)")
        app.sliders.firstMatch.adjust(toNormalizedSliderPosition: 0.5); sleep(1); say("slider \(frame)")
        picture.tap(); sleep(1); shot("5-large")
        check(!b("Replay speed").exists, "tap enlarges")
        check(picture.frame.height > size.height * 0.7, "large \(picture.frame)")
        let before = frame.0
        picture.pinch(withScale: 2.5, velocity: 2); sleep(1)
        check(b("Reset zoom").exists, "pinch zooms"); shot("6-zoom")
        check(abs(frame.0 - before) < 2, "pinch does not step: \(before) \(frame.0)")
        let s = picture.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.6))
        s.press(forDuration: 0.05, thenDragTo: s.withOffset(CGVector(dx: 160, dy: 0))); sleep(1)
        check(frame.0 > before + 10 && frame.0 < before + 24, "swipe steps \(before) -> \(frame.0)")
        check(b("Reset zoom").exists, "zoom stays")
        say("PHOTO position \(frame.0)")
        touch("Save from replay"); sleep(1); shot("7-menu")
        touch("Save this frame as a photo")
        let notice = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Saved' OR label BEGINSWITH 'Could not'")).firstMatch
        check(notice.waitForExistence(timeout: 10), "photo notice"); say("photo: \(notice.label)")
        sleep(5)
        check(!notice.exists, "notice goes away")
        touch("Save from replay"); sleep(1); touch("Save this replay as a video")
        check(notice.waitForExistence(timeout: 20), "video notice"); say("video: \(notice.label)"); shot("8-saved")
        touch("Reset zoom"); sleep(1); check(!b("Reset zoom").exists, "zoom resets")
        app.sliders.firstMatch.adjust(toNormalizedSliderPosition: 0.1); sleep(1)
        b("Play replay").tap(); check(b("Pause replay").exists, "plays"); b("Pause replay").tap()
        XCUIDevice.shared.orientation = .portrait; sleep(2); shot("9-large-upright")
        picture.tap(); sleep(1); check(b("Replay speed").exists, "tap goes back"); shot("10-split-upright")
        b("Pause recording").tap(); b("Close replay").tap(); sleep(1)
        b("Longer replay").press(forDuration: 1.5); let longer = seconds
        b("Replay").tap(); sleep(2)
        check(frame.1 > n0 + 60, "while paused: \(n0) frames at \(five) s, \(frame.1) at \(longer) s")
        b("Close replay").tap(); sleep(1); b("Stop recording").tap()
        check(b("Delete last").waitForExistence(timeout: 15), "recording saved"); shot("11-end")
        touch("1080p · 60 fps  ▾"); sleep(1); shot("12-menu")
        let details = b("Show technical details").exists ? b("Show technical details") : app.switches["Show technical details"].firstMatch
        details.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(1)
        check(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'measured'")).firstMatch.exists || app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Only'")).firstMatch.exists, "details shown"); shot("13-details")
    }

    func testLenses() {
        continueAfterFailure = true
        app.launchEnvironment["LENSES"] = "1"
        app.launch()
        check(b("Start recording").waitForExistence(timeout: 20), "starts"); sleep(2)
        let live = app.descendants(matching: .any)["Live picture"].firstMatch
        let wide = b("Ultrawide lens"), main = b("Main lens")
        func label(_ fps: Int) -> Bool { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "1080p · \(fps) fps")).firstMatch.exists }
        func zoom() -> String { (wide.value as? String ?? "") + (main.value as? String ?? "") }
        check(label(120) && zoom() == "1×", "main lens at 120: \(zoom())"); shot("20-main")
        touch("Ultrawide lens"); sleep(2)
        check(label(60) && zoom() == "0.5×", "ultrawide lens at 60: \(zoom())"); shot("21-wide")
        live.pinch(withScale: 4, velocity: 3); sleep(2)
        check(label(120) && zoom() != "1×" && main.isSelected, "pinch in returns to 120: \(zoom())"); shot("22-in")
        live.pinch(withScale: 0.1, velocity: -3); sleep(2)
        check(label(60) && wide.isSelected, "pinch out: \(zoom())"); shot("23-out")
        touch("Main lens"); sleep(2); check(label(120) && zoom() == "1×", "back to main")
        b("Start recording").tap(); sleep(2)
        check(!wide.isEnabled, "ultrawide is off while recording at 120"); shot("24-rec")
        live.pinch(withScale: 0.3, velocity: -3); sleep(1); check(zoom() == "1×", "pinch out stays at 1: \(zoom())")
        live.pinch(withScale: 2, velocity: 2); sleep(1); check(zoom() != "1×" && b("Stop recording").exists, "zooms in while recording: \(zoom())")
        b("Stop recording").tap(); check(b("Delete last").waitForExistence(timeout: 15), "saved")
        touch("1080p · 120 fps  ▾"); sleep(1); touch("1080p · 60 fps"); sleep(2)
        check(label(60), "60 fps chosen")
        b("Start recording").tap(); sleep(2)
        touch("Ultrawide lens"); sleep(2)
        check(zoom() == "0.5×" && b("Stop recording").exists, "60 fps changes the lens while recording: \(zoom())")
        XCUIDevice.shared.orientation = .landscapeLeft; sleep(2); shot("25-sideways")
        live.pinch(withScale: 1.5, velocity: 1); sleep(1); check(zoom() != "0.5×", "sideways pinch: \(zoom())")
        let a = wide.frame, c = b("Stop recording").frame, l = b("Shorter replay").frame
        check(!a.intersects(c) && !a.intersects(l), "nothing overlaps \(a) \(l) \(c)")
        b("Stop recording").tap(); check(b("Delete last").waitForExistence(timeout: 15), "saved again"); shot("26-end")
    }
}
