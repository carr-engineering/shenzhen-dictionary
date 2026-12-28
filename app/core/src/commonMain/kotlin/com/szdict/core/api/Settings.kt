package com.szdict.core.api

enum class ThemeMode(val stored: String) { SYSTEM("system"), LIGHT("light"), DARK("dark") }

/** SET-040: the page colour of books, in a light and a dark version each; white is black in the dark. */
enum class BookPage(val stored: String) { PAPER("paper"), WHITE("white"), SEPIA("sepia"), GREEN("green"), GREY("grey") }

/** SET-024: how fast the stroke order animation writes (MED-063); Normal is the library's own timing. */
enum class StrokeSpeed(val stored: String) { SLOW("slow"), NORMAL("normal"), FAST("fast") }

/** SET-027: the app's text size, multiplying the device's own. */
enum class TextSize(val stored: String, val scale: Float) {
    DEFAULT("default", 1f), LARGE("large", 1.15f), LARGER("larger", 1.3f), VERY_LARGE("very_large", 1.6f), LARGEST("largest", 2f)
}

enum class UiLanguageSetting(val stored: String) {
    SYSTEM("system"), EN("en"), ZH_HANS("zh-Hans"), ZH_HANT("zh-Hant");

    /** Resolves to a concrete UI language; `SYSTEM` maps the device locale tag (GLB-101). */
    fun resolve(systemLocaleTag: String): UiLang = when (this) {
        EN -> UiLang.EN
        ZH_HANS -> UiLang.ZH_HANS
        ZH_HANT -> UiLang.ZH_HANT
        SYSTEM -> {
            val parts = systemLocaleTag.replace('_', '-').split('-').map { it.lowercase() }
            when {
                parts.firstOrNull() !in setOf("zh", "yue", "cmn") -> UiLang.EN
                "hant" in parts -> UiLang.ZH_HANT
                "hans" in parts -> UiLang.ZH_HANS
                parts.any { it == "tw" || it == "hk" || it == "mo" } || parts.first() == "yue" -> UiLang.ZH_HANT
                else -> UiLang.ZH_HANS
            }
        }
    }
}

enum class InputMethod(val stored: String) { KEYBOARD("keyboard"), HANDWRITING("handwriting") }

enum class VoiceLanguage(val localeTag: String, val label: String) {
    MANDARIN("zh-CN", "Mandarin"), CANTONESE("zh-HK", "Cantonese"), ENGLISH("en-US", "English");

    companion object {
        fun forDictionary(mode: DictMode) = if (mode == DictMode.CANTONESE) CANTONESE else MANDARIN
    }
}

