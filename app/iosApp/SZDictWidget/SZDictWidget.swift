import AppIntents
import SwiftUI
import WidgetKit

/// The HSK word-of-the-day widget (SET-060…067), the iOS counterpart of the Android Glance widget.
@main
struct SZDictWidgets: WidgetBundle {
    var body: some Widget {
        HskWordWidget()
        HskLockCardWidget()
        HskLockBlockWidget()
    }
}

struct HskWordWidget: Widget {
    static let kind = "HskWordOfTheDay"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: Self.kind, intent: HskLevelsIntent.self, provider: HskWordProvider<HskLevelsIntent>()) { entry in
            HskWordView(entry: entry)
        }
        .configurationDisplayName("HSK word of the day")
        .description("One HSK word a day from the levels you choose.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

/// Lock Screen only (iPhone, and iPad in both orientations): a large word and reading centred on
/// their own line with the definition under it, and the word as one line above the clock.
struct HskLockCardWidget: Widget {
    static let kind = "HskWordLockCard"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: Self.kind, intent: HskLockScreenIntent.self, provider: HskWordProvider<HskLockScreenIntent>()) { entry in
            LockScreenContent(entry: entry, style: .card)
        }
        .configurationDisplayName("HSK word card")
        .description("The word on its own line, with the definition below it.")
        .supportedFamilies([.accessoryRectangular, .accessoryInline])
    }
}

/// Lock Screen only: the word as a block on the left (one large character, two side by side, three
/// or four in a 2×2 grid), with the reading and definition beside it. The block is the same size
/// whatever the word's length, so the definition always keeps its room.
struct HskLockBlockWidget: Widget {
    static let kind = "HskWordLockBlock"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: Self.kind, intent: HskLockScreenIntent.self, provider: HskWordProvider<HskLockScreenIntent>()) { entry in
            LockScreenContent(entry: entry, style: .block)
        }
        .configurationDisplayName("HSK word block")
        .description("The word as a block, with its reading and definition beside it.")
        .supportedFamilies([.accessoryRectangular])
    }
}

// MARK: - Configuration (SET-061: each instance has its own level set)

enum HskLevel: Int, AppEnum, CaseIterable {
    case hsk1 = 1, hsk2, hsk3, hsk4, hsk5, hsk6, hsk7

    static var typeDisplayRepresentation: TypeDisplayRepresentation = "HSK level"
    static var caseDisplayRepresentations: [HskLevel: DisplayRepresentation] = [
        .hsk1: "HSK 1", .hsk2: "HSK 2", .hsk3: "HSK 3", .hsk4: "HSK 4", .hsk5: "HSK 5", .hsk6: "HSK 6", .hsk7: "HSK 7–9",
    ]
}

/// What every widget's configuration gives the timeline.
protocol HskWidgetIntent: WidgetConfigurationIntent {
    var levels: [HskLevel] { get }
    var showReading: Bool { get }
}

extension HskWidgetIntent {
    var levelMask: Int { levels.reduce(0) { $0 | (1 << ($1.rawValue - 1)) } }
}

/// The home screen widget: the HSK levels only (it always shows the reading, SET-062).
struct HskLevelsIntent: HskWidgetIntent {
    static var title: LocalizedStringResource = "HSK levels"
    static var description = IntentDescription("The HSK levels the word is chosen from.")

    @Parameter(title: "HSK levels", default: [.hsk1, .hsk2, .hsk3])
    var levels: [HskLevel]

    var showReading: Bool { true }
}

/// The Lock Screen widgets: the HSK levels, and whether to show the pinyin (Jyutping in Cantonese mode).
struct HskLockScreenIntent: HskWidgetIntent {
    static var title: LocalizedStringResource = "HSK word of the day"
    static var description = IntentDescription("The HSK levels the word is chosen from.")

    @Parameter(title: "HSK levels", default: [.hsk1, .hsk2, .hsk3])
    var levels: [HskLevel]

    @Parameter(title: "Show pronunciation", default: true)
    var showPronunciation: Bool

    var showReading: Bool { showPronunciation }
}

// MARK: - Timeline (SET-063, SET-067)

struct HskWordEntry: TimelineEntry {
    let date: Date
    let row: WidgetRow?
    let levelMask: Int
    let loaded: Bool
    let appearance: WidgetAppearance
    var showReading = true
}

