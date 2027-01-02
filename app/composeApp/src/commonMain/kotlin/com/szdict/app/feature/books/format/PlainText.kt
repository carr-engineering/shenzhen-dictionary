package com.szdict.app.feature.books.format

/**
 * Reads plain text (TXT-111): the header and marks of Project Gutenberg, paragraphs out of hard-wrapped lines,
 * and chapters from what their titles look like. A title that is missed stays in the text.
 */
internal object PlainText {
    private const val NUM = "[0-9０-９〇○◯Ｏ零一二三四五六七八九十百千兩两廿卅]+"
    private const val ROMAN = "(?=[MDCLXVI])M*(?:CM|CD|D?C{0,3})(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})"
    private val NUMBERED = Regex("^第\\s*($NUM)\\s*([回章節节篇折齣則则卷部集])(.*)$")
    private val CHINESE_TITLE = Regex("^(卷\\s*$NUM(?=\\s|$)|楔子|序幕?$|自序$|小引$|引子$|前言$|後記$|后记$|附錄|附录|尾聲$|尾声$|${NUM}章$)")
    /** Case matters for a bare Roman numeral: `I` alone on a line is a chapter, `mix` is a word. */
    private val ENGLISH_TITLE = Regex(
        "^(?:(?i:chapter|letter|stave|act|scene|canto|adventure|part|book|volume)\\s+(?i:the\\s+)?(?:(?i:$ROMAN)|\\d+|(?i:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|first|second|third|last))\\b\\.?.{0,70}" +
            "|(?:$ROMAN)\\.?|(?:$ROMAN)\\.\\s+[A-Z“\"].{0,70}|(?i:prologue|epilogue|preface|introduction|conclusion|appendix|etymology|extracts|dedication)\\b[^.!?]{0,30}\\.?)$",
    )
    private val BARE_NUMBER = Regex("^(?:(?i:chapter|letter|act|scene|book|part|stave)\\s+\\S+|$ROMAN)\\.?$")
    private val SENTENCE_END = Regex("[。，；：！？」』”,;．]$")
    private val START = Regex("\\*\\*\\* ?START OF.*\\*\\*\\*")
    private val END = Regex("\\*\\*\\* ?END OF")
    private val CONTENTS = Regex("^\\s*(contents|table of contents|目錄|目录|目次)\\.?:?\\s*$", RegexOption.IGNORE_CASE)
    private val CREDITS = Regex("\\s*(Produced by|Language:|E-text prepared).*")
    private val ILLUSTRATION = Regex("\\[Illustration(?:[^\\[\\]]|\\[[^\\]]*])*]")

    fun read(source: String, fileName: String): BookContent {
        // A search for a pattern costs far more than one for its fixed part, and a novel has millions of characters.
        val text = (if ('\r' in source) source.replace("\r\n", "\n").replace('\r', '\n') else source).let { if ('\uFEFF' in it) it.replace("\uFEFF", "") else it }
        val start = if ("START OF" in text) START.find(text) else null
        var title = ""
        var author = ""
        val body = if (start != null) {
            val header = text.substring(0, start.range.first)
            fun field(name: String) = Regex("^$name:[ \\t]*(.+(?:\\n {3,}\\S.*)*)", RegexOption.MULTILINE).find(header)?.groupValues?.get(1)?.clean().orEmpty()
            title = field("Title")
            author = field("Author")
            text.substring(start.range.last + 1, END.find(text, start.range.last)?.range?.first ?: text.length)
        } else text
        val chinese = looksChinese(body.take(40_000))
        val pictures = if ("[Illustration" !in body) body else body.replace(ILLUSTRATION) { m ->
            // The first title of a chapter may be printed into the picture above it.
            val last = m.value.removeSuffix("]").substringAfterLast('\n').trim().trim('[', ']', '_')
            if (BARE_NUMBER.matches(last)) "\n\n$last\n\n" else ""
        }
        val lines = (if ("分解。第" in pictures) pictures.replace(GLUED_TITLE, "\n\n") else pictures).split('\n').map { it.trimEnd() }.filterNot(::isCredit).map { l ->
            if (isStrayTag(l) || isUnderline(l) || chinese && isPageNumber(l)) "" else l
        }.let { if (chinese) unwrapped(it) else it }
        if (lines.all { it.isBlank() }) throw BookException(BookProblem.EMPTY)
        val headings = if (chinese) chineseHeadings(lines) else englishHeadings(lines)
        val chapters = chapters(lines, headings, chinese)
        if (title.isEmpty()) title = fileName.substringBeforeLast('.').replace('_', ' ').trim()
        return BookContent(title, author, chapters.chapters, contents = chapters.contents)
    }