/** Persisted settings (SET-010…SET-019) with their defaults. Immutable; copy to change. */
data class Settings(
    val dictionaryMode: DictMode = DictMode.MANDARIN,
    /** Script is stored per dictionary mode (SET-011). */
    val scriptMandarin: Script = Script.SIMPLIFIED,
    val scriptCantonese: Script = Script.TRADITIONAL,
    val uiLanguage: UiLanguageSetting = UiLanguageSetting.SYSTEM,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val toneColors: Boolean = true,
    val showPronunciation: Boolean = true,
    val showBoundaries: Boolean = true,
    val inputMethod: InputMethod = InputMethod.KEYBOARD,
    /** Remembered side; written only per SRCH-026. */
    val searchSide: SearchSide = SearchSide.ENGLISH,
    /** Last query is stored per dictionary mode (SET-013). */
    val lastQueryMandarin: String = "",
    val lastQueryCantonese: String = "",
    val cameraAutoSave: Boolean = false,
    val voiceAutoStart: Boolean = true,
    val voiceLanguage: VoiceLanguage = VoiceLanguage.forDictionary(dictionaryMode),
    /** Where the person last dragged the floating word window (ENT-150); null until they do. */
    val wordWindowPlace: WordWindowPlace? = null,
    val strokeSpeed: StrokeSpeed = StrokeSpeed.NORMAL,
    val textSize: TextSize = TextSize.DEFAULT,
    /** SET-030: readings show only on words harder than this HSK level; 0 shows them on every word. */
    val pronunciationAbove: Int = 0,
    /** SET-031: text size of books, an index into [BOOK_TEXT_SIZES]. */
    val bookTextSize: Int = BOOK_TEXT_SIZE_DEFAULT,
    val bookPage: BookPage = BookPage.PAPER,
    /** SET-039: a book's own values of the three settings of the same name; null follows the app until it is changed in a book. */
    val bookShowPronunciation: Boolean? = null,
    val bookPronunciationAbove: Int? = null,
    val bookShowBoundaries: Boolean? = null,
    /** SET-032: the voice that reads Chinese and English books aloud; blank is the first one there is. */
    val bookVoiceChinese: String = "",
    val bookVoiceEnglish: String = "",
    /** SET-033: speed of every voice that reads sentences, in percent of the app's normal speed; one of [VOICE_SPEEDS]. */
    val voiceSpeed: Int = 100,
    /** SET-035: silence between two sentences read aloud, in half seconds up to [SENTENCE_PAUSE_MAX]; 0 is the short pause of the voice. */
    val sentencePause: Int = 0,
    /** SET-035: instead of a fixed time, the voice waits as long as the sentence took. */
    val matchSentenceLength: Boolean = false,
    /** MED-113: the user does not want the natural voices, or deleted them: reading aloud does not ask any more. */
    val naturalVoicesDeclined: Boolean = false,
    /** SET-034: whether the place where books are kept was chosen. */
    val bookFolderAsked: Boolean = false,
) {
    val script: Script get() = script(dictionaryMode)
    val lastSearchQuery: String get() = lastQuery(dictionaryMode)

    /** SET-039: how passages look on the pages of a book. */
    val bookPassages: PassageSettings get() = PassageSettings(
        bookShowPronunciation ?: showPronunciation, bookPronunciationAbove ?: pronunciationAbove, bookShowBoundaries ?: showBoundaries,
    )
    val passages: PassageSettings get() = PassageSettings(showPronunciation, pronunciationAbove, showBoundaries)

    fun script(mode: DictMode): Script = if (mode == DictMode.MANDARIN) scriptMandarin else scriptCantonese
    fun lastQuery(mode: DictMode): String = if (mode == DictMode.MANDARIN) lastQueryMandarin else lastQueryCantonese

    fun withScript(mode: DictMode, script: Script): Settings =
        if (mode == DictMode.MANDARIN) copy(scriptMandarin = script) else copy(scriptCantonese = script)

    fun withLastQuery(mode: DictMode, query: String): Settings =
        if (mode == DictMode.MANDARIN) copy(lastQueryMandarin = query) else copy(lastQueryCantonese = query)

    fun withDictionaryModePreference(mode: DictMode): Settings =
        if (mode == dictionaryMode) this else copy(dictionaryMode = mode, voiceLanguage = VoiceLanguage.forDictionary(mode))
}

/** What a passage shows with its characters (SET-017, SET-030, `show_boundaries`). */
data class PassageSettings(val showPronunciation: Boolean, val pronunciationAbove: Int, val showBoundaries: Boolean)

/**
 * ENT-150: the floating word window's place, kept as its distance in dp from the nearer side
 * (left or right) and the nearer end (top or bottom) of the area it may move in, so one value fits
 * every window size and orientation: a window parked top-right comes back top-right.
 */
data class WordWindowPlace(val fromRight: Boolean, val x: Float, val fromBottom: Boolean, val y: Float) {
    fun encode(): String = "${if (fromRight) "right" else "left"},$x,${if (fromBottom) "bottom" else "top"},$y"

    companion object {
        fun decode(v: String?): WordWindowPlace? {
            val parts = v?.trim()?.split(',')?.takeIf { it.size == 4 } ?: return null
            val fromRight = when (parts[0]) { "right" -> true; "left" -> false; else -> return null }
            val fromBottom = when (parts[2]) { "bottom" -> true; "top" -> false; else -> return null }
            val x = parts[1].toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return null
            val y = parts[3].toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return null
            return WordWindowPlace(fromRight, x, fromBottom, y)
        }
    }
}

/** Character sizes of the book page, in sp. */
val BOOK_TEXT_SIZES: List<Int> = listOf(18, 20, 22, 24, 27, 30, 34, 38)
const val BOOK_TEXT_SIZE_DEFAULT = 3
val VOICE_SPEEDS: List<Int> = (70..200 step 10).toList()
/** Ten seconds, in half seconds. */
const val SENTENCE_PAUSE_MAX = 20

