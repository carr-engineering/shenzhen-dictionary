import Foundation
import SwiftUI

/// The widget's model, kept to what the shared Kotlin code already defines (SET-068): the
/// projection reader (`WidgetProjection`, DATA-130), the word pick (`DailyPick`, SET-063), the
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
    /// The definition, one text per sense (a sense may itself hold `;`-separated glosses).
    let senses: [String]
    /// The definition as one string, in projections built before senses were kept apart.
    private let legacyGloss: String
    /// Per sense, parallel to `senses`: its tags' label keys (ENT-058); empty when no sense is tagged.
    let tags: [[String]]
    /// The text of this row's tags, from the projection's `labels` (set by `WidgetProjection`).
    var labels: [String: WidgetLabel] = [:]

    /// The whole definition on one line.
    var gloss: String { senses.isEmpty ? legacyGloss : senses.joined(separator: "; ") }

    private enum CodingKeys: String, CodingKey { case id, key, levels, simp, trad, reading, senses, gloss, tags }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int.self, forKey: .id)
        key = try c.decodeIfPresent(String.self, forKey: .key) ?? ""
        levels = try c.decodeIfPresent([Int].self, forKey: .levels) ?? []
        simp = try c.decodeIfPresent(String.self, forKey: .simp) ?? ""
        trad = try c.decodeIfPresent(String.self, forKey: .trad) ?? ""
        reading = try c.decodeIfPresent(String.self, forKey: .reading) ?? ""
        senses = try c.decodeIfPresent([String].self, forKey: .senses) ?? []
        legacyGloss = try c.decodeIfPresent(String.self, forKey: .gloss) ?? ""
        tags = (try? c.decodeIfPresent([[String]].self, forKey: .tags)) ?? []
    }

    init(id: Int, key: String, levels: [Int], simp: String, trad: String, reading: String, senses: [String],
         tags: [[String]] = [], labels: [String: WidgetLabel] = [:]) {
        self.id = id; self.key = key; self.levels = levels; self.simp = simp; self.trad = trad; self.reading = reading
        self.senses = senses; self.legacyGloss = ""; self.tags = tags; self.labels = labels
    }
}

/// A sense tag's text in the three interface languages (a row of `contract/labels.json`).
struct WidgetLabel: Decodable, Hashable {
    let en: String
    let zhHans: String
    let zhHant: String

    private enum CodingKeys: String, CodingKey { case en, zhHans = "zh_hans", zhHant = "zh_hant" }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        en = try c.decodeIfPresent(String.self, forKey: .en) ?? ""
        zhHans = try c.decodeIfPresent(String.self, forKey: .zhHans) ?? ""
        zhHant = try c.decodeIfPresent(String.self, forKey: .zhHant) ?? ""
    }

    /// [lang] as the app publishes it: `en`, `zh-Hans` or `zh-Hant` (Kotlin `UiLang.tag`).
    func text(_ lang: String) -> String {
        switch lang {
        case "zh-Hans": return zhHans.isEmpty ? en : zhHans
        case "zh-Hant": return !zhHant.isEmpty ? zhHant : (zhHans.isEmpty ? en : zhHans)
        default: return en
        }
    }
}

enum WidgetProjection {
    private struct File: Decodable {
        let rows: [WidgetRow]
        /// Absent in projections built before 2026-12.
        let labels: [String: WidgetLabel]?
    }

    private static var cache: (name: String, rows: [WidgetRow])?

    /// The staged projection inside the containing app's bundle (`SZDict.app/assets/data/`); the
    /// extension reads it in place, as the app reads its datasets (ARCH-141).
    static func rows(named name: String) -> [WidgetRow]? {
        if let cache, cache.name == name { return cache.rows }
        let appBundle = Bundle.main.bundleURL.deletingLastPathComponent().deletingLastPathComponent()
        let url = appBundle.appendingPathComponent("assets/data/\(name)")
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe),
              let file = try? JSONDecoder().decode(File.self, from: data) else { return nil }
        // Each tagged row gets the labels of its own tags, so a picked row stands alone.
        let labels = file.labels ?? [:]
        let rows = labels.isEmpty ? file.rows : file.rows.map { row -> WidgetRow in
            guard !row.tags.isEmpty else { return row }
            var row = row
            row.labels = labels.filter { key, _ in row.tags.contains { $0.contains(key) } }
            return row
        }
        cache = (name, rows)
        return rows
    }
}

