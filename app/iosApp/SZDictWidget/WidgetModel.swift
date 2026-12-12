import Foundation
import SwiftUI

/// The widget's model, kept to what the shared Kotlin code already defines (SET-068): the
/// projection reader (`WidgetProjection`, DATA-130), the daily pick (`DailyPick`, SET-063), the
/// reading split used for tone colours (`WidgetReading`) and the entry route (`WidgetPick.url`).
/// Everything that depends on the settings comes from the app, see `WidgetAppearance`.

/// One row of `<mode>-widget.json`.
struct WidgetRow: Decodable, Hashable {
    let id: Int
    let key: String
    let levels: [Int]
    let simp: String
    let trad: String
    let reading: String
    let gloss: String

    private enum CodingKeys: String, CodingKey { case id, key, levels, simp, trad, reading, gloss }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int.self, forKey: .id)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        levels = try c.decodeIfPresent([Int].self, forKey: .levels) ?? []
        simp = try c.decodeIfPresent(String.self, forKey: .simp) ?? ""
        trad = try c.decodeIfPresent(String.self, forKey: .trad) ?? ""
        reading = try c.decodeIfPresent(String.self, forKey: .reading) ?? ""
        gloss = try c.decodeIfPresent(String.self, forKey: .gloss) ?? ""
    }

    init(id: Int, key: String, levels: [Int], simp: String, trad: String, reading: String, gloss: String) {
        self.id = id; self.key = key; self.levels = levels; self.simp = simp; self.trad = trad; self.reading = reading; self.gloss = gloss
    }
}

enum WidgetProjection {
    private struct File: Decodable { let rows: [WidgetRow] }

    private static var cache: (name: String, rows: [WidgetRow])?

    /// The staged projection inside the containing app's bundle (`SZDict.app/assets/data/`); the
    /// extension reads it in place, as the app reads its datasets (ARCH-141).
    static func rows(named name: String) -> [WidgetRow]? {
        if let cache, cache.name == name { return cache.rows }
        let appBundle = Bundle.main.bundleURL.deletingLastPathComponent().deletingLastPathComponent()
        let url = appBundle.appendingPathComponent("assets/data/\(name)")
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe),
              let file = try? JSONDecoder().decode(File.self, from: data) else { return nil }
        cache = (name, file.rows)
        return file.rows
    }
}

enum DailyPick {
    static let allLevels = 0x7F

    /// splitmix64, exactly as specified in SET-063 (unsigned 64-bit, wrap-around).
    static func splitmix64(_ x: UInt64) -> UInt64 {
        var z = x &+ 0x9E37_79B9_7F4A_7C15
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }

    /// `epochDay XOR (levelMask << 32)` on 64-bit two's complement.
    static func seed(epochDay: Int64, levelMask: Int) -> UInt64 {
        UInt64(bitPattern: epochDay) ^ ((UInt64(truncatingIfNeeded: levelMask) & 0x7F) << 32)
    }

    static func index(epochDay: Int64, levelMask: Int, count: Int) -> Int {
        guard count > 0 else { return -1 }
        return Int(splitmix64(seed(epochDay: epochDay, levelMask: levelMask)) % UInt64(count))
    }

    /// SET-063: rows in the selected levels, de-duplicated and sorted by entry id.
    static func pick(_ rows: [WidgetRow], levelMask: Int, epochDay: Int64) -> WidgetRow? {
        let mask = levelMask & allLevels
        guard mask != 0 else { return nil }
        var seen = Set<Int>()
        let candidates = rows
            .filter { row in row.levels.contains { (1...7).contains($0) && mask & (1 << ($0 - 1)) != 0 } }
            .filter { seen.insert($0.id).inserted }
            .sorted { $0.id < $1.id }
        let i = index(epochDay: epochDay, levelMask: mask, count: candidates.count)
        return i >= 0 ? candidates[i] : nil
    }

    /// The signed day count since 1970-01-01 of [date]'s local calendar day.
    static func epochDay(of date: Date, calendar: Calendar = .current) -> Int64 {
        let day = calendar.dateComponents([.year, .month, .day], from: date)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        let midnight = utc.date(from: day) ?? date
        return Int64((midnight.timeIntervalSince1970 / 86_400).rounded(.down))
    }
}

/// Syllables and tones of a projection row's display reading (Kotlin `WidgetReading`).
enum WidgetReading {
    struct Syllable: Hashable { let text: String; let tone: Int }

    private static let marked = Array("āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ")