    /** `…且聽下回分解。第三回 …`: the next title on the last line of a chapter. */
    private val GLUED_TITLE = Regex("(?<=分解。)(?=第$NUM[回章][\\s\u00A0\u3000])")
    private val STRAY_TAG = Regex("^\\s*</?[a-z]+>?\\s*$|^/p$")
    private val UNDERLINE = Regex("^\\s*[-=＝─—_]{12,}\\s*$")
    private val PAGE_NUMBER = Regex("^[\\s\u3000]{8,}$NUM$|^\\s{4,}\\d{1,3}$")

    // Asked of every line: the pattern only decides about lines that can match at all.
    private fun first(l: String): Char { for (c in l) if (!c.isWhitespace()) return c; return ' ' }
    private fun isCredit(l: String) = first(l) in "PLE" && CREDITS.matches(l)
    private fun isStrayTag(l: String) = (first(l) == '<' || l == "/p") && STRAY_TAG.matches(l)
    private fun isUnderline(l: String) = l.length >= 12 && first(l) in "-=＝─—_" && UNDERLINE.matches(l)
    private fun isPageNumber(l: String) = l.length >= 5 && l[0].isWhitespace() && isNumeral(l.last()) && PAGE_NUMBER.matches(l)
    private fun isNumeral(c: Char) = c in '0'..'9' || c in '０'..'９' || c in "〇○◯Ｏ零一二三四五六七八九十百千兩两廿卅"

    /** Some files have a blank line after every printed line. A full line that stops in the middle of a sentence goes on. */
    private fun unwrapped(lines: List<String>): List<String> {
        val single = lines.indices.filter { lines[it].isNotBlank() && lines.blank(it - 1) && lines.blank(it + 1) }
        val lengths = single.map { lines[it].trim().length }.sorted()
        if (single.size < 40 || single.size < lines.count { it.isNotBlank() } * 0.6) return lines
        val full = lengths[(lengths.size * 0.8).toInt()]
        fun open(l: String) = l.trim().let { it.length >= full - 4 && it.length <= full + 4 && it.last() !in "。！？!?」”』…" }
        if (full > 60 || single.count { open(lines[it]) } < single.size / 4) return lines
        val out = ArrayList<String>()
        var lineWasOpen = false
        for (l in lines) {
            if (l.isBlank()) { out += l; continue }
            val before = out.indexOfLast { it.isNotBlank() }
            if (before >= 0 && lineWasOpen) out[before] = out[before] + l.trim() else out += l
            lineWasOpen = open(l)
        }
        return out
    }

    /** [skip]: lines after the title that belong to it. */
    private class Heading(val line: Int, val title: String, val short: Boolean = false, val skip: Int = 0, val listed: Boolean = false)

    private fun List<String>.blank(i: Int) = i < 0 || i >= size || this[i].isBlank()