enum DailyPick {
    static let allLevels = 0x7F
    static let dayHours = 24
    /// The update intervals a widget offers, in hours; each divides a day.
    static let intervals = [1, 2, 3, 4, 6, 8, 12, 24]
    private static let golden: UInt64 = 0x9E37_79B9_7F4A_7C15

    /// splitmix64, exactly as specified in SET-063 (unsigned 64-bit, wrap-around).
    static func splitmix64(_ x: UInt64) -> UInt64 {
        var z = x &+ golden
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }

    /// `cycle XOR (levelMask << 32) XOR (intervalHours << 40)` on 64-bit two's complement.
    static func seed(cycle: Int64, levelMask: Int, intervalHours: Int = dayHours) -> UInt64 {
        UInt64(bitPattern: cycle)
            ^ ((UInt64(truncatingIfNeeded: levelMask) & 0x7F) << 32)
            ^ ((UInt64(truncatingIfNeeded: intervalHours) & 0xFF) << 40)
    }

    /// SET-063: `floor((epochDay * 24 + hour) / intervalHours)`; the epoch day itself when daily.
    static func slot(epochDay: Int64, hour: Int, intervalHours: Int = dayHours) -> Int64 {
        floorDiv(epochDay * Int64(dayHours) + Int64(hour), Int64(min(max(intervalHours, 1), dayHours)))
    }

    /// Fisher–Yates over `0..<n`; the k-th draw is `splitmix64(seed + k * golden)`.
    static func deck(cycle: Int64, levelMask: Int, count n: Int, intervalHours: Int = dayHours) -> [Int] {
        var order = Array(0..<n)
        let s = seed(cycle: cycle, levelMask: levelMask, intervalHours: intervalHours)
        var k: UInt64 = 0
        var i = n - 1
        while i >= 1 {
            let j = Int(splitmix64(s &+ k &* golden) % UInt64(i + 1))
            k += 1
            order.swapAt(i, j)
            i -= 1
        }
        return order
    }

    /// SET-063: how far into the deck a widget's [variant] reads: the share 0, ½, ¼, ¾, ⅛, ⅝… of it
    /// (the base-2 van der Corput sequence), so each new variant falls in the widest gap left.
    static func offset(variant: Int, count n: Int) -> Int {
        guard variant > 0, n > 0 else { return 0 }
        var v = variant
        var numerator: Int64 = 0
        var denominator: Int64 = 1
        while v > 0 {
            numerator = numerator * 2 + Int64(v & 1)
            denominator *= 2
            v >>= 1
        }
        return Int(numerator * Int64(n) / denominator)
    }

    /// Slot `s` is position `s mod n` of cycle `floor(s / n)`'s shuffle, so every candidate appears
    /// once per cycle; a cycle never opens with the word the previous one ended on. A [variant] reads
    /// the same deck `offset` places further on, wrapping within the cycle; variant 0 is the plain pick.
    static func index(slot: Int64, levelMask: Int, count n: Int, intervalHours: Int = dayHours, variant: Int = 0) -> Int {
        if n <= 0 { return -1 }
        if n == 1 { return 0 }
        if n == 2 { return Int(floorMod(slot + Int64(offset(variant: variant, count: 2)), 2)) }
        let cycle = floorDiv(slot, Int64(n))
        let position = (Int(floorMod(slot, Int64(n))) + offset(variant: variant, count: n)) % n
        let order = deck(cycle: cycle, levelMask: levelMask, count: n, intervalHours: intervalHours)
        if position <= 1 {
            let previousLast = deck(cycle: cycle - 1, levelMask: levelMask, count: n, intervalHours: intervalHours)[n - 1]
            if order[0] == previousLast { return order[1 - position] }
        }
        return order[position]
    }

