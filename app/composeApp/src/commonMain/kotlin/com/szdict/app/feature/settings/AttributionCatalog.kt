package com.szdict.app.feature.settings

import com.szdict.app.AppPlatform
import com.szdict.core.api.SourceInfo

internal data class CreditLink(val label: String, val url: String)

/**
 * One credited data source, model or engine (SET-040). [role] and [licence] are English string
 * keys (translated through `AppStrings`); [name] is a proper noun and stays as is. [match] lists
 * lowercase fragments of the dataset's `sources` names (SET-042) this credit describes, so the
 * card can show the exact version the installed dataset was built from.
 */
internal data class Credit(
    val name: String,
    val role: String,
    val licence: String,
    val links: List<CreditLink>,
    val match: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
    /** The apps that ship it; the attribution page lists only what the running app contains. */
    val platforms: Set<AppPlatform> = ALL_PLATFORMS,
)

internal data class LibraryCredit(
    val name: String,
    val version: String,
    val role: String,
    val licence: String,
    val url: String,
    val platforms: Set<AppPlatform> = ALL_PLATFORMS,
)

private val ALL_PLATFORMS: Set<AppPlatform> = AppPlatform.entries.toSet()

/** A credit joined with the version record of the installed dataset, when it has one. */
internal data class ResolvedCredit(val credit: Credit, val version: String, val date: String)

internal const val AttributionIntro =
    "This app combines independently licensed dictionaries, word lists, example sentences, recordings, stroke data and recognition models. Each keeps its own licence; the app's own code is Apache-2.0."

private const val CANTONESE_COUNTS = "Cantonese frequency counts and word pairs"