    /** The titles of a printed contents list, and the line after it. */
    private fun contentsList(lines: List<String>): Pair<List<String>, Int> {
        for (i in 0 until minOf(400, lines.size)) {
            if (first(lines[i]) !in "cCtT目" || !CONTENTS.matches(lines[i])) continue
            val titles = ArrayList<String>()
            var j = i + 1
            var gap = 0
            while (j < lines.size && gap < 3 && titles.size < 300) {
                val x = lines[j].trim()
                // The first title again, or a full paragraph: the text has begun.
                if (titles.isNotEmpty() && x == titles[0]) return titles to j
                if (x.length > 90) return emptyList<String>() to 0
                if (x.isNotEmpty()) { titles += x; gap = 0 } else gap++
                j++
            }
            return titles to j
        }
        return emptyList<String>() to 0
    }

    private fun chineseHeadings(lines: List<String>): List<Heading> {
        val (_, from) = contentsList(lines)
        val out = ArrayList<Heading>()
        var last = 0
        for (i in from until lines.size) {
            val x = lines[i].trim()
            if (x.isEmpty() || x.length > 60) continue
            val m = if (x[0] == '第') NUMBERED.matchEntire(x) else null
            if (m != null) {
                val n = number(m.groupValues[1])
                val rest = m.groupValues[3]
                val apart = rest.isEmpty() || rest[0].isWhitespace() || rest[0] in "：:.、《「"
                val volume = m.groupValues[2] in "卷部集"
                val inOrder = n == 1 || volume || n in last + 1..last + 3
                if ((apart || (lines.blank(i - 1) && x.length <= 16)) && x.last() !in "。，" && inOrder) {
                    var title = x
                    var skip = 0
                    if (rest.isEmpty()) for (j in i + 1 until minOf(i + 5, lines.size)) {
                        val y = lines[j].trim()
                        if (y.isEmpty() || y.all { it in "-—=＝─" }) continue
                        if (y.length <= 30 && !SENTENCE_END.containsMatchIn(y) && lines.blank(j + 1)) { title += " $y"; skip = j - i }
                        break
                    }
                    out += Heading(i, title, skip = skip)
                    if (!volume) last = n
                }
            } else if (lines.blank(i - 1) && x.length <= 24 && (x[0] in "卷楔序自小引前後后附尾" || isNumeral(x[0])) && CHINESE_TITLE.containsMatchIn(x) && !SENTENCE_END.containsMatchIn(x)) out += Heading(i, x)
        }
        // Collections have story titles without numbers: short lines alone, set further left than the text.
        // Added up once: a novel can have thousands of titles.
        val before = IntArray(lines.size + 1)
        for (i in lines.indices) before[i + 1] = before[i] + lines[i].length
        val total = before[lines.size]
        val at = listOf(0) + out.map { before[it.line] } + total
        if (out.size < 3 || at.zipWithNext { a, b -> b - a }.max() > total / 4) {
            val seen = out.flatMapTo(HashSet()) { it.line..it.line + it.skip }
            val indent = usualIndent(lines)
            for (i in from until lines.size) {
                val raw = lines[i]
                val x = raw.trim()
                if (i in seen || x.isEmpty() || x.length > 16 || x.none { isHan(it) || it in "ＱQ" }) continue
                val afterDate = i > 0 && lines[i - 1].startsWith("\u3000".repeat(6))
                if (!lines.blank(i - 1) && !afterDate) continue
                if (NOT_TITLE.containsMatchIn(x)) continue
                if (indent > 0 && raw.length - raw.trimStart().length >= indent) continue
                if (indent == 0 && !(lines.blank(i - 1) && lines.blank(i - 2)) && !afterDate && !lines.blank(i + 1)) continue
                out += Heading(i, x, short = true)
            }
            out.sortBy { it.line }
        }
        return out
    }

    private val NOT_TITLE = Regex("[。！？!?；;，,：:︰」”’…、]|[年月日]$|完[)）]?$|^[-—＊*（(〔\\[]")

    private fun usualIndent(lines: List<String>): Int =
        lines.filter { it.trim().length > 25 }.groupingBy { it.length - it.trimStart().length }.eachCount().maxByOrNull { it.value }?.key ?: 0

