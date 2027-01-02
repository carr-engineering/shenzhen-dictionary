package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.storedZip

/** Where the words of a book can go (TXT-144). Quizlet has no import of files: its words are copied. */
enum class WordFormat(val label: String, private val extension: String?) {
    ANKI("Anki", "apkg"), PLECO("Pleco", "txt"), QUIZLET("Quizlet", null), SHEET("Excel", "xlsx");

    val file: Boolean get() = extension != null
    fun fileName(title: String, csv: Boolean = false): String = when (this) {
        ANKI, SHEET -> "$title." + if (csv) "csv" else extension
        else -> "$title – $label.$extension"
    }
}

/** What there is to say about a word, in the order it stands on a card or in a table. */
enum class WordField { CHARACTER, READING, MEANING, LEVEL }

enum class CardSide { FRONT, BACK, OFF }

/** [BOOK]: as the words come up in the text, so that they are learned just before they are read. */
enum class WordOrder { BOOK, USED, LEVEL, READING }

/** TXT-144: how words are exported. The last choice is kept; [sides] are for cards, [columns] for a table, both by [WordField]. */
data class ExportChoice(
    val format: WordFormat = WordFormat.ANKI,
    val sides: List<CardSide> = listOf(CardSide.FRONT, CardSide.FRONT, CardSide.BACK, CardSide.OFF),
    val columns: List<Boolean> = listOf(true, true, true, false),
    /** Tone numbers (`xi3 huan5`) in place of accents. */
    val numbers: Boolean = false,
    val order: WordOrder = WordOrder.BOOK,
    val csv: Boolean = false,
    /** Into lists of the app, and no file (TXT-144). The choices for files stay as they were. */
    val inApp: Boolean = true,
) {
    fun on(side: CardSide): List<WordField> = WordField.entries.filter { sides[it.ordinal] == side }
    val columnFields: List<WordField> get() = WordField.entries.filter { columns[it.ordinal] }

    /** A card has something on both sides, a table has a column. Pleco makes its cards itself. */
    val complete: Boolean get() = when (format) {
        WordFormat.PLECO -> true
        WordFormat.SHEET -> columnFields.isNotEmpty()
        else -> on(CardSide.FRONT).isNotEmpty() && on(CardSide.BACK).isNotEmpty()
    }

    fun with(field: WordField, side: CardSide) = copy(sides = sides.mapIndexed { i, s -> if (i == field.ordinal) side else s })
    fun with(field: WordField, shown: Boolean) = copy(columns = columns.mapIndexed { i, s -> if (i == field.ordinal) shown else s })

    /** Whether the meanings of a word with several readings may name them: not when the card asks for the reading, or leaves it out. */
    internal val namesReadings: Boolean get() = when (format) {
        WordFormat.PLECO -> true
        WordFormat.SHEET -> columns[WordField.READING.ordinal]
        else -> sides[WordField.READING.ordinal].let { it != CardSide.OFF && !(it == CardSide.BACK && sides[WordField.MEANING.ordinal] == CardSide.FRONT) }
    }

    fun encode(): String = listOf(
        format.name, sides.joinToString("") { it.name.take(1) }, columns.joinToString("") { if (it) "1" else "0" }, if (numbers) "1" else "0", order.name, if (csv) "1" else "0", if (inApp) "1" else "0",
    ).joinToString(",").lowercase()

    companion object {
        /** What [encode] wrote; anything that cannot be read is the first choice. */
        fun decode(stored: String): ExportChoice {
            val parts = stored.uppercase().split(',')
            val first = ExportChoice()
            if (parts.size !in 6..7) return first
            return ExportChoice(
                WordFormat.entries.firstOrNull { it.name == parts[0] } ?: first.format,
                parts[1].mapNotNull { c -> CardSide.entries.firstOrNull { it.name[0] == c } }.takeIf { it.size == WordField.entries.size } ?: first.sides,
                parts[2].map { it == '1' }.takeIf { it.size == WordField.entries.size } ?: first.columns,
                parts[3] == "1", WordOrder.entries.firstOrNull { it.name == parts[4] } ?: first.order, parts[5] == "1", parts.getOrNull(6) != "0",
            )
        }
    }
}

/** The words an exported file has of its own, in the language of the app: names of the columns by [WordField], and of the words outside HSK. */
class ExportNames(val columns: List<String> = listOf("Character", "Pinyin", "Meaning", "HSK level"), val sheet: String = "Words", val outside: String = "Not in HSK") {
    fun level(level: Int) = when (level) { in 1..6 -> "HSK $level"; 7 -> "HSK 7–9"; else -> outside }
}