internal val DataSourceCredits: List<Credit> = listOf(
    Credit(
        "CC-CEDICT", "Mandarin headwords, Pinyin, English definitions, variants and notes", "CC BY-SA 4.0",
        listOf(CreditLink("MDBG / CC-CEDICT", "https://www.mdbg.net/chinese/dictionary?page=cc-cedict")),
        match = listOf("cc-cedict"), exclude = listOf("cantonese"),
    ),
    Credit(
        "CC-Canto", "Cantonese readings and definitions", "CC BY-SA 3.0",
        listOf(CreditLink("CC-Canto", "https://cccanto.org")),
        match = listOf("cc-canto", "cc-cedict cantonese"),
    ),
    Credit(
        "FrequencyWords", "Word frequency for ranking and segmentation (OpenSubtitles 2018 via OPUS)", "CC BY-SA 4.0",
        listOf(CreditLink("FrequencyWords", "https://github.com/hermitdave/FrequencyWords"), CreditLink("OPUS", "https://opus.nlpl.eu/")),
        match = listOf("frequencywords"),
    ),
    Credit(
        "HSK syllabus vocabulary parser",
        "HSK word levels, parts of speech, word-to-entry links and character levels from the HSK 3.0 (2026 update) syllabus of Chinese Testing International, plus definitions for the few HSK words CC-CEDICT lacks. Only facts are stored; the official syllabus is not redistributed.",
        "Code: MIT; data and patch entries: CC BY-SA 4.0",
        listOf(CreditLink("hsk-syllabus-vocabulary-parser", "https://github.com/Punpuf/hsk-syllabus-vocabulary-parser")),
        match = listOf("hsk syllabus"),
    ),
    Credit(
        "Unicode Unihan Database", "Fallback definitions and readings for characters with no dictionary entry", "Unicode License v3",
        listOf(CreditLink("Unihan", "https://www.unicode.org/charts/unihan.html"), CreditLink("Unicode License v3", "https://www.unicode.org/license.txt")),
        match = listOf("unihan"),
    ),
    Credit(
        "Unicode Character Database", "Maps radical forms to unified ideographs in character decomposition", "Unicode License v3",
        listOf(CreditLink("UCD", "https://www.unicode.org/ucd/"), CreditLink("Unicode License v3", "https://www.unicode.org/license.txt")),
        match = listOf("ucd ", "equivalentunifiedideograph", "cjkradicals"),
    ),
    Credit(
        "BabelStone IDS", "Character decomposition", "Free to use; credited by choice",
        listOf(CreditLink("BabelStone IDS", "https://www.babelstone.co.uk/CJK/IDS.HTML")),
        match = listOf("babelstone"),
    ),
    Credit(
        "Tatoeba", "Mandarin and Cantonese example sentences with English translations", "CC BY 2.0 FR",
        listOf(CreditLink("Tatoeba", "https://tatoeba.org"), CreditLink("Tatoeba Challenge", "https://github.com/Helsinki-NLP/Tatoeba-Challenge")),
        match = listOf("tatoeba"),
    ),
    Credit(
        "AllSet Learning Chinese Grammar Wiki", "Mandarin grammar lessons (adapted; every lesson names its source)", "CC BY-NC-SA 3.0",
        listOf(CreditLink("Chinese Grammar Wiki", "https://resources.allsetlearning.com/chinese/grammar/")),
    ),
    Credit(
        "Open-access grammar articles and courses", "Mandarin grammar lessons adapted from MIT OpenCourseWare, Everflow Mandarin, Wikipedia and linguistics journals; every lesson names its source and licence",
        "CC BY 4.0; CC BY-SA 4.0; CC BY-NC-SA 4.0",
        listOf(CreditLink("MIT OpenCourseWare", "https://ocw.mit.edu/courses/res-21g-003-learning-chinese-a-foundation-course-in-mandarin-spring-2011/"), CreditLink("Everflow Mandarin", "https://www.colorado.edu/project/everflowmandarin/")),
    ),
    Credit(
        "African Storybook Project", "Six illustrated stories in the library: 指蜜鸟的复仇. The last page of the book names their authors, illustrators and translator", "CC BY 3.0",
        listOf(CreditLink("African Storybook", "https://africanstorybook.org"), CreditLink("Global ASP", "https://github.com/global-asp/global-asp")),
    ),
    Credit(
        "Chinese Wikisource", "The texts of 落花生, 一件小事 and 呼蘭河傳 in the library", "Public domain; Wikisource edition CC BY-SA 4.0",
        listOf(CreditLink("落花生", "https://zh.wikisource.org/wiki/落花生_(許地山)"), CreditLink("一件小事", "https://zh.wikisource.org/wiki/一件小事"), CreditLink("呼蘭河傳", "https://zh.wikisource.org/wiki/呼蘭河傳")),
    ),
    Credit(
        "Wikimedia projects, Project Gutenberg, Tatoeba and g2pM", "Texts that the app's model for choosing the right word in a sentence learned from", "CC BY-SA 4.0; CC BY 2.0 FR (Tatoeba); Apache-2.0 (g2pM); public domain (Project Gutenberg)",
        listOf(
            CreditLink("Wikimedia", "https://www.wikimedia.org"), CreditLink("Project Gutenberg", "https://www.gutenberg.org"),
            CreditLink("Tatoeba", "https://tatoeba.org"), CreditLink("g2pM", "https://github.com/kakaobrain/g2pM"),
        ),
    ),
    Credit(
        "OpenCC", "Simplified and Traditional Chinese conversion data", "Apache-2.0",
        listOf(CreditLink("OpenCC", "https://github.com/BYVoid/OpenCC")),
        match = listOf("opencc"),
    ),
    Credit(
        "audio-cmn", "Recorded syllable and word pronunciations", "CC BY-SA",
        listOf(CreditLink("audio-cmn", "https://github.com/hugolpz/audio-cmn")),
        match = listOf("audio-cmn"),
    ),
    Credit(
        "hanzi-writer-data", "Stroke outlines, stroke order and medians", "MIT; Arphic Public License",
        listOf(CreditLink("hanzi-writer-data", "https://github.com/chanind/hanzi-writer-data")),
        match = listOf("hanzi-writer"),
    ),
    Credit(
        "Make Me a Hanzi", "Alternative character decompositions", "LGPL-3.0",
        listOf(CreditLink("Make Me a Hanzi", "https://github.com/skishore/makemeahanzi")),
        match = listOf("make me a hanzi", "makemeahanzi"),
    ),
    Credit(
        "libime language model", "Mandarin word pairs and triples for multi-word search combinations", "LGPL-2.1-or-later",
        listOf(CreditLink("libime", "https://github.com/fcitx/libime")),
        match = listOf("libime"),
    ),
    Credit(
        "OpenSubtitles 2018 (OPUS)", "Spoken Mandarin word sequences for multi-word search combinations",
        "Free to use with a link to opensubtitles.org and a citation of P. Lison and J. Tiedemann, 2016, OpenSubtitles2016: Extracting Large Parallel Corpora from Movie and TV Subtitles (LREC 2016)",
        listOf(CreditLink("OpenSubtitles", "http://www.opensubtitles.org/"), CreditLink("OPUS", "https://opus.nlpl.eu/")),
    ),
    Credit(
        "rime-cantonese", "Cantonese frequency table and language model", "CC BY 4.0",
        listOf(CreditLink("rime-cantonese", "https://github.com/rime/rime-cantonese")),
        match = listOf("rime-cantonese", "essay-cantonese"),
    ),
    Credit("HKCanCor", CANTONESE_COUNTS, "CC BY 4.0", listOf(CreditLink("HKCanCor", "https://github.com/fcbond/hkcancor")), match = listOf("hkcancor")),
    Credit(
        "Common Voice Cantonese", CANTONESE_COUNTS, "CC0",
        listOf(CreditLink("Common Voice", "https://commonvoice.mozilla.org")), match = listOf("common voice"),
    ),
    Credit(
        "UD_Cantonese-HK", CANTONESE_COUNTS, "CC BY-SA 4.0",
        listOf(CreditLink("Universal Dependencies", "https://universaldependencies.org/treebanks/yue_hk/")), match = listOf("ud_cantonese"),
    ),
    Credit(
        "Cantonese Wikipedia", CANTONESE_COUNTS, "CC BY-SA 4.0",
        listOf(CreditLink("zh-yue.wikipedia.org", "https://zh-yue.wikipedia.org")), match = listOf("wikipedia"),
    ),
)