    /// SET-063: rows in the selected levels, de-duplicated and sorted by entry id, dealt for [slot]
    /// and read at the widget's [variant].
    static func pick(_ rows: [WidgetRow], levelMask: Int, slot: Int64, intervalHours: Int = dayHours, variant: Int = 0) -> WidgetRow? {
        let mask = levelMask & allLevels
        guard mask != 0 else { return nil }
        var seen = Set<Int>()
        let candidates = rows
            .filter { row in row.levels.contains { (1...7).contains($0) && mask & (1 << ($0 - 1)) != 0 } }
            .filter { seen.insert($0.id).inserted }
            .sorted { $0.id < $1.id }
        let i = index(slot: slot, levelMask: mask, count: candidates.count, intervalHours: intervalHours, variant: variant)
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

    /// The slot [date] falls in, on the local clock.
    static func slot(of date: Date, intervalHours: Int, calendar: Calendar = .current) -> Int64 {
        slot(epochDay: epochDay(of: date, calendar: calendar), hour: calendar.component(.hour, from: date), intervalHours: intervalHours)
    }

    private static func floorDiv(_ a: Int64, _ b: Int64) -> Int64 {
        let q = a / b
        return (a % b != 0 && (a < 0) != (b < 0)) ? q - 1 : q
    }

    private static func floorMod(_ a: Int64, _ b: Int64) -> Int64 { a - floorDiv(a, b) * b }
}

/// SET-062: a row's definition as separate meanings for the numbered list; a `;` inside brackets
/// belongs to its meaning (the Swift copy of `WidgetMeanings` in the shared Kotlin code).
enum WidgetMeanings {
    /// The meanings the widget numbers: a row's senses when it has two or more; a single sense is
    /// split into its `;`-separated glosses instead.
    static func of(_ row: WidgetRow) -> [String] { row.senses.count >= 2 ? row.senses : split(row.gloss) }

    /// A numbered meaning and the text of its sense tags, in the order they lead it.
    struct Meaning: Hashable {
        let text: String
        var tags: [String] = []
    }

    /// `of` with each meaning's sense tags (ENT-058) in [lang]: a sense's own tags; a single sense
    /// split into glosses carries its tags on the first. A key without a label shows verbatim.
    static func tagged(_ row: WidgetRow, lang: String) -> [Meaning] {
        func labelled(_ i: Int) -> [String] {
            guard row.tags.indices.contains(i) else { return [] }
            return row.tags[i].map { key in
                guard let text = row.labels[key]?.text(lang), !text.isEmpty else { return key }
                return text
            }
        }
        let texts = of(row)
        if row.senses.count >= 2 { return texts.enumerated().map { Meaning(text: $1, tags: labelled($0)) } }
        return texts.enumerated().map { Meaning(text: $1, tags: $0 == 0 ? labelled(0) : []) }
    }

    static func split(_ gloss: String) -> [String] {
        var out: [String] = []
        var current = ""
        var depth = 0
        func flush() {
            let t = current.trimmingCharacters(in: .whitespaces)
            if !t.isEmpty { out.append(t) }
            current = ""
        }
        for c in gloss {
            switch c {
            case "(", "[": depth += 1; current.append(c)
            case ")", "]" where depth > 0: depth -= 1; current.append(c)
            case ";" where depth == 0: flush()
            default: current.append(c)
            }
        }
        flush()
        return out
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
    /// The interface language (`en`, `zh-Hans`, `zh-Hant`); absent from apps before sense tags.
    let lang: String?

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

    /// [text] with `{0}` replaced by [argument].
    func text(_ english: String, _ argument: Int) -> String {
        text(english).replacingOccurrences(of: "{0}", with: String(argument))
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
        light: nil, dark: nil, strings: [:], lang: nil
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