    static func syllables(mandarin: Bool, reading: String) -> [Syllable] {
        reading.split(whereSeparator: { $0.isWhitespace }).map { part in
            let text = String(part)
            return Syllable(text: text, tone: mandarin ? pinyinTone(text) : jyutpingTone(text))
        }
    }

    private static func pinyinTone(_ syllable: String) -> Int {
        for c in syllable.lowercased() {
            if let i = marked.firstIndex(of: c) { return i % 4 + 1 }
            switch c {
            case "ń", "ḿ": return 2
            case "ň": return 3
            case "ǹ": return 4
            default: continue
            }
        }
        return 5
    }

    private static func jyutpingTone(_ syllable: String) -> Int {
        guard let last = syllable.last, let tone = last.wholeNumberValue, (1...6).contains(tone) else { return 0 }
        return tone
    }
}

/// The settings-dependent part of the widget, written by the app (`IosWidget.kt`) into the App
/// Group's defaults: mode, script, tone colours, theme, both palettes and the interface strings.
struct WidgetAppearance: Decodable {
    static let appGroup = "group.com.szdict.app"
    static let key = "szdict.widget"

    struct Palette: Decodable {
        let bg: String, panel: String, fg: String, muted: String, border: String, accent: String
        let tones: [String]
        let hsk: [String]
    }

    let mode: String
    let projection: String
    let traditional: Bool
    let toneColors: Bool
    let theme: String
    let light: Palette?
    let dark: Palette?
    let strings: [String: StringOrList]

    enum StringOrList: Decodable {
        case text(String), list([String])
        init(from decoder: Decoder) throws {
            let c = try decoder.singleValueContainer()
            if let s = try? c.decode(String.self) { self = .text(s) } else { self = .list(try c.decode([String].self)) }
        }
    }

    var mandarin: Bool { mode != "yue" }

    func text(_ english: String) -> String {
        if case .text(let s)? = strings[english] { return s }
        return english
    }

    /// The headword in the app's script, falling back to the other script when it is missing.
    func headword(_ row: WidgetRow) -> String {
        traditional ? (row.trad.isEmpty ? row.simp : row.trad) : (row.simp.isEmpty ? row.trad : row.simp)
    }

    func levelLabel(_ level: Int) -> String {
        if case .list(let labels)? = strings["levels"], labels.indices.contains(level - 1) { return labels[level - 1] }
        return level == 7 ? "HSK 7–9" : "HSK \(level)"
    }

    /// SET-064: the entry route of the widget's mode with the natural key, through the app's
    /// `szdict:` scheme (same paths as https://szdict.com/, GLB-111) so it always opens the app.
    func url(for row: WidgetRow) -> URL? { URL(string: "szdict:///\(mandarin ? "zh" : "yue")/word/\(row.key)") }

    static let fallback = WidgetAppearance(
        mode: "zh", projection: "mandarin-widget.json", traditional: false, toneColors: true, theme: "system",
        light: nil, dark: nil, strings: [:]
    )

    static func current() -> WidgetAppearance {
        guard let json = UserDefaults(suiteName: appGroup)?.string(forKey: key),
              let value = try? JSONDecoder().decode(WidgetAppearance.self, from: Data(json.utf8)) else { return fallback }
        return value
    }
}

/// Resolved colours for one colour scheme; system colours until the app has published its palette.
struct WidgetColors {
    let bg: Color, panel: Color, fg: Color, muted: Color, border: Color, accent: Color
    let tones: [Color]
    let hsk: [Color]

    init(_ palette: WidgetAppearance.Palette?) {
        guard let p = palette else {
            bg = Color(.systemBackground); panel = Color(.secondarySystemBackground); fg = .primary; muted = .secondary
            border = Color(.separator); accent = .accentColor; tones = []; hsk = []
            return
        }
        bg = Color(hex: p.bg); panel = Color(hex: p.panel); fg = Color(hex: p.fg); muted = Color(hex: p.muted)
        border = Color(hex: p.border); accent = Color(hex: p.accent)
        tones = p.tones.map(Color.init(hex:)); hsk = p.hsk.map(Color.init(hex:))
    }

    func tone(_ tone: Int) -> Color { tones.indices.contains(tone - 1) ? tones[tone - 1] : muted }
    func level(_ level: Int) -> Color { hsk.indices.contains(level - 1) ? hsk[level - 1] : accent }
}

extension Color {
    init(hex: String) {
        let v = UInt32(hex, radix: 16) ?? 0
        self.init(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }
}
