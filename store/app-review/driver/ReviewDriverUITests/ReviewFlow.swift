import XCTest

/// Drives the SZ Dict installed on the device (whatever build is there, e.g. the TestFlight build that was
/// submitted) through the flow App Review asked to see, at a pace a person can follow on video.
///
/// `run.sh` starts it and reads the activity names it logs: "SAY: <text>" makes the Mac speak Mandarin,
/// "SHOW: sign" shows the sign photo on the Mac's screen for the camera, "HIDE: sign" closes it.
/// Every step is soft: an element that is not found is logged as "MISS:" and the flow goes on, so one
/// calibration run lists everything that needs fixing.
///
/// Environment (set as TEST_RUNNER_<NAME> when running xcodebuild): DUMP=1 attaches the element tree of
/// each screen; PACE scales every pause (default 1); RECORD_WAIT is how long to wait on the Home Screen
/// for the screen recording to start (default 25 s).
@MainActor
final class ReviewFlow: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "com.szdict.app")
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private let env = ProcessInfo.processInfo.environment
    private var misses: [String] = []

    private var dumping: Bool { env["DUMP"] == "1" }
    private var pace: Double { Double(env["PACE"] ?? "") ?? 1.0 }

    override func setUp() {
        continueAfterFailure = true
    }

    // MARK: - The flow

    func testReviewFlow() {
        launchFromHomeScreen()
        search()
        sentence()
        handwriting()
        camera()
        voice()
        reading()
        hsk()
        settings()
        finish()
    }

    /// Only the screens, quickly and with their element trees attached: run with DUMP=1 to calibrate.
    func testScreens() {
        app.terminate()
        app.activate()
        beat(3)
        for tab in ["Search", "OCR", "Voice", "Reading", "HSK"] {
            tapTab(tab)
            allowSystemAlert()
            beat(2)
            screen(tab)
        }
        tapTab("Search")
        typeSlowly("nh")
        beat(2)
        screen("Search results")
        report()
    }

    private func launchFromHomeScreen() {
        step("Launch") {
            app.terminate()
            XCUIDevice.shared.press(.home)
            beat(1)
            waitForScreenRecording()
            let icon = springboard.icons["SZ Dict"]
            if icon.waitForExistence(timeout: 3) && icon.isHittable {
                icon.tap()
            } else {
                miss("SZ Dict icon on the first Home Screen page")
                app.activate()
            }
            beat(3)
            screen("Search home")
        }
    }

    private func search() {
        step("Search: English, Pinyin initials, entry") {
            focusSearch()
            typeSlowly("hello")
            beat(2.5)
            clearSearch()
            typeSlowly("nh")
            beat(2.5)
            screen("Results for nh")
            if tap("你好", contains: false) {
                beat(2)
                screen("Entry 你好")
                tap("Play pronunciation")
                beat(2.5)
                swipeUp()
                beat(1.5)
                swipeDown()
                if tap("STROKES") {
                    beat(1)
                    tap("Play stroke order")
                    beat(4)
                }
                tap("DICT")
                beat(1)
                back()
            }
            clearSearch()
            typeSlowly("hot pot")
            beat(2)
            if tap("火锅", contains: true) {
                beat(2)
                tap("Play pronunciation")
                beat(2)
                swipeUp()
                beat(2)
                back()
            }
        }
    }

    private func sentence() {
        step("Sentence lookup") {
            clearSearch()
            typeSlowly("我想喝咖啡")
            beat(3)
            screen("Sentence")
            if tap("咖", contains: false) {
                beat(3)
                screen("Word choices")
                tap("Close word options")
                beat(1)
            }
            clearSearch()
        }
    }

    private func handwriting() {
        step("Handwriting") {
            guard tap("Switch to handwriting") else { return }
            beat(1.5)
            let pad = find("Handwriting area")
            if pad.waitForExistence(timeout: 4) {
                screen("Handwriting")
                // 人: a falling stroke to the left, then one to the right.
                stroke(on: pad, from: (0.52, 0.18), to: (0.24, 0.84))
                beat(0.4)
                stroke(on: pad, from: (0.50, 0.46), to: (0.80, 0.84))
                beat(2)
                tap("人", contains: false)
                beat(2.5)
            } else {
                miss("Handwriting area")
            }
            _ = tap("Close handwriting") || tap("Switch to keyboard")
            beat(1)
            clearSearch()
        }
    }

    private func camera() {
        step("Camera: recognise a sign") {
            tapTab("OCR")
            beat(1)
            allowSystemAlert()
            tap("Allow camera") // the app's own prompt, when the system one has already been answered
            allowSystemAlert()
            marker("SHOW: sign")
            beat(9) // time to point the iPhone at the sign on the Mac's screen
            screen("Camera")
            if tap("Take photo") {
                beat(4)
                screen("Recognised")
                marker("HIDE: sign")
                if tap("为什么", contains: true) || tap("什么", contains: true) {
                    beat(3.5)
                    swipeUp()
                    beat(1.5)
                    back()
                }
                beat(1.5)
                tap("Retake")
            } else {
                marker("HIDE: sign")
            }
            beat(1)
        }
    }

    private func voice() {
        step("Voice: live transcription") {
            tapTab("Voice")
            beat(1)
            allowSystemAlert()
            if find("Download model").waitForExistence(timeout: 2) {
                tap("Download model")
                miss("voice model was not downloaded yet: run calibrate first")
                _ = find("Start listening").waitForExistence(timeout: 120)
            }
            if !find("Stop listening").waitForExistence(timeout: 2) {
                tap("Start listening")
                allowSystemAlert()
            }
            beat(2)
            marker("SAY: 你好！我想去深圳吃火锅。今天天气很好，我们一起去吧。")
            beat(11)
            screen("Transcript")
            tap("Stop listening")
            beat(1.5)
            if tap("深圳", contains: true) || tap("火锅", contains: true) {
                beat(3)
                back()
                tap("Close word options")
            }
            beat(1.5)
        }
    }

    private func reading() {
        step("Reading") {
            tapTab("Reading")
            beat(1)
            let field = find("Paste or type a Chinese passage…")
            if field.waitForExistence(timeout: 3) {
                field.tap()
                typeSlowly("学中文很有意思。", perCharacter: 0.18)
                beat(2)
                hideKeyboard()
                beat(1)
                screen("Reading")
                if tap("意思", contains: false) || tap("意", contains: false) {
                    beat(3)
                    tap("Close word options")
                }
                tap("Clear")
            } else {
                miss("Reading field")
            }
            beat(1)
        }
    }

    private func hsk() {
        step("HSK") {
            tapTab("HSK")
            beat(2)
            screen("HSK")
            swipeUp()
            beat(1.5)
            if tap("爱", contains: false) {
                beat(3)
                back()
            }
            beat(1)
        }
    }

    private func settings() {
        step("Settings: Cantonese, attribution, privacy") {
            tapTab("Search")
            clearSearch()
            hideKeyboard()
            beat(1)
            guard scrollTo("App Settings") else { return }
            tap("App Settings")
            beat(2)
            screen("Settings")
            tap("粵語 Cantonese", contains: true)
            beat(2)
            back()
            focusSearch()
            typeSlowly("多謝")
            beat(2)
            if tap("多謝", contains: false) {
                beat(2)
                tap("Play pronunciation")
                beat(2.5)
                back()
            }
            clearSearch()
            hideKeyboard()
            if scrollTo("App Settings") {
                tap("App Settings")
                beat(1.5)
                tap("中文 Mandarin", contains: true)
                beat(1.5)
                if scrollTo("About & Attribution") {
                    tap("About & Attribution")
                    beat(2)
                    swipeUp()
                    beat(2)
                    back()
                }
                if scrollTo("Privacy policy") {
                    tap("Privacy policy")
                    beat(3)
                    back()
                }
                back()
            }
        }
    }

    private func finish() {
        step("End") {
            tapTab("Search")
            swipeDown()
            beat(3)
            marker("DONE: stop the screen recording")
        }
        report()
    }

    // MARK: - Helpers

    private func beat(_ seconds: Double = 1.2) {
        Thread.sleep(forTimeInterval: seconds * pace)
    }

    private func step(_ name: String, _ body: () -> Void) {
        XCTContext.runActivity(named: "STEP: \(name)") { _ in body() }
    }

    /// An activity whose name run.sh reacts to.
    private func marker(_ text: String) {
        XCTContext.runActivity(named: text) { _ in }
        print(text)
    }

    private func miss(_ what: String) {
        misses.append(what)
        XCTContext.runActivity(named: "MISS: \(what)") { _ in }
    }

    private func report() {
        let line = misses.isEmpty ? "MISSES: none" : "MISSES: " + misses.joined(separator: " | ")
        XCTContext.runActivity(named: line) { _ in }
        print(line)
    }

    private func screen(_ name: String) {
        guard dumping else { return }
        let tree = app.debugDescription
        let attachment = XCTAttachment(string: tree)
        attachment.name = "tree-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = "screen-\(name)"
        shot.lifetime = .keepAlways
        add(shot)
    }

    /// The first element whose label or identifier is (or contains) [text], preferring controls and text
    /// over the containers that repeat their children's labels.
    private func find(_ text: String, contains: Bool = false) -> XCUIElement {
        let predicate = contains
            ? NSPredicate(format: "label CONTAINS %@ OR identifier == %@", text, text)
            : NSPredicate(format: "label == %@ OR identifier == %@ OR placeholderValue == %@", text, text, text)
        let kinds: [XCUIElement.ElementType] = [.button, .tab, .textField, .textView, .staticText, .link, .cell, .image]
        for kind in kinds {
            let match = app.descendants(matching: kind).matching(predicate).firstMatch
            if match.exists { return match }
        }
        return app.descendants(matching: .any).matching(predicate).firstMatch
    }

    @discardableResult
    private func tap(_ text: String, contains: Bool = false, timeout: Double = 4) -> Bool {
        var element = find(text, contains: contains)
        if !element.exists {
            // Wait for it, then look again in kind order.
            _ = app.descendants(matching: .any)
                .matching(contains ? NSPredicate(format: "label CONTAINS %@", text) : NSPredicate(format: "label == %@", text))
                .firstMatch.waitForExistence(timeout: timeout)
            element = find(text, contains: contains)
        }
        guard element.exists else {
            miss("tap \(text)")
            return false
        }
        if element.isHittable {
            element.tap()
        } else {
            element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        return true
    }

    private func tapTab(_ name: String) {
        let tab = app.tabBars.buttons[name]
        if tab.exists { tab.tap(); return }
        tap(name)
    }

    private func back() {
        let back = find("Back")
        if back.exists && back.isHittable { back.tap(); return }
        // Edge swipe, as a person would.
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)))
    }

    private var searchField: XCUIElement {
        let byPlaceholder = find("English · Pinyin · 汉字")
        return byPlaceholder.exists ? byPlaceholder : app.textFields.firstMatch
    }

    private func focusSearch() {
        let field = searchField
        if field.waitForExistence(timeout: 4) { field.tap() } else { miss("search field") }
        beat(0.6)
    }

    private func clearSearch() {
        let clear = find("Clear search")
        if clear.exists && clear.isHittable { clear.tap(); beat(0.6) }
        focusSearch()
    }

    private func typeSlowly(_ text: String, perCharacter: Double = 0.22) {
        for character in text {
            app.typeText(String(character))
            Thread.sleep(forTimeInterval: perCharacter * pace)
        }
    }

    private func hideKeyboard() {
        guard app.keyboards.firstMatch.exists else { return }
        let done = app.keyboards.buttons.matching(NSPredicate(format: "label IN %@", ["Done", "done", "Return", "return", "Search", "search"])).firstMatch
        if done.exists { done.tap() } else { app.swipeDown(velocity: .fast) }
        beat(0.5)
    }

    private func swipeUp() { app.swipeUp(velocity: .slow) }
    private func swipeDown() { app.swipeDown(velocity: .slow) }

    private func scrollTo(_ text: String, attempts: Int = 8) -> Bool {
        for _ in 0..<attempts {
            let element = find(text)
            if element.exists && element.isHittable { return true }
            app.swipeUp(velocity: .default)
            beat(0.4)
        }
        miss("scroll to \(text)")
        return false
    }

    private func stroke(on element: XCUIElement, from: (Double, Double), to: (Double, Double)) {
        let start = element.coordinate(withNormalizedOffset: CGVector(dx: from.0, dy: from.1))
        let end = element.coordinate(withNormalizedOffset: CGVector(dx: to.0, dy: to.1))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: 600, thenHoldForDuration: 0.05)
    }

    /// Taps the allowing button of a system alert (camera, microphone, paste), pausing so it reads on video.
    private func allowSystemAlert() {
        let alert = springboard.alerts.firstMatch
        guard alert.waitForExistence(timeout: 2.5) else { return }
        beat(1.5)
        for label in ["Allow", "OK", "Allow Paste", "Allow While Using App"] {
            let button = alert.buttons[label]
            if button.exists { button.tap(); beat(1); return }
        }
        miss("alert without an Allow button: \(alert.label)")
    }

    /// Waits on the Home Screen until the status bar shows a screen recording, or RECORD_WAIT seconds.
    private func waitForScreenRecording() {
        let limit = Double(env["RECORD_WAIT"] ?? "") ?? 25
        marker("READY: start the screen recording now (Control Center → Screen Recording)")
        let recording = springboard.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS[c] 'recording'")).firstMatch
        let deadline = Date().addingTimeInterval(limit)
        while Date() < deadline {
            if recording.exists { break }
            Thread.sleep(forTimeInterval: 0.5)
        }
        beat(2.5) // past the recording's countdown, on a calm Home Screen
    }
}
