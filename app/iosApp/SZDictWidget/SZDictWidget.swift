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
        ShortcutWidgets().body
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
        .configurationDisplayName("HSK word · Stacked")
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
        AppIntentConfiguration(kind: Self.kind, intent: HskLockScreenIntent.self, provider: HskWordProvider<HskLockScreenIntent>(block: true)) { entry in
            LockScreenContent(entry: entry, style: .block)
        }
        .configurationDisplayName("HSK word · Big characters")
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

/// How often the word changes (SET-063). Every interval divides a day, so changes fall on the hour from local midnight.
enum UpdateInterval: Int, AppEnum, CaseIterable {
    case hour1 = 1, hours2 = 2, hours3 = 3, hours4 = 4, hours6 = 6, hours8 = 8, hours12 = 12, day = 24

    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Update frequency"
    static var caseDisplayRepresentations: [UpdateInterval: DisplayRepresentation] = [
        .hour1: "Every hour", .hours2: "Every 2 hours", .hours3: "Every 3 hours", .hours4: "Every 4 hours",
        .hours6: "Every 6 hours", .hours8: "Every 8 hours", .hours12: "Every 12 hours", .day: "Every day",
    ]
}

/// SET-063: which word of the levels a widget shows, so two widgets of one size with the same
/// levels can show different words. WidgetKit tells a widget nothing that sets it apart from an
/// identical one, so the person picks: Word 1 is the in-app Word of the Day's pick.
enum WordVariant: Int, AppEnum, CaseIterable {
    case word1 = 1, word2, word3, word4

    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Word"
    static var caseDisplayRepresentations: [WordVariant: DisplayRepresentation] = [
        .word1: "Word 1", .word2: "Word 2", .word3: "Word 3", .word4: "Word 4",
    ]
}

/// What every widget's configuration gives the timeline.
protocol HskWidgetIntent: WidgetConfigurationIntent {
    var levels: [HskLevel] { get }
    var showReading: Bool { get }
    var interval: UpdateInterval { get }
    var word: WordVariant { get }
}

extension HskWidgetIntent {
    var levelMask: Int { levels.reduce(0) { $0 | (1 << ($1.rawValue - 1)) } }
}

/// The home screen widget: the HSK levels, how often the word changes, and whether to show the
/// pinyin (Jyutping in Cantonese mode, SET-062).
struct HskLevelsIntent: HskWidgetIntent {
    static var title: LocalizedStringResource = "HSK levels"
    static var description = IntentDescription("The HSK levels the word is chosen from.")

    @Parameter(title: "HSK levels", default: [.hsk1, .hsk2, .hsk3])
    var levels: [HskLevel]

    @Parameter(title: "Update frequency", default: .day)
    var interval: UpdateInterval

    @Parameter(title: "Show pronunciation", default: true)
    var showPronunciation: Bool

    @Parameter(title: "Word", description: "Pick another word for a second widget with the same levels.", default: .word1)
    var word: WordVariant

    var showReading: Bool { showPronunciation }
}

/// The Lock Screen widgets: the HSK levels, and whether to show the pinyin (Jyutping in Cantonese mode).
struct HskLockScreenIntent: HskWidgetIntent {
    static var title: LocalizedStringResource = "HSK word of the day"
    static var description = IntentDescription("The HSK levels the word is chosen from.")

    @Parameter(title: "HSK levels", default: [.hsk1, .hsk2, .hsk3])
    var levels: [HskLevel]

    @Parameter(title: "Update frequency", default: .day)
    var interval: UpdateInterval

    @Parameter(title: "Show pronunciation", default: true)
    var showPronunciation: Bool

    @Parameter(title: "Word", description: "Pick another word for a second widget with the same levels.", default: .word1)
    var word: WordVariant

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
    /// The Lock Screen block widget, told apart from the card, which has the same family.
    var block = false

    /// SET-063: the deck variant. The person's Word choice moves first, so Word 1–4 of one size
    /// read the deck ½ apart, then ¼…; each size and Lock Screen widget then has its own set of four,
    /// so the same levels at different sizes show different words too.
    private func variant(_ configuration: Intent, _ family: WidgetFamily) -> Int {
        let place: Int
        switch family {
        case .systemSmall: place = 0
        case .systemMedium: place = 1
        case .systemLarge: place = 2
        case .accessoryInline: place = 4
        default: place = block ? 5 : 3
        }
        return (configuration.word.rawValue - 1) + 4 * place
    }