internal object WordExport {
    private const val MEANING = 220
    const val MOST_COPIED = 1000

    /** [words] in the order they are given. A word that has several readings brings all of them, for nobody knows which one is meant. */
    fun write(choice: ExportChoice, title: String, words: List<Pair<StudyWord, WordInfo?>>, dictionary: String, now: Long, names: ExportNames = ExportNames()): ByteArray = when (choice.format) {
        WordFormat.ANKI -> AnkiDeck.write(plain(title), words.map { (word, info) -> note(word, info, choice, names) }.filter { n -> choice.on(CardSide.FRONT).any { n.has(it) } }, dictionary, now, AnkiLayout.of(choice))
        WordFormat.SHEET -> if (choice.csv) csv(choice, words, names).encodeToByteArray() else sheet(choice, words, names)
        else -> text(choice, title, words, names).encodeToByteArray()
    }

    /** [words], most used first, in another order. */
    fun ordered(words: List<StudyWord>, order: WordOrder, info: (StudyWord) -> WordInfo?): List<StudyWord> = when (order) {
        WordOrder.USED -> words
        WordOrder.BOOK -> words.sortedBy { it.place }
        WordOrder.LEVEL -> words.sortedWith(compareBy({ it.level }, { it.place }))
        WordOrder.READING -> words.map { it to info(it)?.readings?.firstOrNull()?.canonical?.let(::alphabetical) }
            .sortedWith(compareBy({ it.second == null }, { it.second?.first }, { it.second?.second }, { it.first.place })).map { it.first }
    }

    /** Syllable by syllable, then by tone, as in a dictionary: xī ān before xiān, ü after u. */
    private fun alphabetical(canonical: String): Pair<String, String> {
        val clean = canonical.lowercase().replace("u:", "v").replace("ü", "v")
        return clean.filterNot { it.isDigit() } to clean.filter { it.isDigit() }
    }

    /** What stands for [field], as plain text. */
    fun value(field: WordField, word: StudyWord, info: WordInfo?, choice: ExportChoice, names: ExportNames = ExportNames()): String {
        val readings = info?.readings.orEmpty()
        return when (field) {
            WordField.CHARACTER -> info?.headword ?: word.text
            WordField.READING -> readings.joinToString(" / ") { reading(it, choice.numbers) }
            WordField.MEANING -> readings.joinToString(" / ") { (if (readings.size > 1 && choice.namesReadings) plain(reading(it, choice.numbers)) + ": " else "") + plain(short(it.meaning)) }
            WordField.LEVEL -> names.level(word.level)
        }
    }

    private fun reading(r: WordReading, numbers: Boolean) = if (numbers) numbered(r) else r.reading
    private fun numbered(r: WordReading) = r.canonical.replace("u:", "ü")

    /** Pronunciation with accents, a space between syllables; the tone numbers are in a field of their own. */
    fun note(word: StudyWord, info: WordInfo?, choice: ExportChoice, names: ExportNames = ExportNames()): AnkiNote {
        val readings = info?.readings.orEmpty()
        val numbered = readings.joinToString(" / ", transform = ::numbered)
        val shown = readings.joinToString(" / ") { it.reading }
        return AnkiNote(
            word = html(info?.headword ?: word.text), pronunciation = html(shown), numbered = if (numbered == shown) "" else html(numbered),
            meaning = if (readings.size == 1) html(short(readings[0].meaning))
            else readings.joinToString("<br>") { (if (choice.namesReadings) "<b>" + html(reading(it, choice.numbers)) + "</b> " else "") + html(short(it.meaning)) },
            level = names.level(word.level), tag = when (word.level) { in 1..6 -> "HSK${word.level}"; 7 -> "HSK7-9"; else -> "NotInHSK" },
        )
    }

    /** Pleco reads tone numbers only and shows accents itself. */
    fun text(choice: ExportChoice, title: String, words: List<Pair<StudyWord, WordInfo?>>, names: ExportNames = ExportNames()): String = when (choice.format) {
        WordFormat.PLECO -> buildString {
            append("// ").append(plain(title)).append('\n')
            for ((word, info) in words) {
                if (info == null) { append(word.text).append('\n'); continue }
                val head = if (info.traditional == info.simplified) info.simplified else info.simplified + "[" + info.traditional + "]"
                for (r in info.readings) append(head).append('\t').append(r.canonical.replace("u:", "v").replace("ü", "v").replace(" ", "")).append('\t').append(plain(short(r.meaning))).append('\n')
            }
        }
        WordFormat.QUIZLET -> words.joinToString("\n") { (word, info) ->
            side(choice.on(CardSide.FRONT), word, info, choice, names) + "\t" + side(choice.on(CardSide.BACK), word, info, choice, names)
        }
        else -> error("no text")
    }