struct HskWordProvider<Intent: HskWidgetIntent>: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> HskWordEntry {
        HskWordEntry(
            date: .now,
            row: WidgetRow(id: 0, key: "", levels: [1], simp: "你好", trad: "你好", reading: "nǐ hǎo", gloss: "hello; hi"),
            levelMask: 1, loaded: true, appearance: .fallback
        )
    }

    func snapshot(for configuration: Intent, in context: Context) async -> HskWordEntry {
        entry(for: configuration, at: .now)
    }

    /// Today's word, then tomorrow's from local midnight; WidgetKit asks again after that. Time and
    /// time-zone changes while the app runs also reload the widget (SZDictApp.swift).
    func timeline(for configuration: Intent, in context: Context) async -> Timeline<HskWordEntry> {
        let now = Date.now
        let midnight = Calendar.current.nextDate(after: now, matching: DateComponents(hour: 0, minute: 0, second: 0), matchingPolicy: .nextTime) ?? now.addingTimeInterval(86_400)
        return Timeline(entries: [entry(for: configuration, at: now), entry(for: configuration, at: midnight)], policy: .atEnd)
    }

    private func entry(for configuration: Intent, at date: Date) -> HskWordEntry {
        let appearance = WidgetAppearance.current()
        let mask = configuration.levelMask
        let show = configuration.showReading
        guard mask != 0 else { return HskWordEntry(date: date, row: nil, levelMask: 0, loaded: true, appearance: appearance, showReading: show) }
        let rows = WidgetProjection.rows(named: appearance.projection)
        let row = rows.flatMap { DailyPick.pick($0, levelMask: mask, epochDay: DailyPick.epochDay(of: date)) }
        return HskWordEntry(date: date, row: row, levelMask: mask, loaded: rows != nil, appearance: appearance, showReading: show)
    }
}

// MARK: - Views

struct HskWordView: View {
    let entry: HskWordEntry
    @Environment(\.colorScheme) private var systemScheme
    @Environment(\.widgetFamily) private var family

    /// SET-021 / SET-062: the app's palette under the app's theme setting.
    private var dark: Bool {
        switch entry.appearance.theme {
        case "light": return false
        case "dark": return true
        default: return systemScheme == .dark
        }
    }