    func placeholder(in context: Context) -> HskWordEntry {
        HskWordEntry(
            date: .now,
            row: WidgetRow(id: 0, key: "", levels: [1], simp: "你好", trad: "你好", reading: "nǐ hǎo", senses: ["hello; hi"]),
            levelMask: 1, loaded: true, appearance: .fallback
        )
    }

    func snapshot(for configuration: Intent, in context: Context) async -> HskWordEntry {
        entries(for: configuration, family: context.family, at: [.now])[0]
    }

    /// The current word, then one entry at the start of every slot over the next [timelineDays]
    /// days (one each midnight for a daily widget, 24 a day for an hourly one); WidgetKit asks again
    /// after the last. Several days, not one, so the word still changes on time when WidgetKit puts
    /// off the reload or the app isn't opened for a while. Time and time-zone changes while the app
    /// runs also reload the widget (SZDictApp.swift).
    func timeline(for configuration: Intent, in context: Context) async -> Timeline<HskWordEntry> {
        let now = Date.now
        let calendar = Calendar.current
        let hours = configuration.interval.rawValue
        var dates = [now]
        var next = calendar.dateInterval(of: .hour, for: now)?.start ?? now
        while dates.count <= Self.timelineDays * DailyPick.dayHours / hours {
            next = calendar.date(byAdding: .hour, value: 1, to: next) ?? next.addingTimeInterval(3_600)
            if calendar.component(.hour, from: next) % hours == 0 { dates.append(next) }
        }
        return Timeline(entries: entries(for: configuration, family: context.family, at: dates), policy: .atEnd)
    }

    /// How far ahead the timeline reaches.
    static var timelineDays: Int { 7 }   // computed: a generic type cannot store a static

    /// The projection is read once for all the dates, so a long timeline costs one parse.
    private func entries(for configuration: Intent, family: WidgetFamily, at dates: [Date]) -> [HskWordEntry] {
        let variant = variant(configuration, family)
        let appearance = WidgetAppearance.current()
        let mask = configuration.levelMask
        let show = configuration.showReading
        let hours = configuration.interval.rawValue
        guard mask != 0 else {
            return dates.map { HskWordEntry(date: $0, row: nil, levelMask: 0, loaded: true, appearance: appearance, showReading: show) }
        }
        let rows = WidgetProjection.rows(named: appearance.projection)
        return dates.map { date in
            let row = rows.flatMap { DailyPick.pick($0, levelMask: mask, slot: DailyPick.slot(of: date, intervalHours: hours), intervalHours: hours, variant: variant) }
            return HskWordEntry(date: date, row: row, levelMask: mask, loaded: rows != nil, appearance: appearance, showReading: show)
        }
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
                WordContent(row: row, appearance: entry.appearance, colors: colors, family: family, showReading: entry.showReading, dark: dark)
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
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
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
    let showReading: Bool
    let dark: Bool
    @Environment(\.widgetRenderingMode) private var renderingMode

    /// SET-062: sizes per family. Medium and large always show the level badges; the small widget
    /// shows them only while every meaning still fits.
    private var small: Bool { family == .systemSmall }
    private var large: Bool { family == .systemLarge }
    private var headSize: CGFloat { large ? 36 : small ? 24 : 29 }
    private var readingSize: CGFloat { large ? 18 : small ? 14 : 16 }
    private var meaningSize: CGFloat { large ? 16 : small ? 13 : 14 }
    private var speakerSize: CGFloat { small ? 34 : 40 }

    var body: some View {
        let primary = appearance.headword(row)
        let syllables = WidgetReading.syllables(mandarin: appearance.mandarin, reading: row.reading)
        let characters = primary.unicodeScalars.map { String($0) }
        let headTones = appearance.toneColors && syllables.count == characters.count ? syllables.map(\.tone) : nil

        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    toned(characters, tones: headTones, fallback: colors.fg, separator: "")
                        .font(.system(size: headSize, weight: .medium))
                    if showReading {
                        if syllables.isEmpty {
                            if !appearance.mandarin {
                                Text(appearance.text("No Cantonese reading")).font(.system(size: readingSize)).foregroundStyle(colors.muted)
                            }
                        } else {
                            toned(syllables.map(\.text), tones: appearance.toneColors ? syllables.map(\.tone) : nil, fallback: colors.accent, separator: " ")
                                .font(.system(size: readingSize))
                        }
                    }
                }
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                Spacer(minLength: 0)
                // SET-065: the recording installed with the app, played by the app's process.
                Button(intent: PlayWordIntent(mode: appearance.mandarin ? "zh" : "yue", reading: row.reading, text: primary)) {
                    Image(systemName: "speaker.wave.2")
                        .font(.system(size: small ? 15 : 17, weight: .medium))
                        .foregroundStyle(colors.accent)
                        .frame(width: speakerSize, height: speakerSize)
                        .background(Circle().strokeBorder(colors.border, lineWidth: 1))
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(appearance.text("Play pronunciation"))
            }
            MeaningsView(
                meanings: WidgetMeanings.tagged(row, lang: appearance.lang ?? "en"), size: meaningSize, colors: colors,
                more: { appearance.text("+{0} more", $0) },
                badges: AnyView(badges(row)), alwaysBadges: !small
            )
            .padding(.top, small ? 4 : 6)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(alignment: .bottomTrailing) { watermark(primary) }
        .widgetURL(appearance.url(for: row))   // SET-064
    }