internal val ModelCredits: List<Credit> = listOf(
    Credit(
        "Word choice model", "Picks the reading of a Mandarin word from its sentence; trained for SZ Dict on text of Wikipedia and its sister projects and of Project Gutenberg, with MacBERT as the teacher", "Texts: CC BY-SA and public domain; MacBERT: Apache-2.0",
        listOf(CreditLink("Chinese Wikipedia", "https://zh.wikipedia.org/"), CreditLink("MacBERT", "https://github.com/ymcui/MacBERT")),
    ),
    Credit(
        "NeuTTS Mini 1", "Voices that read books aloud on Android and iOS, in a version changed for SZ Dict (© Neuphonic Limited)", "NeuTTS Open License 1.1",
        listOf(CreditLink("NeuTTS", "https://github.com/neuphonic/neutts"), CreditLink("Model", "https://huggingface.co/neuphonic/neutts-mini-1")),
        platforms = setOf(AppPlatform.ANDROID, AppPlatform.IOS),
    ),
    Credit(
        "XLS-R", "Speech model by Meta that the pronunciation scorer of SZ Dict was trained from", "Apache-2.0",
        listOf(CreditLink("Model", "https://huggingface.co/facebook/wav2vec2-xls-r-300m")),
        platforms = setOf(AppPlatform.ANDROID, AppPlatform.IOS),
    ),
    // iOS transcribes with the system's on-device speech models; only Android ships these.
    Credit(
        "sherpa-onnx", "Voice recognition runtime", "Apache-2.0", listOf(CreditLink("sherpa-onnx", "https://github.com/k2-fsa/sherpa-onnx")),
        platforms = setOf(AppPlatform.ANDROID),
    ),
    Credit(
        "ONNX Runtime", "Inference runtime for voice recognition and text recognition", "MIT",
        listOf(CreditLink("ONNX Runtime", "https://github.com/microsoft/onnxruntime")), platforms = setOf(AppPlatform.ANDROID),
    ),
    Credit(
        "ONNX Runtime", "Inference runtime for text recognition", "MIT",
        listOf(CreditLink("ONNX Runtime", "https://github.com/microsoft/onnxruntime")), platforms = setOf(AppPlatform.IOS, AppPlatform.WEB),
    ),
    Credit(
        "Streaming Paraformer (Mandarin / English)", "Voice recognition model", "Apache-2.0",
        listOf(
            CreditLink("ONNX model", "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-paraformer-bilingual-zh-en"),
            CreditLink("ModelScope", "https://modelscope.cn/models/damo/speech_paraformer_asr_nat-zh-cn-16k-common-vocab8404-online"),
        ),
        platforms = setOf(AppPlatform.ANDROID),
    ),
    Credit(
        "PP-OCR (PaddleOCR)",
        "Text recognition models on Android, iOS and Web: PP-OCRv4 text detector, PP-OCRv6 recogniser (weights stored as 16-bit floats) and text-line orientation classifier (© PaddlePaddle Authors; ONNX files from RapidOCR)",
        "Apache-2.0",
        listOf(CreditLink("PaddleOCR", "https://github.com/PaddlePaddle/PaddleOCR"), CreditLink("RapidOCR", "https://github.com/RapidAI/RapidOCR")),
    ),
    // The handwriting model is Google's, taken from ML Kit's own download (recognition/tools/fetch_models.sh).
    Credit(
        "ML Kit Digital Ink Recognition (Chinese)",
        "Handwriting recognition model on Android, iOS and Web: the Chinese model of ML Kit Digital Ink Recognition (© Google), run on the device rather than through the ML Kit SDK",
        "Google ML Kit terms",
        listOf(
            CreditLink("ML Kit Digital Ink Recognition", "https://developers.google.com/ml-kit/vision/digital-ink-recognition"),
            CreditLink("ML Kit terms", "https://developers.google.com/ml-kit/terms"),
        ),
    ),
    Credit("LiteRT", "On-device runtime for handwriting recognition", "Apache-2.0", listOf(CreditLink("LiteRT", "https://github.com/google-ai-edge/LiteRT")), platforms = AppPlatform.entries.toSet() - AppPlatform.ANDROID),
    Credit("opencc-kmp", "Simplified and Traditional Chinese conversion engine", "Apache-2.0", emptyList()),
)