    private fun englishHeadings(lines: List<String>): List<Heading> {
        val (listed, from) = contentsList(lines)
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val known = listed.mapTo(HashSet(), ::norm)
        known += listed.map { norm(it.replace(Regex("^(?:$ROMAN|(?i:chapter)\\s+\\S+|\\d+)[.\\s]+"), "")) }.filter { it.length > 3 }
        val out = ArrayList<Heading>()
        for (i in from until lines.size) {
            val x = lines[i].trim()
            if (x.isEmpty() || x.length > 90 || !lines.blank(i - 1)) continue
            val inList = norm(x) in known
            val rule = ENGLISH_TITLE.matches(x)
            if (!rule && !inList) continue
            // A paragraph that happens to begin like a title goes on in the next line.
            if (rule && !inList && !lines.blank(i + 1) && !BARE_NUMBER.matches(x) && !(lines.blank(i + 2) && x == x.uppercase())) continue
            var title = x
            var skip = 0
            if (BARE_NUMBER.matches(x)) {
                val j = if (lines.blank(i + 1)) i + 2 else i + 1
                val y = lines.getOrNull(j)?.trim().orEmpty()
                val isTitle = y.isNotEmpty() && y.length <= 70 && lines.blank(j + 1) && (j == i + 1 || y == y.uppercase() || norm(y) in known || norm("$x$y") in known) && y.last() !in ",;"
                if (isTitle && y.any { it.isLetter() }) { title = "$x $y"; skip = j - i }
            }
            out += Heading(i, title, skip = skip, listed = inList && !rule)
        }
        // Titles of letters and diaries come again and again; numbered chapters say more.
        val repeated = out.filter { it.listed }.groupingBy { norm(it.title) }.eachCount()
        return if (out.count { !it.listed } >= 5) out.filterNot { it.listed } else out.filterNot { it.listed && (repeated[norm(it.title)] ?: 0) > 2 }
    }

    private val OVER = Regex("^(?i:book|part|volume)")
    private val OVER_ANY = Regex("^(?i:book|part|volume)|^第.*[卷部集]|^卷")
    /** A title over several chapters. */
    private val VOLUME = Regex("^(?i:book|part|volume)\\b|^第[^回章節节\\s]{1,8}[卷部集]|^卷")

    private fun chapters(lines: List<String>, headings: List<Heading>, chinese: Boolean): Divided {
        val kept = ArrayList<Heading>()
        var carried: String? = null
        headings.forEachIndexed { n, h ->
            val end = headings.getOrNull(n + 1)?.line ?: lines.size
            val size = (h.line + 1 + h.skip until end).sumOf { lines[it].trim().length }
            if (h.short && size < 150 || h.listed && size < 200) return@forEachIndexed
            // `I. A SCANDAL IN BOHEMIA`, then `I.`: the title belongs to the part after it.
            if (size < 20 && n < headings.lastIndex && BARE_NUMBER.matches(headings[n + 1].title) && !BARE_NUMBER.matches(h.title) && !OVER.containsMatchIn(h.title)) {
                carried = h.title
                return@forEachIndexed
            }
            if (size < 20 && n < headings.lastIndex && !OVER_ANY.containsMatchIn(h.title)) return@forEachIndexed
            if (kept.lastOrNull()?.title == h.title) return@forEachIndexed
            kept += carried?.let { Heading(h.line, "$it ${h.title}", skip = h.skip) } ?: h
            carried = null
        }
        val blocks = ArrayList<Block>()
        val points = ArrayList<Point>()
        fun add(from: Int, to: Int) { blocks += paragraphs(lines.subList(from, to), chinese) }
        add(0, kept.firstOrNull()?.line ?: lines.size)
        kept.forEachIndexed { n, h ->
            val title = plain(h.title).copy(spans = emptyList())
            points += Point(blocks.size, title.text, if (VOLUME.containsMatchIn(title.text)) 0 else 1)
            blocks += Block.Heading(2, title)
            add(h.line + 1 + h.skip, kept.getOrNull(n + 1)?.line ?: lines.size)
        }
        return divide(blocks, points, listOf(0), null)
    }

