import XCTest

/// Takes the raw captures of the store images (store/graphics/captures/) from the Debug app in the iOS
/// Simulator. ios.sh prepares the simulator, runs this and reads the PNGs it writes.
///
/// Every screen opens by link with its settings passed as launch arguments, so a shot is one relaunch
/// and at most a few taps. No fixed waits: a shot is taken once the screen has stopped changing.
///
/// Environment (TEST_RUNNER_<NAME> for xcodebuild): OUT, the folder for the PNGs; SHOTS, the comma
/// separated shots to take (default all of the language's set); LOCALE, en-US, zh-Hans or zh-Hant: the app's
/// language and script, and which set of shots; LANDSCAPE=1 expects the device sideways; TREES=1 also writes
/// each screen's element tree next to its PNG.
@MainActor
final class StoreShots: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "com.szdict.app")
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private let env = ProcessInfo.processInfo.environment
    private var out: URL { URL(fileURLWithPath: env["OUT"] ?? NSTemporaryDirectory()) }
    /// The display to photograph. On an open iPhone Duo it is the second one: the outer one stays the main one.
    private var screen: XCUIScreen {
        let all = XCUIScreen.screens
        return all[min(Int(env["SCREEN"] ?? "0") ?? 0, all.count - 1)]
    }
    private var landscape: Bool { env["LANDSCAPE"] == "1" }
    private var locale: String { env["LOCALE"] ?? "en-US" }
    private var chinese: Bool { locale != "en-US" }
    private var traditional: Bool { locale == "zh-Hant" }

    /// The app's accessible names the script looks for, in its three languages.
    private func t(_ label: String) -> String {
        let names: [String: (String, String)] = [
            "Word of the Day": ("每日一词", "每日一詞"), "Captured photo": ("已拍摄的照片", "已拍攝的相片"),
            "Choose image": ("选择图片", "選擇圖片"), "Choose another image": ("选择其他图片", "選擇其他圖片"),
            "Choose from gallery": ("从相册选择", "從相簿選擇"), "Select an entry": ("选择词条", "選擇詞條"),
            "Open ": ("打开", "開啟"), "more words within": ("其中还有", "其中還有"),
        ]
        guard chinese, let name = names[label] else { return label }
        return traditional ? name.1 : name.0
    }

    override func setUp() {
        continueAfterFailure = true
        if !landscape { XCUIDevice.shared.orientation = .portrait }   // the folded iPhone Duo ignores this
        // A question left over from an earlier run would be in every shot.
        let leftover = springboard.alerts.buttons.matching(NSPredicate(format: "label IN {'Cancel', '取消'}")).firstMatch
        if leftover.exists { leftover.tap() }
    }

    // MARK: - Screens of the app

    func testShots() {
        // The Chinese images are for people learning English and have shots of their own.
        let all: [(String, () -> Void)] = chinese ? [
            ("say", say), ("say-b", { self.openEntry("reliable", page: "/en/word/reliable") }), ("voice", voiceEnglish),
            ("pronounce", { self.openEntry("comfortable", page: "/en/word/comfortable") }), ("ocr", ocr), ("reading", reading),
            ("phrases", { self.openEntry("attention", page: "/en/word/attention") }), ("home", home),
        ] : [
            ("hero", hero), ("hero-b", heroCantonese), ("ocr", ocr), ("voice", voice), ("search", search),
            ("english", english), ("sentence", sentence), ("entry", entry), ("strokes", strokes), ("hsk", hsk), ("grammar", grammar),
        ]
        let wanted = env["SHOTS"].map { Set($0.split(separator: ",").map(String.init)) }
        for (name, take) in all where wanted?.contains(name) ?? true {
            XCTContext.runActivity(named: "SHOT: \(name)") { _ in
                take()
                save(name)
            }
        }
    }

    private func hero() {
        open("/zh")
        wait("Word of the Day")
        openBeside("火锅")
    }

    private func home() {
        open("/zh")
        wait(t("Word of the Day"))
        openBeside(traditional ? "火鍋" : "火锅")
    }

    private func say() {
        let word = traditional ? "靠譜" : "靠谱"
        open("/zh/search?q=" + word)
        settle(quiet: 1, limit: 20)
        openBeside(word)
    }

    /// DemoSpeech's lines of a meeting, with the word asked about.
    private func voiceEnglish() {
        open("/voice", dark: true, transcript: true)
        allowSystemAlert()
        settle(quiet: 1.5, limit: 15)
        tapWord("deadline")
        settle()
        openBeside("deadline")
    }

    private func reading() {
        open("/reading", dark: true)
        settle()
        let field = app.textViews.firstMatch
        guard field.waitForExistence(timeout: 6) else { return XCTFail("MISS: the field of Reading") }
        field.tap()
        settle()
        field.typeText("Hi, please find the invoice attached. Payment is due within 30 days. Let me know if you have any questions.")
        settle(quiet: 1, limit: 15)
        if landscape {   // the keyboard covers half of the folded Duo, and the words with it
            let beside = app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: 0.4))
            beside.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: 0.02)),
                         withVelocity: .slow, thenHoldForDuration: 0.3)
            settle()
        }
        tapWord("invoice")
        settle()
        openBeside("invoice")
    }

    private func heroCantonese() {
        open("/yue-hant/word/多謝/do1-ze6", dark: true, cantonese: true)
        wait("EXAMPLES", "Examples")
    }

    private func ocr() {
        open("/ocr")
        for label in ["Choose image", "Choose another image", "Choose from gallery"] where tap(t(label), timeout: 3) { break }
        // The system photo picker runs in its own process but shows up in the app's tree.
        let photos = app.images.matching(identifier: "PXGGridLayout-Info")
        if photos.firstMatch.waitForExistence(timeout: 10) {
            // The newest comes first: the one ios.sh has just added.
            photos.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        } else {
            XCTFail("MISS: a photo in the picker")
        }
        wait(t("Captured photo"), timeout: 20)
        settle(quiet: 1.5, limit: 30)   // recognition
        if landscape { return }   // the word list would leave the photo a strip
        // 步 in the sign's title 为什么要修手作步道?, or "beetroot" on the menu, at these shares of
        // ocr-sign-close.jpg and ocr-menu-close.jpg, which are shown whole in the middle of their frame.
        let spot = chinese ? (0.337, 0.515) : (0.411, 0.358)
        let frame = element(t("Captured photo"))
        guard frame.exists else { return XCTFail("MISS: the captured photo") }
        let scale = min(frame.frame.width / 2200, frame.frame.height / 2800)
        frame.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .withOffset(CGVector(dx: (spot.0 - 0.5) * 2200 * scale, dy: (spot.1 - 0.5) * 2800 * scale)).tap()
        settle()
    }

    private func voice() {
        open("/voice", dark: true, transcript: true)
        allowSystemAlert()
        settle(quiet: 1.5, limit: 15)
        tapWord("深圳", occurrence: 1)   // 一九八零年深圳经济特区
        settle()
        openBeside("深圳")
    }

    private func search() {
        open("/zh/search?q=nh")
        settle()
        openBeside("你好")
    }

    private func sentence() {
        open("/zh/search?q=我想去深圳湾公园看日落", dark: true)
        settle()
        tapWord("深圳")
        settle()
        openBeside("深圳")
    }

    private func entry() {
        openEntry("深圳市", page: "/zh-hans/word/深圳市/shen1-zhen4-shi4")
        wait("DICT")
    }

    private func english() {
        let word = env["WORD"] ?? "book"
        openEntry(word, page: "/en/word/" + word)
    }

    /// A word's page: beside its search where there is room for both, and alone on a narrow screen.
    private func openEntry(_ word: String, page: String, dark: Bool = false) {
        open("/zh/search?q=" + word, dark: dark)
        settle(quiet: 1, limit: 20)   // the first page waits for the words to load
        if app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", t("Select an entry"))).firstMatch.exists {
            // The first card of the list, below the search box: "深圳市, Shēn zhèn Shì, …" or "Open book, book, …".
            let cards = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", word + ",", t("Open ") + word + ","))
                .allElementsBoundByIndex
            guard let card = cards.first(where: { $0.frame.maxX < app.frame.width * 0.6 && $0.frame.width > 200 }) else {
                dump(app, "missed-app")
                return missed("\(word) in the results")
            }
            card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
            settle(quiet: 1, limit: 20)
            // A single result leaves the list empty below it: the words within it fill that.
            let more = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", t("more words within"))).firstMatch
            if more.exists, more.frame.maxY < app.frame.height / 3, more.frame.maxX < app.frame.width * 0.6 {
                more.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            }
        } else {
            open(page, dark: dark)
        }
        settle(quiet: 1, limit: 20)
    }

    private func strokes() {
        openEntry("深圳市", page: "/zh-hans/word/深圳市/shen1-zhen4-shi4", dark: true)
        tap("STROKES")
        settle()
        let button = app.buttons["Practice"].firstMatch, watch = app.buttons["Watch"].firstMatch   // 深's; a tall screen shows 圳's as well
        // Below the edge of a low screen, where the app does not list it until it is scrolled into view.
        for _ in 0..<10 where !button.exists || button.frame.maxY > app.frame.maxY - 8 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.8))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.7)),
                       withVelocity: .slow, thenHoldForDuration: 0.3)   // small steps, so the pad stays in view
            settle(quiet: 0.5)
        }
        for _ in 0..<3 where !watch.exists {   // a tap right after a scroll can be lost
            settle(quiet: 1.5)
            if button.waitForExistence(timeout: 6) { button.tap() }
            _ = watch.waitForExistence(timeout: 4)
        }
        guard watch.exists else { return XCTFail("MISS: practice did not start") }
        let pad = element("Stroke order of 深")
        guard pad.waitForExistence(timeout: 5) else { return XCTFail("MISS: the practice pad") }
        for (from, to) in [((0.17, 0.17), (0.27, 0.26)), ((0.12, 0.40), (0.22, 0.49)), ((0.13, 0.85), (0.29, 0.58))] {
            pad.coordinate(withNormalizedOffset: CGVector(dx: from.0, dy: from.1))
                .press(forDuration: 0.02, thenDragTo: pad.coordinate(withNormalizedOffset: CGVector(dx: to.0, dy: to.1)))
            settle(quiet: 0.6)
        }
    }

    private func hsk() {
        open("/zh/hsk/1")
        settle()
        openBeside("爱")
    }

    /// On a wide screen the list has the entry beside it: shows [word] there instead of an empty half.
    private func openBeside(_ word: String) {
        guard app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", t("Select an entry"))).firstMatch.exists else { return }
        // The word choices lie over the empty half; what they list goes before the same word in the text.
        let rows = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", word + ", ", t("Open ") + word + ","))
            .allElementsBoundByIndex
        guard let row = rows.first(where: { $0.frame.minX > app.frame.width / 2 }) ?? rows.first else { return missed("\(word) in the list") }
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
        settle(quiet: 1)
    }

    private func grammar() {
        open(env["LESSON"] ?? "/zh/grammar/expressing-completion-with-le-wdoamd", dark: true)
        settle(quiet: 1)
    }

    // MARK: - Widgets

    /// Puts the Home Screen widgets on the page after the system's apps, once a simulator: the later runs only
    /// take the picture. WIDGETS lists their places in the app's gallery, 0 being the first; each new one goes
    /// to the top of the page.
    func testPlaceWidgets() {
        // The widgets have their words and colours from the app once it has been opened.
        open("/zh", toneColors: true)
        wait(t("Word of the Day"))
        let wide = springboard.frame.width > 700
        for place in (env["WIDGETS"] ?? (wide ? "2,6,0,1" : "6,0,1")).split(separator: ",").compactMap({ Int($0) }) {
            secondPage()
            // An empty spot low on the page, clear of the dock.
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.76)).press(forDuration: 1.6)
            tapSystem("Edit")
            tapSystem("Add Widget")
            let search = springboard.searchFields.firstMatch
            guard search.waitForExistence(timeout: 6) else { return missed("widget gallery") }
            search.tap()
            search.typeText("SZ")
            settle(quiet: 0.6)
            // The first result, just below the search field. By name the app's icon behind the gallery matches too.
            search.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5)).withOffset(CGVector(dx: 0, dy: 78)).tap()
            settle(quiet: 0.6)
            // Until the page control says so. Swipes work on an iPhone only; a tap beside the dots goes one page on.
            let pages = springboard.pageIndicators.matching(NSPredicate(format: "value CONTAINS ' of 7'")).firstMatch
            for attempt in 0..<(place * 2 + 4) {
                let value = pages.exists ? (pages.value as? String ?? "") : ""
                guard let at = value.split(separator: " ").compactMap({ Int($0) }).first, at != place + 1 else { break }
                let forward = at < place + 1
                if wide, attempt % 3 != 2 {
                    pages.coordinate(withNormalizedOffset: CGVector(dx: forward ? 0.58 : 0.42, dy: 0.5)).tap()
                } else {
                    let left = wide ? 0.27 : 0.2, right = wide ? 0.96 : 0.8   // the left quarter is an iPad's list of apps
                    springboard.coordinate(withNormalizedOffset: CGVector(dx: forward ? right : left, dy: 0.5))
                        .press(forDuration: wide ? 0.1 : 0.02, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: forward ? left : right, dy: 0.5)))
                }
                settle(quiet: 0.6)
            }
            if pages.exists, let value = pages.value as? String, !value.lowercased().contains("page \(place + 1) of") {
                return missed("widget \(place) in the gallery, at \(value)")
            }
            dump(springboard, "gallery-\(place)")
            picture("gallery-\(place)")
            let add = springboard.buttons.matching(NSPredicate(format: "label CONTAINS 'Add Widget'")).firstMatch
            guard add.waitForExistence(timeout: 4) else { return missed("Add Widget") }
            add.tap()
            settle()
            tapSystem("Done")
        }
        picture("placed")
    }

    /// Takes the other apps' icons off the page with the widgets and out of the dock. The apps stay installed.
    func testClearPage() {
        secondPage()
        dump(springboard, "page")
        guard springboard.icons.matching(NSPredicate(format: "label BEGINSWITH 'SZ Dict' AND value BEGINSWITH 'Widget'")).count > 0
        else { return missed("the widgets on the second page") }
        removeIcons(inDock: false)
        // An iPad's dock is below the edge of its store image. A Duo's two dock icons go by hand: a press there starts editing.
        if springboard.frame.width < 700, !duo { removeIcons(inDock: true) }
        picture("cleared")
    }

    /// The page of the Home Screen with the widgets. From an app, Home goes to the page with the app's icon; again, to the first.
    private func secondPage() {
        if duo {
            app.terminate()
            springboard.activate()
            settle(quiet: 0.8)
            // It opens on any page, or the App Library after the last one, which has no page number.
            for _ in 0..<5 {
                let page = springboard.pageIndicators.firstMatch
                // "Page 1 of 2", and in Chinese the numbers without spaces around them.
                let at = page.exists ? (page.value as? String ?? "").split(whereSeparator: { !$0.isASCII || !$0.isNumber }).compactMap { Int($0) }.first ?? 9 : 9
                if at == 2 { return }
                if at < 2 { springboard.swipeLeft() } else { springboard.swipeRight() }
                settle(quiet: 0.8)
            }
            return
        }
        for _ in 0..<2 { XCUIDevice.shared.press(.home); settle(quiet: 0.6) }
        springboard.swipeLeft()
        settle(quiet: 0.8)
    }

    /// A UI test's Home and side buttons do nothing on an iPhone Duo. Its Home Screen reports the outer display's size, open too.
    private var duo: Bool { springboard.frame.width == 466 }

    /// The middles of the app icons and folders in view. Widgets are icons too, but larger; a Duo also lists the icons of
    /// its other pages, small and on their side, so wider than tall.
    private func smallIcons(inDock: Bool) -> [CGPoint] {
        guard let root = try? springboard.snapshot() else { return [] }
        let bounds = root.frame, side = bounds.width == 466   // a folded Duo has its dock down the right side
        var found: [CGRect] = []
        func walk(_ element: XCUIElementSnapshot) {
            let f = element.frame
            if element.elementType == .icon, f.width > 30, f.width < 130, f.height < 130, !side || f.height > f.width, f.minX >= 0, f.maxX <= bounds.maxX, f.minY > 40,
               (side ? f.midX > bounds.maxX * 0.8 : f.midY > bounds.maxY * 0.86) == inDock { found.append(f) }
            element.children.forEach(walk)
        }
        walk(root)
        return found.sorted { ($0.midY.rounded(), $0.midX) < ($1.midY.rounded(), $1.midX) }.map { CGPoint(x: $0.midX, y: $0.minY + 30) }
    }

    /// From the last icon back, and read again after each, since the others may move.
    private func removeIcons(inDock: Bool) {
        var misses = 0
        for _ in 0..<30 {
            guard let spot = smallIcons(inDock: inDock).last else { return }
            if removeIcon(at: spot) { continue }
            misses += 1
            if misses == 3 { return missed("Remove App in an icon's menu") }
            secondPage()   // out of whatever the press opened
        }
    }

    private func removeIcon(at spot: CGPoint) -> Bool {
        springboard.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: spot.x, dy: spot.y)).press(forDuration: 1)
        let menu = springboard.buttons.matching(NSPredicate(format: "label IN {'Remove App', 'Remove Folder'} OR (label BEGINSWITH '移除' AND NOT label CONTAINS '小')")).firstMatch
        if !menu.waitForExistence(timeout: duo ? 8 : 3), !duo, springboard.buttons["Options"].firstMatch.exists {   // an iPad app with windows
            springboard.buttons["Options"].firstMatch.tap()
        }
        guard menu.waitForExistence(timeout: 3) else { return false }
        menu.tap()
        let remove = springboard.buttons.matching(NSPredicate(
            format: "label == 'Remove from Home Screen' OR label BEGINSWITH '从主屏幕' OR label BEGINSWITH '從主'")).firstMatch
        guard remove.waitForExistence(timeout: 4) else { return false }
        remove.tap()
        Thread.sleep(forTimeInterval: 0.8)
        return true
    }

    /// Puts the Lock Screen widgets under the clock, once a simulator.
    func testPlaceLockWidgets() {
        editLockScreen()
        let slot = springboard.buttons["grouped-widgets-reticle-view"].firstMatch
        guard slot.waitForExistence(timeout: 5) else { return missed("the widget slot of the Lock Screen") }
        slot.tap()
        settle(quiet: 0.8)
        let row = springboard.cells["SZ Dict"].firstMatch
        for _ in 0..<6 where !(row.exists && row.frame.maxY < springboard.frame.maxY - 20) {
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.88))
                .press(forDuration: 0.05, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.56)))
            settle()
        }
        guard row.exists else { return missed("the app in the list of Lock Screen widgets") }
        row.tap()
        settle(quiet: 0.8)
        for (index, style) in ["Stacked", "Big characters"].enumerated() {
            if index > 0 {
                springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.72))
                    .press(forDuration: 0.02, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.72)))
                settle()
            }
            let widget = springboard.buttons.matching(NSPredicate(format: "label == %@", "SZ Dict, HSK word · " + style)).firstMatch
            guard widget.waitForExistence(timeout: 4) else { return missed("the \(style) widget") }
            widget.tap()
            settle()
        }
        picture("c-added")
        springboard.buttons["close"].firstMatch.tap()
        settle()
        // The list of apps has no button: drag it down by its grabber.
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
            .press(forDuration: 0.05, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
        settle()
        picture("d-closed")
        compactClock()
        dateLine()
        let done = springboard.buttons["editing-done"].firstMatch
        guard done.waitForExistence(timeout: 4) else { return missed("Done on the Lock Screen editor") }
        done.tap()
        settle(quiet: 0.8)
        picture("e-done")
    }

    private func editLockScreen() {
        lock()
        let done = springboard.buttons["editing-done"].firstMatch
        let customize = springboard.buttons["Customize"].firstMatch
        for _ in 0..<4 where !done.exists {   // a press may only wake a dimmed screen, and a tap may come too soon
            if !customize.exists {
                springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)).press(forDuration: 1.5)
            }
            guard customize.waitForExistence(timeout: 3) else { continue }
            Thread.sleep(forTimeInterval: 0.8)
            customize.tap()
            _ = done.waitForExistence(timeout: 5)
        }
        guard done.exists else { return missed("the Lock Screen editor") }
        settle(quiet: 0.8)
    }

    /// The one-line widget beside the date, above the clock.
    private func dateLine() {
        // By place: the row's name in the element tree comes and goes.
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.093)).tap()
        settle(quiet: 0.8)
        let ours = springboard.cells.matching(NSPredicate(format: "label BEGINSWITH 'SZ Dict'")).firstMatch
        for _ in 0..<8 where !(ours.exists && ours.frame.maxY < springboard.frame.maxY - 30) {
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
                .press(forDuration: 0.05, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)))
            settle()
        }
        guard ours.exists else { return missed("the app in the list for the line above the clock") }
        ours.tap()
        settle(quiet: 0.6)
        picture("line-list")
        let grabber = springboard.buttons["Sheet Grabber"].firstMatch
        if grabber.exists {
            grabber.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                .press(forDuration: 0.05, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
            settle(quiet: 0.6)
        }
        picture("line")
    }

    /// A tall clock pushes the widgets to the foot of the screen; a small one has them right below it.
    private func compactClock() {
        let handle = springboard.descendants(matching: .any)["title-resize-handle"].firstMatch
        guard handle.waitForExistence(timeout: 4) else { return missed("the clock's resize handle") }
        let grip = handle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        grip.press(forDuration: 0.2, thenDragTo: grip.withOffset(CGVector(dx: 0, dy: -320)))
        settle(quiet: 0.6)
        // The row of widgets stays at the foot until it is moved, too.
        let row = springboard.buttons["grouped-widgets-reticle-view"].firstMatch
        if row.exists, row.frame.midY > springboard.frame.height * 0.5 {
            let hold = row.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            hold.press(forDuration: 0.6, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: springboard.frame.height * 0.31 - row.frame.midY)))
            settle(quiet: 0.6)
        }
        picture("clock")
    }

    /// The Lock Screen, lit. There is no public call for the side button.
    private func lock() {
        if !duo {   // a Duo is locked by hand before the run (Device > Lock)
            XCUIDevice.shared.press(.home)
            settle()
            XCUIDevice.shared.perform(NSSelectorFromString("pressLockButton"))
            Thread.sleep(forTimeInterval: 1)
            XCUIDevice.shared.press(.home)
        }
        settle(quiet: 0.6)
        picture("lock")
    }

    /// The Weather wallpaper on both screens: the sky over Shenzhen right now (ios.sh sets the place).
    func testSetWallpaper() {
        lock()
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 1.5)
        settle(quiet: 0.6)
        let add = springboard.buttons["posterboard-add-button"].firstMatch
        guard add.waitForExistence(timeout: 5) else { return missed("the button for a new wallpaper") }
        add.tap()
        settle(quiet: 0.8)
        let tile = springboard.descendants(matching: .any).matching(NSPredicate(format: "identifier CONTAINS[c] 'weather' AND NOT identifier BEGINSWITH 'header'")).firstMatch
        for _ in 0..<6 where !(tile.exists && tile.frame.midY < springboard.frame.height - 60) {
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
                .press(forDuration: 0.05, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
            settle()
        }
        guard tile.exists else { return missed("Weather among the wallpapers") }
        tile.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).tap()
        settle(quiet: 1.2)
        picture("weather-editor")
        // A new iPad explains here, once, that it has widgets for each way of holding it.
        let tip = springboard.buttons["OK"].firstMatch
        if tip.waitForExistence(timeout: 3) { tip.tap(); settle(quiet: 1) }
        let done = springboard.buttons["editing-done"].firstMatch
        guard done.waitForExistence(timeout: 20) else { return missed("Add on the wallpaper editor") }
        done.tap()
        settle(quiet: 0.8)
        let pair = springboard.buttons.matching(NSPredicate(format: "label CONTAINS 'Wallpaper Pair'")).firstMatch
        if pair.waitForExistence(timeout: 5) { pair.tap() }
        settle(quiet: 1)
        // The switcher stays open on the new wallpaper; a tap on it makes it the one in use.
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)).tap()
        settle(quiet: 1)
        picture("wallpaper")
    }

    private func missed(_ what: String) {
        dump(springboard, "missed")
        picture("missed")
        XCTFail("MISS: \(what)")
    }

    private func picture(_ name: String) {
        try? screen.screenshot().pngRepresentation.write(to: out.appendingPathComponent("step-\(name).png"))
    }

    private func tapSystem(_ label: String) {
        let button = springboard.buttons[label].firstMatch
        if button.waitForExistence(timeout: 4) { button.tap(); settle() } else { dump(springboard, "no-\(label)"); XCTFail("MISS: \(label)") }
    }

    /// The screens with the widgets that testPlaceWidgets and testPlaceLockWidgets put there.
    func testWidgets() {
        // The widgets take the language and script from the app when it opens.
        homeScreen = true
        if chinese { open("/zh", toneColors: true); wait(t("Word of the Day")) }
        if env["LOCK"] == "1" {
            lock()
            Thread.sleep(forTimeInterval: 4)   // the hint for Control Centre fades
            save("widgets")
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.995))
                .press(forDuration: 0.02, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)))
        }
        secondPage()
        // Each run installs this driver anew, icon and all.
        removeIcons(inDock: false)
        settle(quiet: 1)
        save(env["LOCK"] == "1" ? "widgets-b" : "widgets")
    }

    // MARK: - Helpers

    private func open(_ path: String, dark: Bool = false, cantonese: Bool = false, transcript: Bool = false, toneColors: Bool = false) {
        app.terminate()
        let settings = [
            "theme_mode": dark ? "dark" : "light", "dictionary_mode": cantonese ? "cantonese" : "mandarin",
            "ui_language": chinese ? locale : "en", "script.mandarin": traditional ? "traditional" : "simplified",
            // Who learns English needs no pinyin.
            "show_pronunciation": chinese ? "false" : "true", "tone_colors": chinese && !toneColors ? "false" : "true",
            "voice_language": chinese ? "en-US" : "zh-CN", "camera_auto_save": "false", "voice_auto_start": transcript ? "true" : "false",
        ]
        // The argument domain wins over what the app has stored, so every shot starts from the same settings.
        app.launchArguments = [
            "-AppleLanguages", chinese ? "(\"\(locale)\")" : "(en)", "-AppleLocale", chinese ? (traditional ? "zh_TW" : "zh_CN") : "en_US", "-DemoTranscript", transcript ? "YES" : "NO",
            // As a property list, since the app reads a number: the Word of the Day of a day that has a good one (火锅).
            "-DemoEpochDay", "<integer>\(env["DAY"] ?? "20808")</integer>",
            "-szdict.settings", "{" + settings.map { "\"\($0)\" = \"\($1)\";" }.joined() + "}",
        ]
        app.launch()
        checkTurned()
        guard path != "/zh" else { return }
        let link = "szdict:/" + path.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!
        XCUIDevice.shared.system.open(URL(string: link)!)
        let confirm = springboard.buttons.matching(NSPredicate(format: "label IN {'Open', '打开', '打開'}")).firstMatch
        if confirm.waitForExistence(timeout: 1.5) { confirm.tap() }
    }

    /// Only the folded iPhone Duo is taken sideways, and it does not turn for a test: it must be held so already.
    private var homeScreen = false   // the widget run: the folded phone's Home Screen is upright anyway
    private func checkTurned() {
        guard landscape, !homeScreen else { return }
        let window = app.windows.firstMatch
        guard window.waitForExistence(timeout: 10) else { return }
        settle(quiet: 0.5)
        if window.frame.width < window.frame.height { XCTFail("MISS: turn the iPhone Duo sideways in the Simulator first") }
    }

    private func element(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR identifier == %@", label, label)).firstMatch
    }

    private func wait(_ labels: String..., timeout: Double = 10) {
        let found = app.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", labels)).firstMatch
        if !found.waitForExistence(timeout: timeout) { XCTFail("MISS: \(labels)") }
        settle()
    }

    @discardableResult
    private func tap(_ label: String, timeout: Double = 4) -> Bool {
        let target = element(label)
        guard target.waitForExistence(timeout: timeout) else { return false }
        target.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        return true
    }

    /// Taps the first character of a word in a passage, where each word is a button named "深圳, Shēn zhèn".
    private func tapWord(_ word: String, occurrence: Int = 0) {
        // An English word has no reading in its name.
        let words = app.buttons.matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", word, word + ", "))
        guard words.firstMatch.waitForExistence(timeout: 5), words.count > occurrence else { return XCTFail("MISS: \(word)") }
        words.element(boundBy: occurrence)
            .coordinate(withNormalizedOffset: CGVector(dx: 0.5 / Double(word.count), dy: 0.65)).tap()
    }

    private func allowSystemAlert() {
        let allow = springboard.alerts.buttons.matching(NSPredicate(format: "label IN {'Allow', 'OK', 'Allow While Using App', '允许', '允許', '好', '使用App时允许', '使用App期間允許'}")).firstMatch
        if allow.waitForExistence(timeout: 1.5) { allow.tap() }
    }

    /// Returns once two screenshots [quiet] seconds apart are the same, or after [limit] seconds.
    private func settle(quiet: Double = 0.4, limit: Double = 8) {
        let end = Date.now.addingTimeInterval(limit)
        var last = screen.screenshot().pngRepresentation
        while Date.now < end {
            Thread.sleep(forTimeInterval: quiet)
            let next = screen.screenshot().pngRepresentation
            if next == last { return }
            last = next
        }
    }

    /// The picture as the phone is held. Sideways, it comes as its panel is, with only a tag to turn it.
    private func upright(_ shot: XCUIScreenshot) -> Data {
        guard shot.image.imageOrientation != .up else { return shot.pngRepresentation }
        let format = UIGraphicsImageRendererFormat()
        format.scale = shot.image.scale
        format.opaque = true
        format.preferredRange = .standard
        return UIGraphicsImageRenderer(size: shot.image.size, format: format).pngData { _ in shot.image.draw(at: .zero) }
    }

    private func save(_ name: String) {
        if env["TREES"] == "1", !name.hasPrefix("widgets") { dump(app, name) }
        do {
            try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
            try upright(screen.screenshot()).write(to: out.appendingPathComponent("\(name).png"))
            print("SAVED: \(name)")
        } catch {
            XCTFail("MISS: could not write \(name): \(error)")
        }
    }

    private func dump(_ app: XCUIApplication, _ name: String) {
        try? app.debugDescription.write(to: out.appendingPathComponent("\(name).txt"), atomically: true, encoding: .utf8)
    }
}
