import AppIntents
import SwiftUI
import WidgetKit

/// SET-070, SET-071: one-tap widgets and controls for the Home Screen quick actions (SET-050…053):
/// read the clipboard, scan with the camera, voice, and a random word. Each opens `szdict://shortcut/<action>`, which the app
/// runs as the quick action of the same name.
enum ShortcutAction: String, CaseIterable {
    case readClipboard = "read-clipboard"
    case openCamera = "open-camera"
    case openVoice = "open-voice"
    case randomWord = "random-word"

    var url: URL { URL(string: "szdict://shortcut/\(rawValue)")! }

    var symbol: String {
        switch self {
        case .readClipboard: "doc.on.clipboard"
        case .openCamera: "camera"
        case .openVoice: "mic"
        case .randomWord: "dice"
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .readClipboard: "Read clipboard"
        case .openCamera: "Scan Chinese"
        case .openVoice: "Subtitles"
        case .randomWord: "Random word"
        }
    }

    var subtitle: LocalizedStringResource {
        switch self {
        case .readClipboard: "Read the clipboard text"
        case .openCamera: "Scan Chinese with the camera"
        case .openVoice: "Listen and transcribe"
        case .randomWord: "Open a random dictionary entry"
        }
    }
}

/// Widgets and controls must be made with no arguments, so each action has a type of its own.
protocol ShortcutKind { static var action: ShortcutAction { get } }
enum ClipboardShortcut: ShortcutKind { static let action = ShortcutAction.readClipboard }
enum CameraShortcut: ShortcutKind { static let action = ShortcutAction.openCamera }
enum VoiceShortcut: ShortcutKind { static let action = ShortcutAction.openVoice }
enum RandomWordShortcut: ShortcutKind { static let action = ShortcutAction.randomWord }

/// The shortcut widgets and controls, grouped to keep the main bundle's list short.
struct ShortcutWidgets: WidgetBundle {
    var body: some Widget {
        ShortcutWidget<ClipboardShortcut>()
        ShortcutWidget<CameraShortcut>()
        ShortcutWidget<VoiceShortcut>()
        ShortcutWidget<RandomWordShortcut>()
        ShortcutControl<ClipboardShortcut>()
        ShortcutControl<CameraShortcut>()
        ShortcutControl<VoiceShortcut>()
        ShortcutControl<RandomWordShortcut>()
    }
}

private struct ShortcutEntry: TimelineEntry {
    let date = Date.now
}

private struct ShortcutProvider: TimelineProvider {
    func placeholder(in context: Context) -> ShortcutEntry { ShortcutEntry() }
    func getSnapshot(in context: Context, completion: @escaping (ShortcutEntry) -> Void) { completion(ShortcutEntry()) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<ShortcutEntry>) -> Void) {
        completion(Timeline(entries: [ShortcutEntry()], policy: .never))
    }
}

/// A small Home Screen tile (the icon in a tinted circle, the action's name under it) or a Lock
/// Screen circle with the icon.
struct ShortcutWidget<Kind: ShortcutKind>: Widget {
    private var action: ShortcutAction { Kind.action }

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "Shortcut.\(action.rawValue)", provider: ShortcutProvider()) { _ in
            ShortcutView(action: action)
        }
        .configurationDisplayName(action.title)
        .description(action.subtitle)
        .supportedFamilies([.systemSmall, .accessoryCircular])
    }
}

private struct ShortcutView: View {
    let action: ShortcutAction
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme

    /// The app's accent (DictionaryPalette), as the quick actions and the word widget use it.
    private var accent: Color {
        colorScheme == .dark ? Color(red: 0xD4 / 255, green: 0x6A / 255, blue: 0x58 / 255) : Color(red: 0xA5 / 255, green: 0x3A / 255, blue: 0x2B / 255)
    }

    var body: some View {
        Group {
            if family == .accessoryCircular {
                ZStack {
                    AccessoryWidgetBackground()
                    Image(systemName: action.symbol).font(.system(size: 22, weight: .medium)).widgetAccentable()
                }
                .accessibilityLabel(Text(action.title))
                .containerBackground(for: .widget) { Color.clear }
            } else {
                VStack(spacing: 10) {
                    Image(systemName: action.symbol)
                        .font(.system(size: 30, weight: .medium))
                        .foregroundStyle(accent)
                        .frame(width: 68, height: 68)
                        .background(Circle().fill(accent.opacity(colorScheme == .dark ? 0.22 : 0.12)))
                        .widgetAccentable()
                    Text(action.title)
                        .font(.system(size: 14, weight: .semibold))
                        .lineLimit(2)
                        .multilineTextAlignment(.center)
                        .minimumScaleFactor(0.8)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .containerBackground(for: .widget) { Color(uiColor: .systemBackground) }
            }
        }
        .widgetURL(action.url)
    }
}

/// Opens the app on the action (Control Center, the Lock Screen's controls, the Action button).
struct OpenShortcutIntent: AppIntent {
    static let title: LocalizedStringResource = "Open SZ Dict"
    static let isDiscoverable = false

    @Parameter(title: "Action") var action: String

    init() {}
    init(action: ShortcutAction) { self.action = action.rawValue }

    func perform() async throws -> some IntentResult & OpensIntent {
        .result(opensIntent: OpenURLIntent((ShortcutAction(rawValue: action) ?? .openCamera).url))
    }
}

struct ShortcutControl<Kind: ShortcutKind>: ControlWidget {
    private var action: ShortcutAction { Kind.action }

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "com.szdict.app.control.\(action.rawValue)") {
            ControlWidgetButton(action: OpenShortcutIntent(action: action)) {
                Label(action.title, systemImage: action.symbol)
            }
        }
        .displayName(action.title)
        .description(action.subtitle)
    }
}