    /** One side of a card on a single line: `银行 yín háng: bank · HSK 2`. */
    private fun side(fields: List<WordField>, word: StudyWord, info: WordInfo?, choice: ExportChoice, names: ExportNames): String {
        // Several readings already stand before their meanings.
        val twice = WordField.MEANING in fields && info != null && info.readings.size > 1 && choice.namesReadings
        val out = StringBuilder()
        for (f in fields) {
            if (f == WordField.READING && twice) continue
            val text = plain(value(f, word, info, choice, names)).ifEmpty { continue }
            if (out.isNotEmpty()) out.append(when (f) { WordField.MEANING -> ": "; WordField.LEVEL -> " · "; else -> " " })
            out.append(text)
        }
        return out.toString()
    }

    private fun rows(choice: ExportChoice, words: List<Pair<StudyWord, WordInfo?>>, names: ExportNames): Sequence<List<String>> =
        sequenceOf(choice.columnFields.map { names.columns[it.ordinal] }) + words.asSequence().map { (word, info) -> choice.columnFields.map { plain(value(it, word, info, choice, names)) } }

    /** Commas, and quotes where a text has one itself (RFC 4180). */
    fun csv(choice: ExportChoice, words: List<Pair<StudyWord, WordInfo?>>, names: ExportNames = ExportNames()): String = buildString {
        for (row in rows(choice, words, names)) row.joinTo(this, ",", postfix = "\r\n") { if (it.any { c -> c == ',' || c == '"' }) "\"" + it.replace("\"", "\"\"") + "\"" else it }
    }

    /** The smallest workbook there is: one sheet of texts under a bold line of names that stays in view. */
    private fun sheet(choice: ExportChoice, words: List<Pair<StudyWord, WordInfo?>>, names: ExportNames): ByteArray {
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val packed = "http://schemas.openxmlformats.org/package/2006"
        val type = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        val widths = choice.columnFields.map { when (it) { WordField.CHARACTER -> 14; WordField.READING -> 22; WordField.MEANING -> 60; WordField.LEVEL -> 12 } }
        val sheet = buildString {
            append(head).append("<worksheet xmlns=\"$main\"><sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><cols>")
            widths.forEachIndexed { i, w -> append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>") }
            append("</cols><sheetData>")
            rows(choice, words, names).forEachIndexed { r, row ->
                append("<row r=\"").append(r + 1).append("\">")
                row.forEachIndexed { c, text -> append("<c r=\"").append('A' + c).append(r + 1).append(if (r == 0) "\" s=\"1\"" else "\"").append(" t=\"inlineStr\"><is><t>").append(html(text)).append("</t></is></c>") }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }
        return storedZip(
            listOf(
                "[Content_Types].xml" to "$head<Types xmlns=\"$packed/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$type.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"$type.worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$type.styles+xml\"/></Types>",
                "_rels/.rels" to "$head<Relationships xmlns=\"$packed/relationships\"><Relationship Id=\"rId1\" Type=\"$office/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
                "xl/workbook.xml" to "$head<workbook xmlns=\"$main\" xmlns:r=\"$office\"><sheets><sheet name=\"${html(names.sheet)}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels" to "$head<Relationships xmlns=\"$packed/relationships\"><Relationship Id=\"rId1\" Type=\"$office/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"$office/styles\" Target=\"styles.xml\"/></Relationships>",
                "xl/styles.xml" to "$head<styleSheet xmlns=\"$main\"><fonts count=\"2\"><font><sz val=\"12\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"12\"/><name val=\"Calibri\"/></font></fonts>" +
                    "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
                    "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs></styleSheet>",
                "xl/worksheets/sheet1.xml" to sheet,
            ).map { (name, text) -> name to text.encodeToByteArray() },
        )
    }

    private fun plain(s: String) = s.map { if (it < ' ') ' ' else it }.joinToString("").trim()
    private fun html(s: String) = plain(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    /** Whole meanings, as many as fit. */
    private fun short(s: String): String {
        if (s.length <= MEANING) return s
        val cut = s.lastIndexOf("; ", MEANING)
        return if (cut > 0) s.substring(0, cut) else s.take(MEANING) + "…"
    }
}
