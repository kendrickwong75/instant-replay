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
        let scale = app.descendants(matching: .any)["Camera zoom"].firstMatch
        func slide(_ marks: Double) {
            let c = scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            c.press(forDuration: 0.05, thenDragTo: c.withOffset(CGVector(dx: marks * 8 + (marks < 0 ? -4 : 4), dy: 0)))
        }
        func label(_ text: String) -> Bool { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch.waitForExistence(timeout: 8) }
        func zoom() -> String { scale.value as? String ?? "" }
        func notice(_ text: String) -> Bool { app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch.waitForExistence(timeout: 2) }
        func pick(_ now: String, _ next: String) { touch(now + "  ▾"); sleep(1); shot("m-\(next.prefix(9))"); b(next).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(2) }
        check(label("1080p · 240 fps") && zoom() == "1×", "main lens at 240: \(zoom())")
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        check(notice("Ultrawide has no 1080p · 240 fps.\nUsing 1080p · 120 fps."), "says what changed"); shot("20-notice"); check(!app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Ultrawide has'")).firstMatch.frame.intersects(scale.frame), "message is clear of the scale")
        check(label("1080p · 120 fps") && zoom() == "0.5×", "ultrawide at 120: \(zoom())")
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(2)
        check(label("1080p · 240 fps") && zoom() == "1×", "240 is restored"); check(!notice("Ultrawide has no"), "old message is gone")
        slide(-3); check(notice("Ultrawide has no"), "sliding says what changed"); let there = zoom()
        check(there == "0.7×" && label("1080p · 120 fps"), "slides 3 marks: \(there)"); shot("21-slide")
        slide(1); sleep(1); check(zoom() == "0.8×", "a short swipe is not a tap: \(zoom())")
        slide(-9); sleep(1); check(zoom() == "0.5×", "stops at 0.5: \(zoom())")
        slide(9); sleep(2); check(zoom() == "1×" && label("1080p · 240 fps"), "slides back to 1: \(zoom())")
        live.pinch(withScale: 2.5, velocity: 2); sleep(1); check(zoom() != "1×" && !zoom().hasPrefix("0"), "zooms in: \(zoom())")
        slide(-0.5); sleep(1); check(["1×", "0.9×"].contains(zoom()), "slides back from far: \(zoom())")
        if zoom() != "1×" { slide(5) }
        sleep(3)
        live.pinch(withScale: 0.2, velocity: -3); sleep(2)
        check(label("1080p · 240 fps") && zoom() == "1×", "pinch stops at 1×: \(zoom())")
        pick("1080p · 240 fps", "1080p · 120 fps"); check(label("1080p · 120 fps"), "120 is offered")
        live.pinch(withScale: 0.2, velocity: -3); sleep(2)
        check(label("1080p · 120 fps") && zoom() == "0.5×", "pinch reaches ultrawide if it has the mode: \(zoom())"); check(!notice("Ultrawide has no"), "without a message")
        pick("1080p · 120 fps", "4K · 120 fps (1× only)")
        check(label("4K · 120 fps") && zoom() == "1×", "a 1× only mode returns to the main lens: \(zoom())")
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(2); check(label("1080p · 120 fps"), "replaced by 1080p"); sleep(3)
        pick("1080p · 120 fps", "4K · 120 fps (1× only)"); check(label("4K · 120 fps") && zoom() == "1×", "picking it again also returns: \(zoom())")
        pick("4K · 120 fps", "1080p · 120 fps")
        b("Start recording").tap(); sleep(2)
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); check(notice("Stop recording to change the lens."), "explains while recording"); shot("24-rec")
        live.pinch(withScale: 0.3, velocity: -3); sleep(1); check(zoom() == "1×", "pinch out stays at 1: \(zoom())")
        live.pinch(withScale: 2, velocity: 2); sleep(1); check(zoom() != "1×" && b("Stop recording").exists, "zooms in while recording: \(zoom())")
        b("Stop recording").tap(); check(b("Delete last").waitForExistence(timeout: 15), "saved")
        pick("1080p · 120 fps", "1080p · 60 fps"); check(label("1080p · 60 fps"), "60 fps chosen")
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(1); check(zoom() == "1×", "a tap leads back to 1")
        b("Start recording").tap(); sleep(2)
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(2)
        check(zoom() == "0.5×" && b("Stop recording").exists, "60 fps changes the lens while recording: \(zoom())")
        b("Stop recording").tap(); check(b("Delete last").waitForExistence(timeout: 15), "saved again")
        pick("1080p · 60 fps", "1080p · 240 fps (1× only)"); XCUIDevice.shared.orientation = .landscapeLeft; sleep(2)
        scale.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); check(notice("Ultrawide has no"), "sideways message"); shot("25-sideways")
        let m = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Ultrawide has'")).firstMatch.frame, l = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '1080p'")).firstMatch.frame
        let d = scale.frame, r = b("Longer replay").frame
        check(!m.intersects(d) && !d.intersects(r) && !d.intersects(l), "scale is clear \(d) \(r)")
        check(!m.intersects(l), "message is clear of the label \(m) \(l)")
    }
}
