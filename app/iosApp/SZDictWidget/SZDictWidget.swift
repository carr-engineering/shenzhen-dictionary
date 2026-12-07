import AppIntents
import SwiftUI
import WidgetKit

/// The HSK word-of-the-day widget (SET-060…067), the iOS counterpart of the Android Glance widget.
@main
struct SZDictWidgets: WidgetBundle {
    var body: some Widget { HskWordWidget() }
}

struct HskWordWidget: Widget {
    static let kind = "HskWordOfTheDay"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: Self.kind, intent: HskLevelsIntent.self, provider: HskWordProvider()) { entry in
            HskWordView(entry: entry)
        }
        .configurationDisplayName("HSK word of the day")
        .description("One HSK word a day from the levels you choose.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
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

struct HskLevelsIntent: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "HSK levels"
    static var description = IntentDescription("The HSK levels the word is chosen from.")

    @Parameter(title: "HSK levels", default: [.hsk1])
    var levels: [HskLevel]

    var levelMask: Int { levels.reduce(0) { $0 | (1 << ($1.rawValue - 1)) } }
}

// MARK: - Timeline (SET-063, SET-067)

struct HskWordEntry: TimelineEntry {
    let date: Date
    let row: WidgetRow?
    let levelMask: Int
    let loaded: Bool
    let appearance: WidgetAppearance
}

struct HskWordProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> HskWordEntry {
        HskWordEntry(
            date: .now,
            row: WidgetRow(id: 0, key: "", levels: [1], simp: "你好", trad: "你好", reading: "nǐ hǎo", gloss: "hello; hi"),
            levelMask: 1, loaded: true, appearance: .fallback
        )
    }

    func snapshot(for configuration: HskLevelsIntent, in context: Context) async -> HskWordEntry {
        entry(for: configuration, at: .now)
    }

    /// Today's word, then tomorrow's from local midnight; WidgetKit asks again after that. Time and
    /// time-zone changes while the app runs also reload the widget (SZDictApp.swift).
    func timeline(for configuration: HskLevelsIntent, in context: Context) async -> Timeline<HskWordEntry> {
        let now = Date.now
        let midnight = Calendar.current.nextDate(after: now, matching: DateComponents(hour: 0, minute: 0, second: 0), matchingPolicy: .nextTime) ?? now.addingTimeInterval(86_400)
        return Timeline(entries: [entry(for: configuration, at: now), entry(for: configuration, at: midnight)], policy: .atEnd)
    }

    private func entry(for configuration: HskLevelsIntent, at date: Date) -> HskWordEntry {
        let appearance = WidgetAppearance.current()
        let mask = configuration.levelMask
        guard mask != 0 else { return HskWordEntry(date: date, row: nil, levelMask: 0, loaded: true, appearance: appearance) }
        let rows = WidgetProjection.rows(named: appearance.projection)
        let row = rows.flatMap { DailyPick.pick($0, levelMask: mask, epochDay: DailyPick.epochDay(of: date)) }
        return HskWordEntry(date: date, row: row, levelMask: mask, loaded: rows != nil, appearance: appearance)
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
                Text(message)
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(colors.fg)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .containerBackground(for: .widget) { colors.bg }
        .environment(\.colorScheme, dark ? .dark : .light)
    }

    private var message: String {
        let a = entry.appearance
        if entry.levelMask & DailyPick.allLevels == 0 { return a.text("Choose HSK levels") }   // SET-061
        if !entry.loaded { return a.text("Loading today’s word…") }
        return a.text("Word unavailable")                                                        // SET-082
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
        let primary = appearance.traditional ? (row.trad.isEmpty ? row.simp : row.trad) : (row.simp.isEmpty ? row.trad : row.simp)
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