    private func badges(_ row: WidgetRow) -> some View {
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
        .padding(.top, 6)
    }

    /// The headword's first character, huge and faint, running off the bottom-right corner: the
    /// accent at low strength in full colour, a faint white etching on tinted and clear glass. On
    /// the small widget it stays in the bottom-right corner, about a quarter of the card.
    private func watermark(_ word: String) -> some View {
        let glyph = word.first.map(String.init) ?? ""
        let side: CGFloat = large ? 260 : small ? 100 : 150
        let color: Color = renderingMode == .fullColor ? colors.accent.opacity(dark ? 0.10 : 0.06) : Color.white.opacity(0.05)
        return Text(glyph)
            .font(.system(size: side, weight: .bold))
            .foregroundStyle(color)
            .lineLimit(1)
            .fixedSize()
            .offset(x: side * (small ? 0.26 : 0.2), y: side * (small ? 0.28 : 0.22))
            .allowsHitTesting(false)
            .accessibilityHidden(true)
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

/// SET-062: the meanings, numbered `1.` in bold in the text colour, as the app numbers senses. One
/// per line when they all fit; then all of them running on one after another; then as many as fit,
/// followed by `+N more`. Medium and large widgets always keep the level badges under them; in the
/// small widget the definition comes first, and the badges are shown only while every meaning is.
/**
 * Shows the first of its views whose full height fits, laid out over the whole space; the others are
 * placed out of sight. When the one that fits is a `+N more` form (`partial`, by index) that leaves at
 * least a line empty, the last view (the running text cut to fit) is shown instead, so the space
 * is filled.
 */
private struct MeaningsFit: Layout {
    let lineHeight: CGFloat
    let partial: Range<Int>

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let last = subviews.count - 1
        var chosen = last
        for index in subviews.indices.dropLast() {
            let height = subviews[index].sizeThatFits(ProposedViewSize(width: bounds.width, height: nil)).height
            if height <= bounds.height {
                chosen = partial.contains(index) && bounds.height - height >= lineHeight ? last : index
                break
            }
        }
        for index in subviews.indices {
            if index == chosen {
                subviews[index].place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
            } else {
                subviews[index].place(at: CGPoint(x: bounds.maxX + 10_000, y: bounds.maxY + 10_000), proposal: .zero)
            }
        }
    }
}

private struct MeaningsView: View {
    let meanings: [WidgetMeanings.Meaning]
    let size: CGFloat
    let colors: WidgetColors
    let more: (Int) -> String
    let badges: AnyView
    /// Keep the badges whatever the meanings' length (medium and large); otherwise drop them as soon
    /// as not every meaning fits with them.
    let alwaysBadges: Bool