    /**
     * Joins hard-wrapped lines. Files differ: a blank line between paragraphs, an indented first line, or one line per
     * paragraph; a group of short lines is verse and keeps its breaks.
     */
    private fun paragraphs(lines: List<String>, chinese: Boolean): List<Block> {
        val out = ArrayList<Block>()
        val long = lines.filter { it.isNotBlank() }.map { it.trim().length }
        if (long.isEmpty()) return out
        val wrap = long.sorted()[(long.size * 0.9).toInt().coerceAtMost(long.lastIndex)]
        // Lines of very different, large lengths were never wrapped.
        val onePerLine = wrap > (if (chinese) 60 else 120)
        var group = ArrayList<String>()
        fun flush() {
            if (group.isEmpty()) return
            val g = group
            group = ArrayList()
            val texts = g.map { it.trim() }
            val verse = g.size > 1 && if (chinese) texts.all { it.length <= minOf(24, wrap * 2 / 3) } else texts.dropLast(1).all { it.length < wrap * 3 / 4 } && g.all { it.startsWith(" ") }
            if (verse) { out += Block.Paragraph(BookText(texts.joinToString("\n")), verse = true); return }
            var current = StringBuilder()
            fun end() { if (current.isNotBlank()) current.toString().trim().let { out += Block.Paragraph(plain(it), centered = isDivider(it)) }; current = StringBuilder() }
            texts.forEachIndexed { i, t ->
                val indented = g[i].startsWith("\u3000") || (g[i].startsWith("  ") && !(g.getOrNull(i - 1)?.startsWith("  ") ?: false))
                if (i > 0 && (onePerLine || indented)) end()
                if (current.isNotEmpty() && !(isWide(current.last()) && isWide(t[0])) && !current.endsWith("--")) current.append(' ')
                current.append(t)
            }
            end()
        }
        for (l in lines) if (l.isBlank()) flush() else group += l
        flush()
        return out
    }

    private val EMPHASIS = Regex("(?<![\\w_])_([^_\\n]{1,300})_(?![\\w_])")

    /** Project Gutenberg writes italics as `_word_`. */
    private fun plain(text: String): BookText {
        if ('_' !in text) return BookText(text)
        // Italics over several paragraphs open in one and close in another.
        if (text.count { it == '_' } == 1) return BookText(text.replace("_", ""), listOf(StyleSpan(0, text.length - 1, TextStyleKind.ITALIC)))
        val out = StringBuilder()
        val spans = ArrayList<StyleSpan>()
        var at = 0
        for (m in EMPHASIS.findAll(text)) {
            out.append(text, at, m.range.first)
            val from = out.length
            out.append(m.groupValues[1])
            spans += StyleSpan(from, out.length, TextStyleKind.ITALIC)
            at = m.range.last + 1
        }
        out.append(text, at, text.length)
        return BookText(out.toString(), spans)
    }

    internal fun number(s: String): Int {
        val digits = "〇一二三四五六七八九"
        fun digit(c: Char) = when (c) { in '0'..'9' -> c - '0'; in '０'..'９' -> c - '０'; '兩', '两' -> 2; '零', '○', '◯', 'Ｏ' -> 0; else -> digits.indexOf(c).coerceAtLeast(0) }
        if (s.none { it in "十百千廿卅" }) return s.fold(0) { n, c -> (n * 10 + digit(c)).coerceAtMost(1_000_000) }
        var total = 0
        var d = 0
        for (c in s.replace("廿", "二十").replace("卅", "三十")) when (c) {
            '十' -> { total += maxOf(d, 1) * 10; d = 0 }
            '百' -> { total += maxOf(d, 1) * 100; d = 0 }
            '千' -> { total += maxOf(d, 1) * 1000; d = 0 }
            else -> d = digit(c)
        }
        return total + d
    }
}