/** Storage keys (one string value per key). */
object SettingsKeys {
    const val DICTIONARY_MODE = "dictionary_mode"
    const val UI_LANGUAGE = "ui_language"
    const val THEME_MODE = "theme_mode"
    const val TONE_COLORS = "tone_colors"
    const val STROKE_SPEED = "stroke_speed"
    const val TEXT_SIZE = "text_size"
    const val SHOW_PRONUNCIATION = "show_pronunciation"
    const val SHOW_BOUNDARIES = "show_boundaries"
    const val INPUT_METHOD = "input_method"
    const val SEARCH_SIDE = "search_side"
    const val CAMERA_AUTO_SAVE = "camera_auto_save"
    const val VOICE_AUTO_START = "voice_auto_start"
    const val VOICE_LANGUAGE = "voice_language"
    const val WORD_WINDOW_PLACE = "word_window_place"
    const val PRONUNCIATION_ABOVE = "pronunciation_above"
    const val BOOK_TEXT_SIZE = "book_text_size"
    const val BOOK_PAGE = "book_page"
    const val BOOK_SHOW_PRONUNCIATION = "book_show_pronunciation"
    const val BOOK_PRONUNCIATION_ABOVE = "book_pronunciation_above"
    const val BOOK_SHOW_BOUNDARIES = "book_show_boundaries"
    const val BOOK_VOICE_CHINESE = "book_voice_chinese"
    const val BOOK_VOICE_ENGLISH = "book_voice_english"
    /** Named when only books had it. */
    const val VOICE_SPEED = "book_speed"
    const val SENTENCE_PAUSE = "sentence_pause"
    const val MATCH_SENTENCE_LENGTH = "match_sentence_length"
    const val NATURAL_VOICES_DECLINED = "natural_voices_declined"
    const val BOOK_FOLDER_ASKED = "book_folder_asked"
    fun script(mode: DictMode) = "script.${mode.datasetName}"
    fun lastSearchQuery(mode: DictMode) = "last_search_query.${mode.datasetName}"

    val all: List<String> = listOf(
        DICTIONARY_MODE, script(DictMode.MANDARIN), script(DictMode.CANTONESE), UI_LANGUAGE, THEME_MODE,
        TONE_COLORS, SHOW_PRONUNCIATION, SHOW_BOUNDARIES, INPUT_METHOD, SEARCH_SIDE,
        lastSearchQuery(DictMode.MANDARIN), lastSearchQuery(DictMode.CANTONESE), CAMERA_AUTO_SAVE, VOICE_AUTO_START, VOICE_LANGUAGE,
        WORD_WINDOW_PLACE, STROKE_SPEED, TEXT_SIZE, PRONUNCIATION_ABOVE, BOOK_TEXT_SIZE, BOOK_VOICE_CHINESE, BOOK_VOICE_ENGLISH,
        VOICE_SPEED, SENTENCE_PAUSE, MATCH_SENTENCE_LENGTH, NATURAL_VOICES_DECLINED, BOOK_FOLDER_ASKED,
        BOOK_PAGE, BOOK_SHOW_PRONUNCIATION, BOOK_PRONUNCIATION_ABOVE, BOOK_SHOW_BOUNDARIES,
    )
}

/**
 * Per-key (de)serialisation. Decoding is tolerant (SET-012): an unknown, missing or corrupt value
 * yields that key's default and never affects the other keys.
 */