    var body: some View {
        Group {
            if meanings.count <= 1 {
                let only = Text(meanings.first.map(meaning) ?? AttributedString())
                MeaningsFit(lineHeight: size * 1.25, partial: 1..<1) {
                    withBadges(only)
                    if !alwaysBadges { only.fixedSize(horizontal: false, vertical: true) }
                    last(only)
                }
            } else {
                // List, then all inline (both with the badges); in the small widget the same two
                // without them; then `+N more` with fewer, then as much of the running text as fits,
                // ending in `…`.
                let first = alwaysBadges ? 2 : 4
                MeaningsFit(lineHeight: size * 1.25, partial: first..<(first + meanings.count - 1)) {
                    withBadges(list)
                    withBadges(Text(inline(meanings.count)))
                    if !alwaysBadges {
                        list.fixedSize(horizontal: false, vertical: true)
                        Text(inline(meanings.count)).fixedSize(horizontal: false, vertical: true)
                    }
                    ForEach(Array(stride(from: meanings.count - 1, through: 1, by: -1)), id: \.self) { count in
                        if alwaysBadges {
                            withBadges(Text(inline(count)))
                        } else {
                            Text(inline(count)).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    last(Text(inline(meanings.count)))
                }
            }
        }
        .font(.system(size: size))
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// Text that takes the whole space and ends in `…` where it runs out.
    private func filled(_ text: Text) -> some View {
        text.truncationMode(.tail).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// [content] at its full height, with the badges under it.
    private func withBadges(_ content: some View) -> some View {
        // The badges sit at the bottom of the widget, whatever the definition's length.
        VStack(alignment: .leading, spacing: 0) {
            content.fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            badges
        }
    }

    /// The last resort: [text] cut to the space left, above the badges when the widget keeps them.
    @ViewBuilder
    private func last(_ text: Text) -> some View {
        if alwaysBadges {
            VStack(alignment: .leading, spacing: 0) {
                filled(text)
                badges
            }
        } else {
            filled(text)
        }
    }

    private var list: some View {
        VStack(alignment: .leading, spacing: 1) {
            ForEach(meanings.indices, id: \.self) { i in
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    // Right-aligned in a column as wide as the widest number, so the meanings line up.
                    ZStack(alignment: .trailing) {
                        Text("\(meanings.count).").hidden()
                        Text("\(i + 1).")
                    }
                    .fontWeight(.bold)
                    .monospacedDigit()
                    .foregroundStyle(colors.fg)
                    Text(meaning(meanings[i]))
                }
            }
        }
    }

    /// A meaning led by its sense tags (ENT-058, SET-062): each a small bold label in capitals in
    /// the muted colour, like the app's section labels. Plain text: a run of `Text` draws no outline.
    private func meaning(_ meaning: WidgetMeanings.Meaning) -> AttributedString {
        var text = AttributedString()
        for tag in meaning.tags {
            var label = AttributedString(tag.uppercased().replacingOccurrences(of: " ", with: "\u{00A0}"))
            label.foregroundColor = colors.muted
            label.font = .system(size: size * 0.72, weight: .semibold)
            text += label
            text += AttributedString("\u{202F}")  // no padding: one narrow space before the meaning
        }
        var body = AttributedString(meaning.text)
        body.foregroundColor = colors.fg
        text += body
        return text
    }

    /// The first [count] meanings on running lines, then `+N more` for the rest.
    private func inline(_ count: Int) -> AttributedString {
        var text = AttributedString()
        for i in 0..<min(count, meanings.count) {
            if i > 0 { text += AttributedString("  ") }
            var number = AttributedString("\(i + 1).\u{00A0}")
            number.foregroundColor = colors.fg
            number.inlinePresentationIntent = .stronglyEmphasized
            text += number
            text += meaning(meanings[i])
        }
        let left = meanings.count - count
        if left > 0 {
            var rest = AttributedString("  " + more(left).replacingOccurrences(of: " ", with: "\u{00A0}"))
            rest.foregroundColor = colors.muted
            text += rest
        }
        return text
    }
}