internal val LibraryCredits: List<LibraryCredit> = listOf(
    LibraryCredit("Compose Multiplatform", "1.11.1", "Shared UI runtime, Foundation, Material 3, resources, and icons", "Apache-2.0", "https://github.com/JetBrains/compose-multiplatform"),
    LibraryCredit("Compose UI BackHandler", "1.11.1", "Platform-neutral back-event handling", "Apache-2.0", "https://github.com/JetBrains/compose-multiplatform"),
    LibraryCredit("Kotlin", "2.4.0", "Application language and standard library", "Apache-2.0", "https://github.com/JetBrains/kotlin"),
    LibraryCredit("kotlinx.coroutines", "1.10.2", "Structured concurrency, cancellation, and state flows", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    LibraryCredit("kotlinx.serialization", "1.9.0", "JSON decoding for packaged dictionary assets", "Apache-2.0", "https://github.com/Kotlin/kotlinx.serialization"),
    LibraryCredit("AndroidX SQLite (bundled)", "2.7.1", "Read-only access to the dictionary datasets", "Apache-2.0; SQLite: public domain", "https://developer.android.com/jetpack/androidx/releases/sqlite"),
    LibraryCredit("AndroidX Activity Compose", "1.12.2", "Android activity and Compose integration", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/activity"),
    LibraryCredit("AndroidX DataStore Preferences", "1.2.1", "Persistent app settings", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/datastore"),
    LibraryCredit("AndroidX Glance", "1.1.1", "Home screen widgets", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/glance"),
    LibraryCredit("LiteRT", "1.4.2", "On-device runtime for handwriting recognition", "Apache-2.0", "https://github.com/google-ai-edge/LiteRT", AppPlatform.entries.toSet() - AppPlatform.ANDROID),
    LibraryCredit("ONNX Runtime", "1.24.3", "Text and handwriting recognition runtime of the Android app", "MIT", "https://github.com/microsoft/onnxruntime", setOf(AppPlatform.ANDROID)),
    LibraryCredit("ONNX Runtime QNN", "2.9.0", "Text detection on Qualcomm processors (Android app from Google Play, Qualcomm phones only)", "MIT", "https://github.com/onnxruntime/onnxruntime-qnn", setOf(AppPlatform.ANDROID)),
    LibraryCredit("Qualcomm AI Runtime", "2.53.0", "NPU and GPU libraries (© Qualcomm Technologies, Inc.; Qualcomm phones only)", "Qualcomm AI Stack License", "https://repo1.maven.org/maven2/com/qualcomm/qti/qnn-runtime/", setOf(AppPlatform.ANDROID)),
    LibraryCredit("ONNX Runtime", "1.28.2", "Text recognition runtime of the iOS app", "MIT", "https://github.com/microsoft/onnxruntime", setOf(AppPlatform.IOS)),
    LibraryCredit("ONNX Runtime Web", "1.31.1", "Text recognition runtime of the web app", "MIT", "https://github.com/microsoft/onnxruntime", setOf(AppPlatform.WEB)),
    LibraryCredit("Source Sans 3", "3.052", "Typeface for English, Pinyin and Jyutping (© Adobe; on iOS and Android with rare characters added, renamed)", "SIL OFL 1.1", "https://github.com/adobe-fonts/source-sans"),
    LibraryCredit("Noto Sans CJK", "2.004", "Chinese typeface of the web app", "SIL OFL 1.1", "https://github.com/notofonts/noto-cjk"),
    LibraryCredit("Plangothic", "2.9.5795", "Rare Chinese characters in the web, iOS and Android apps (subset, renamed)", "SIL OFL 1.1", "https://github.com/Fitzgerald-Porthmouth-Koenigsegg/Plangothic_Project"),
)

/**
 * Joins the static credits with the installed dataset's `sources` record (SET-042). Dataset
 * sources no credit describes are appended as their own cards, so nothing bundled goes uncredited.
 */
internal fun resolveCredits(credits: List<Credit>, sources: List<SourceInfo>): List<ResolvedCredit> {
    val used = HashSet<SourceInfo>()
    val resolved = credits.map { credit ->
        val source = sources.firstOrNull { source ->
            val name = source.name.lowercase()
            credit.match.any { it in name } && credit.exclude.none { it in name }
        }
        if (source != null) used += source
        ResolvedCredit(credit, source?.version.orEmpty(), source?.date.orEmpty())
    }
    val extra = sources.filter { it !in used && resolved.none { r -> r.credit.name.equals(it.name, ignoreCase = true) } }.map {
        ResolvedCredit(
            Credit(it.name, it.role, it.licence, if (it.url.isBlank()) emptyList() else listOf(CreditLink(it.name, it.url))),
            it.version, it.date,
        )
    }
    return resolved + extra
}