object SettingsCodec {
    fun decode(stored: Map<String, String?>): Settings {
        val d = Settings()
        val dictionaryMode = mode(stored[SettingsKeys.DICTIONARY_MODE]) ?: d.dictionaryMode
        return Settings(
            dictionaryMode = dictionaryMode,
            scriptMandarin = script(stored[SettingsKeys.script(DictMode.MANDARIN)]) ?: d.scriptMandarin,
            scriptCantonese = script(stored[SettingsKeys.script(DictMode.CANTONESE)]) ?: d.scriptCantonese,
            uiLanguage = UiLanguageSetting.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.UI_LANGUAGE]?.trim(), true) } ?: d.uiLanguage,
            themeMode = ThemeMode.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.THEME_MODE]?.trim(), true) } ?: d.themeMode,
            toneColors = bool(stored[SettingsKeys.TONE_COLORS]) ?: d.toneColors,
            strokeSpeed = StrokeSpeed.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.STROKE_SPEED]?.trim(), true) } ?: d.strokeSpeed,
            showPronunciation = bool(stored[SettingsKeys.SHOW_PRONUNCIATION]) ?: d.showPronunciation,
            showBoundaries = bool(stored[SettingsKeys.SHOW_BOUNDARIES]) ?: d.showBoundaries,
            inputMethod = InputMethod.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.INPUT_METHOD]?.trim(), true) } ?: d.inputMethod,
            searchSide = side(stored[SettingsKeys.SEARCH_SIDE]) ?: d.searchSide,
            lastQueryMandarin = query(stored[SettingsKeys.lastSearchQuery(DictMode.MANDARIN)]),
            lastQueryCantonese = query(stored[SettingsKeys.lastSearchQuery(DictMode.CANTONESE)]),
            cameraAutoSave = bool(stored[SettingsKeys.CAMERA_AUTO_SAVE]) ?: d.cameraAutoSave,
            voiceAutoStart = bool(stored[SettingsKeys.VOICE_AUTO_START]) ?: d.voiceAutoStart,
            voiceLanguage = VoiceLanguage.entries.firstOrNull { it.localeTag.equals(stored[SettingsKeys.VOICE_LANGUAGE]?.trim(), true) }
                ?: VoiceLanguage.forDictionary(dictionaryMode),
            wordWindowPlace = WordWindowPlace.decode(stored[SettingsKeys.WORD_WINDOW_PLACE]),
            textSize = TextSize.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.TEXT_SIZE]?.trim(), true) } ?: d.textSize,
            pronunciationAbove = stored[SettingsKeys.PRONUNCIATION_ABOVE]?.trim()?.toIntOrNull()?.takeIf { it in 0..7 } ?: d.pronunciationAbove,
            bookTextSize = stored[SettingsKeys.BOOK_TEXT_SIZE]?.trim()?.toIntOrNull()?.takeIf { it in BOOK_TEXT_SIZES.indices } ?: d.bookTextSize,
            bookPage = BookPage.entries.firstOrNull { it.stored.equals(stored[SettingsKeys.BOOK_PAGE]?.trim(), true) } ?: d.bookPage,
            bookShowPronunciation = bool(stored[SettingsKeys.BOOK_SHOW_PRONUNCIATION]),
            bookPronunciationAbove = stored[SettingsKeys.BOOK_PRONUNCIATION_ABOVE]?.trim()?.toIntOrNull()?.takeIf { it in 0..7 },
            bookShowBoundaries = bool(stored[SettingsKeys.BOOK_SHOW_BOUNDARIES]),
            bookVoiceChinese = stored[SettingsKeys.BOOK_VOICE_CHINESE]?.trim().orEmpty(),
            bookVoiceEnglish = stored[SettingsKeys.BOOK_VOICE_ENGLISH]?.trim().orEmpty(),
            // Quarter steps of earlier versions move to the nearest tenth.
            voiceSpeed = stored[SettingsKeys.VOICE_SPEED]?.trim()?.toIntOrNull()?.takeIf { it in VOICE_SPEEDS.first()..VOICE_SPEEDS.last() }?.let { (it + 5) / 10 * 10 } ?: d.voiceSpeed,
            sentencePause = stored[SettingsKeys.SENTENCE_PAUSE]?.trim()?.toIntOrNull()?.takeIf { it in 0..SENTENCE_PAUSE_MAX } ?: d.sentencePause,
            matchSentenceLength = bool(stored[SettingsKeys.MATCH_SENTENCE_LENGTH]) ?: d.matchSentenceLength,
            naturalVoicesDeclined = bool(stored[SettingsKeys.NATURAL_VOICES_DECLINED]) ?: d.naturalVoicesDeclined,
            bookFolderAsked = bool(stored[SettingsKeys.BOOK_FOLDER_ASKED]) ?: d.bookFolderAsked,
        )
    }

    fun encode(s: Settings): Map<String, String> = linkedMapOf(
        SettingsKeys.DICTIONARY_MODE to s.dictionaryMode.datasetName,
        SettingsKeys.script(DictMode.MANDARIN) to encodeScript(s.scriptMandarin),
        SettingsKeys.script(DictMode.CANTONESE) to encodeScript(s.scriptCantonese),
        SettingsKeys.UI_LANGUAGE to s.uiLanguage.stored,
        SettingsKeys.THEME_MODE to s.themeMode.stored,
        SettingsKeys.TONE_COLORS to s.toneColors.toString(),
        SettingsKeys.STROKE_SPEED to s.strokeSpeed.stored,
        SettingsKeys.TEXT_SIZE to s.textSize.stored,
        SettingsKeys.SHOW_PRONUNCIATION to s.showPronunciation.toString(),
        SettingsKeys.SHOW_BOUNDARIES to s.showBoundaries.toString(),
        SettingsKeys.INPUT_METHOD to s.inputMethod.stored,
        SettingsKeys.SEARCH_SIDE to encodeSide(s.searchSide),
        SettingsKeys.lastSearchQuery(DictMode.MANDARIN) to s.lastQueryMandarin,
        SettingsKeys.lastSearchQuery(DictMode.CANTONESE) to s.lastQueryCantonese,
        SettingsKeys.CAMERA_AUTO_SAVE to s.cameraAutoSave.toString(),
        SettingsKeys.VOICE_AUTO_START to s.voiceAutoStart.toString(),
        SettingsKeys.VOICE_LANGUAGE to s.voiceLanguage.localeTag,
        SettingsKeys.WORD_WINDOW_PLACE to (s.wordWindowPlace?.encode() ?: ""),
        SettingsKeys.PRONUNCIATION_ABOVE to s.pronunciationAbove.toString(),
        SettingsKeys.BOOK_TEXT_SIZE to s.bookTextSize.toString(),
        SettingsKeys.BOOK_PAGE to s.bookPage.stored,
        // Blank while they follow the app.
        SettingsKeys.BOOK_SHOW_PRONUNCIATION to s.bookShowPronunciation?.toString().orEmpty(),
        SettingsKeys.BOOK_PRONUNCIATION_ABOVE to s.bookPronunciationAbove?.toString().orEmpty(),
        SettingsKeys.BOOK_SHOW_BOUNDARIES to s.bookShowBoundaries?.toString().orEmpty(),
        SettingsKeys.BOOK_VOICE_CHINESE to s.bookVoiceChinese,
        SettingsKeys.BOOK_VOICE_ENGLISH to s.bookVoiceEnglish,
        SettingsKeys.VOICE_SPEED to s.voiceSpeed.toString(),
        SettingsKeys.SENTENCE_PAUSE to s.sentencePause.toString(),
        SettingsKeys.MATCH_SENTENCE_LENGTH to s.matchSentenceLength.toString(),
        SettingsKeys.NATURAL_VOICES_DECLINED to s.naturalVoicesDeclined.toString(),
        SettingsKeys.BOOK_FOLDER_ASKED to s.bookFolderAsked.toString(),
    )

    /** Only the entries whose value differs between [old] and [new] — what a store needs to write. */
    fun diff(old: Settings, new: Settings): Map<String, String> {
        val a = encode(old)
        return encode(new).filter { (k, v) -> a[k] != v }
    }

    fun encodeScript(s: Script) = if (s == Script.SIMPLIFIED) "simplified" else "traditional"
    fun encodeSide(s: SearchSide) = if (s == SearchSide.CHINESE) "chinese" else "english"

    fun mode(v: String?): DictMode? = DictMode.entries.firstOrNull { it.datasetName.equals(v?.trim(), true) || it.routeSegment.equals(v?.trim(), true) }
    fun script(v: String?): Script? = when (v?.trim()?.lowercase()) {
        "simplified" -> Script.SIMPLIFIED
        "traditional" -> Script.TRADITIONAL
        else -> null
    }
    fun side(v: String?): SearchSide? = when (v?.trim()?.lowercase()) {
        "chinese", "zh" -> SearchSide.CHINESE
        "english", "en" -> SearchSide.ENGLISH
        else -> null
    }
    fun bool(v: String?): Boolean? = when (v?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }

    /** A restored query is line-break-normalised before use (SRCH-141). */
    fun query(v: String?): String = normaliseLineBreaks(v ?: "")

    /** SRCH-011: every line break becomes a single space. */
    fun normaliseLineBreaks(text: String): String {
        if (text.none { it == '\n' || it == '\r' || it == '\u000B' || it == '\u000C' || it == '\u0085' || it == ' ' || it == ' ' }) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when (c) {
                '\r' -> { sb.append(' '); if (i + 1 < text.length && text[i + 1] == '\n') i++ }
                '\n', '\u000B', '\u000C', '\u0085', ' ', ' ' -> sb.append(' ')
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }
}