    var body: some View {
        let colors = WidgetColors(dark ? entry.appearance.dark : entry.appearance.light)
        Group {
            if let row = entry.row {
                WordContent(row: row, appearance: entry.appearance, colors: colors, family: family)
            } else {
                Text(entry.message)
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(colors.fg)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .containerBackground(for: .widget) { colors.bg }
        .environment(\.colorScheme, dark ? .dark : .light)
    }
}

extension HskWordEntry {
    /// What the widget shows when it has no word.
    var message: String {
        let a = appearance
        if levelMask & DailyPick.allLevels == 0 { return a.text("Choose HSK levels") }   // SET-061
        if !loaded { return a.text("Loading today’s word…") }
        return a.text("Word unavailable")                                                  // SET-082
    }
}

/// The Lock Screen widgets, in the system's single tint: the app's theme and tone colours do not
/// apply there, and neither has a background box. `.card` centres a large word and reading on their
/// own line above the definition (and is the one-line widget above the clock); `.block` puts the
/// word as a block on the left and the reading and definition beside it. Either can hide the reading.
enum LockScreenStyle { case card, block }

private struct LockScreenContent: View {
    let entry: HskWordEntry
    let style: LockScreenStyle
    @Environment(\.widgetFamily) private var family

    var body: some View {
        Group {
            if let row = entry.row {
                let word = entry.appearance.headword(row)
                let reading = entry.showReading ? row.reading : ""
                if family == .accessoryInline {
                    Text(reading.isEmpty ? word : "\(word) \(reading)")
                } else if style == .card {
                    card(word: word, reading: reading, gloss: row.gloss)
                } else {
                    block(word: word, reading: reading, gloss: row.gloss)
                }
            } else {
                Text(entry.message)
                    .font(.system(size: 14, weight: .medium))
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            }
        }
        .widgetURL(entry.row.flatMap { entry.appearance.url(for: $0) })   // SET-064
        .containerBackground(for: .widget) { Color.clear }
    }

    private func card(word: String, reading: String, gloss: String) -> some View {
        VStack(alignment: .center, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Text(word).font(.system(size: 24, weight: .semibold)).widgetAccentable()
                if !reading.isEmpty { Text(reading).font(.system(size: 17, weight: .medium)) }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            Text(gloss)
                .font(.system(size: 13))
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    private func block(word: String, reading: String, gloss: String) -> some View {
        HStack(spacing: 8) {
            WordBlock(word: word).widgetAccentable()
            VStack(alignment: .leading, spacing: 1) {
                if !reading.isEmpty {
                    Text(reading).font(.system(size: 14, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
                }
                Text(gloss)
                    .font(.system(size: 13))
                    .foregroundStyle(.secondary)
                    .minimumScaleFactor(0.85)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }
    }
}

/// The word as a fixed-size block: one large character, two side by side, three or four in a 2×2 grid.
private struct WordBlock: View {
    let word: String

    var body: some View {
        let chars = word.map(String.init)
        Group {
            switch chars.count {
            case 1:
                Text(word).font(.system(size: 44, weight: .semibold))
            case 2:
                Text(word).font(.system(size: 30, weight: .semibold))
            case 3, 4:
                Grid(horizontalSpacing: 0, verticalSpacing: -2) {
                    GridRow { Text(chars[0]); Text(chars[1]) }
                    GridRow { Text(chars[2]); Text(chars.count > 3 ? chars[3] : "") }
                }
                .font(.system(size: 28, weight: .semibold))
            default:
                Text(word).font(.system(size: 20, weight: .semibold))
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.5)
        .frame(width: 64)
        .frame(maxHeight: .infinity)
    }
}

private struct WordContent: View {
    let row: WidgetRow
    let appearance: WidgetAppearance
    let colors: WidgetColors
    let family: WidgetFamily

    private var compact: Bool { family == .systemSmall }
    private var glossLines: Int { family == .systemLarge ? 8 : compact ? 2 : 3 }

    var body: some View {
        let primary = appearance.headword(row)
        let syllables = WidgetReading.syllables(mandarin: appearance.mandarin, reading: row.reading)
        let characters = primary.unicodeScalars.map { String($0) }
        let headTones = appearance.toneColors && syllables.count == characters.count ? syllables.map(\.tone) : nil

        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    toned(characters, tones: headTones, fallback: colors.fg, separator: "")
                        .font(.system(size: compact ? 24 : 29, weight: .medium))
                    if syllables.isEmpty {
                        if !appearance.mandarin {
                            Text(appearance.text("No Cantonese reading")).font(.system(size: compact ? 13 : 15)).foregroundStyle(colors.muted)
                        }
                    } else {
                        // SET-062: the widget always shows the reading; show_pronunciation does not apply.
                        toned(syllables.map(\.text), tones: appearance.toneColors ? syllables.map(\.tone) : nil, fallback: colors.accent, separator: " ")
                            .font(.system(size: compact ? 14 : 16))
                    }
                }
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                Spacer(minLength: 0)
                // SET-065: the recording installed with the app, played by the app's process.
                Button(intent: PlayWordIntent(mode: appearance.mandarin ? "zh" : "yue", reading: row.reading, text: primary)) {
                    Image(systemName: "speaker.wave.2")
                        .font(.system(size: 17, weight: .medium))
                        .foregroundStyle(colors.accent)
                        .frame(width: 40, height: 40)
                        .background(Circle().strokeBorder(colors.border, lineWidth: 1))
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(appearance.text("Play pronunciation"))
            }
            Text(row.gloss)
                .font(.system(size: compact ? 13 : 15))
                .foregroundStyle(colors.fg)
                .lineLimit(glossLines)
                .padding(.top, compact ? 5 : 7)
            Spacer(minLength: compact ? 4 : 8)
            HStack(spacing: 4) {
                ForEach(Array(Set(row.levels)).sorted(), id: \.self) { level in
                    Text(appearance.levelLabel(level))
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(colors.level(level))
                        .lineLimit(1)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 1)
                        .overlay(Capsule().strokeBorder(colors.level(level), lineWidth: 1))
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetURL(appearance.url(for: row))   // SET-064
    }

    /// One run per character or syllable so each carries its tone colour (GLB-066).
    private func toned(_ parts: [String], tones: [Int]?, fallback: Color, separator: String) -> Text {
        guard let tones, tones.count == parts.count, parts.count <= 8 else {
            return Text(parts.joined(separator: separator)).foregroundStyle(fallback)
        }
        var text = Text("")
        for (i, part) in parts.enumerated() {
            if i > 0 && !separator.isEmpty { text = text + Text(separator) }
            text = text + Text(part).foregroundStyle(colors.tone(tones[i]))
        }
        return text
    }
}
