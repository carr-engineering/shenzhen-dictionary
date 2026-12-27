package com.szdict.app.feature.books.format

/** Reads Markdown (TXT-110): CommonMark's everyday part, tables, notes, checklists and formulas. */
internal class Markdown private constructor(source: String) {
    private val lines = source.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ").split('\n')
    private val notes = HashMap<String, List<Block>>()
    private var title = ""
    private var author = ""

    companion object {
        private val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$")
        private val RULE = Regex("^ {0,3}([-*_])\\s*(?:\\1\\s*){2,}$")
        private val ITEM = Regex("^( *)([-*+]|\\d{1,9}[.)])\\s+(.*)$")
        private val FENCE = Regex("^ {0,3}(```+|~~~+)(.*)$")
        private val NOTE = Regex("^\\[\\^([^\\]]+)]:\\s*(.*)$")
        private val DIVIDER = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")
        private val IMAGE = Regex("^!\\[([^\\]]*)]\\(([^)]*)\\)\\s*$")
        private val REFERENCE = Regex("^ {0,3}\\[[^\\]^][^\\]]*]:\\s+\\S+.*$")

        fun read(source: String): BookContent = Markdown(source).read()
    }

    private fun read(): BookContent {
        var from = 0
        if (lines.firstOrNull()?.trim() == "---") {
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" || it.trim() == "..." } + 1
            if (end > 0) {
                lines.subList(1, end).forEach { l ->
                    val value = l.substringAfter(':', "").trim().trim('"', '\'')
                    when (l.substringBefore(':').trim().lowercase()) { "title" -> title = value; "author" -> author = value }
                }
                from = end + 1
            }
        }
        val body = lines.drop(from).filterNot { REFERENCE.matches(it) }
        val blocks = blocks(body, 0)
        if (blocks.none { b -> b.texts.any { !it.isBlank } }) throw BookException(BookProblem.EMPTY)
        val headings = blocks.withIndex().filter { it.value is Block.Heading }
        val top = headings.filter { (it.value as Block.Heading).level == 1 }
        if (title.isEmpty()) title = (top.firstOrNull()?.value as? Block.Heading)?.text?.text.orEmpty()
        // One title and then parts under it, or several titles of the same rank.
        val level = if (top.size > 1) 1 else headings.filter { (it.value as Block.Heading).level > 1 }.minOfOrNull { (it.value as Block.Heading).level }
        // The headings under those are in the contents list too, but begin no chapter.
        val points = headings.mapNotNull { (at, block) ->
            val heading = block as Block.Heading
            if (level == null || heading.level < level) null else Point(at, heading.text.text, heading.level, cuts = heading.level == level)
        }
        val divided = divide(blocks, points, listOf(0), null)
        return BookContent(title, author, divided.chapters, notes, contents = divided.contents)
    }

    private fun blocks(lines: List<String>, quote: Int): List<Block> {
        val out = ArrayList<Block>()
        val paragraph = ArrayList<String>()
        fun flush() {
            if (paragraph.isEmpty()) return
            val joined = joinLines(paragraph)
            val image = IMAGE.matchEntire(joined.trim())
            if (image != null) out += Block.Image(null, inline(image.groupValues[1]))
            else inline(joined).takeIf { !it.isBlank }?.let { out += Block.Paragraph(it, quote, verse = '\n' in it.text) }
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val heading = HEADING.matchEntire(line)
            val fence = FENCE.matchEntire(line)
            val note = NOTE.matchEntire(line)
            when {
                line.isBlank() -> flush()
                fence != null -> {
                    flush()
                    val mark = fence.groupValues[1]
                    val end = (i + 1 until lines.size).firstOrNull { lines[it].trim().startsWith(mark) } ?: lines.size
                    val code = lines.subList(i + 1, end).joinToString("\n")
                    out += if (fence.groupValues[2].trim() == "math") Block.Formula(Latex.parse(code), code) else Block.Code(code)
                    i = end
                }
                line.trim().startsWith("$$") -> {
                    flush()
                    val first = line.trim().removePrefix("$$")
                    val source: String
                    if (first.trimEnd().endsWith("$$")) source = first.trimEnd().removeSuffix("$$")
                    else {
                        val end = (i + 1 until lines.size).firstOrNull { lines[it].trimEnd().endsWith("$$") } ?: lines.lastIndex
                        source = (listOf(first) + lines.subList(i + 1, end + 1)).joinToString("\n").trimEnd().removeSuffix("$$")
                        i = end
                    }
                    out += Block.Formula(Latex.parse(source.trim()), source.trim())
                }
                heading != null -> { flush(); out += Block.Heading(heading.groupValues[1].length, inline(heading.groupValues[2])) }
                paragraph.size == 1 && line.trim().let { t -> t.length >= 2 && (t.all { it == '=' } || t.all { it == '-' }) } -> {
                    val text = paragraph.single()
                    paragraph.clear()
                    out += Block.Heading(if (line.trim()[0] == '=') 1 else 2, inline(text.trim()))
                }
                RULE.matches(line) -> { flush(); out += Block.Rule }
                line.trimStart().startsWith(">") -> {
                    flush()
                    var end = i
                    while (end < lines.size && lines[end].isNotBlank()) end++
                    out += blocks(lines.subList(i, end).map { it.trimStart().removePrefix(">").removePrefix(" ") }, quote + 1)
                    i = end - 1
                }
                note != null -> {
                    flush()
                    var end = i + 1
                    while (end < lines.size && (lines[end].startsWith("    ") || (lines[end].isBlank() && lines.getOrNull(end + 1)?.startsWith("    ") == true))) end++
                    notes[note.groupValues[1]] = blocks(listOf(note.groupValues[2]) + lines.subList(i + 1, end).map { it.removePrefix("    ") }, 0)
                    i = end - 1
                }
                '|' in line && DIVIDER.matches(lines.getOrElse(i + 1) { "" }) && '-' in lines[i + 1] && (paragraph.isEmpty()) -> {
                    val head = cells(line)
                    var end = i + 2
                    while (end < lines.size && '|' in lines[end] && lines[end].isNotBlank()) end++
                    val rows = listOf(head) + lines.subList(i + 2, end).map { l -> cells(l).let { r -> (r + List(maxOf(0, head.size - r.size)) { BookText.Empty }).take(head.size) } }
                    out += Block.Table(rows, header = head.any { !it.isBlank })
                    i = end - 1
                }
                ITEM.matches(line) && (paragraph.isEmpty() || ITEM.matchEntire(line)!!.groupValues[2].let { !it[0].isDigit() || it.startsWith("1") }) -> { flush(); i = list(lines, i, out) - 1 }
                line.startsWith("    ") && paragraph.isEmpty() -> {
                    var end = i
                    while (end < lines.size && (lines[end].startsWith("    ") || lines[end].isBlank())) end++
                    out += Block.Code(lines.subList(i, end).joinToString("\n") { it.removePrefix("    ") }.trimEnd())
                    i = end - 1
                }
                else -> paragraph += line
            }
            i++
        }
        flush()
        return out
    }

    /** One list with the lists inside it; returns the line after it. */
    private fun list(lines: List<String>, start: Int, out: MutableList<Block>): Int {
        val indents = ArrayList<Int>()
        val counters = HashMap<Int, Int>()
        var i = start
        while (i < lines.size) {
            val m = ITEM.matchEntire(lines[i])
            if (m == null) {
                if (lines[i].isBlank() && i + 1 < lines.size && (ITEM.matches(lines[i + 1]) || lines[i + 1].startsWith("  "))) { i++; continue }
                if (lines[i].isBlank() || out.lastOrNull() !is Block.ListItem || !lines[i].startsWith(" ")) return i
                // A second paragraph of the item.
                out += Block.ListItem(inline(lines[i].trim()), "", maxOf(0, indents.size - 1))
                i++
                continue
            }
            val indent = m.groupValues[1].length
            while (indents.isNotEmpty() && indent < indents.last()) indents.removeAt(indents.lastIndex)
            if (indents.isEmpty() || indent > indents.last() + 1) { indents += indent; counters.remove(indents.size) }
            val depth = indents.size - 1
            var text = m.groupValues[3]
            var marker = if (m.groupValues[2][0].isDigit()) {
                val n = counters[indents.size]?.plus(1) ?: m.groupValues[2].dropLast(1).toInt()
                counters[indents.size] = n
                "$n."
            } else "•"
            if (text.startsWith("[ ] ")) { marker = "☐"; text = text.drop(4) } else if (text.startsWith("[x] ", ignoreCase = true)) { marker = "☑"; text = text.drop(4) }
            val own = arrayListOf(text)
            i++
            while (i < lines.size && lines[i].isNotBlank() && !ITEM.matches(lines[i]) && !HEADING.matches(lines[i]) && !FENCE.matches(lines[i])) own += lines[i++]
            out += Block.ListItem(inline(joinLines(own)), marker, depth)
        }
        return i
    }

    private fun cells(line: String): List<BookText> {
        val t = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        return t.split(Regex("(?<!\\\\)\\|")).map { inline(it.trim().replace("\\|", "|")) }
    }

    /** Lines of one paragraph: joined without a space between Chinese characters; two spaces or `\` at the end keep the break. */
    private fun joinLines(lines: List<String>): String = buildString {
        lines.forEachIndexed { n, raw ->
            val hard = n < lines.lastIndex && (raw.endsWith("  ") || raw.endsWith("\\"))
            val line = raw.trim().let { if (hard) it.removeSuffix("\\") else it }
            if (isNotEmpty() && last() != '\n' && line.isNotEmpty() && !(isWide(trimEnd('*', '_', '~', '`').lastOrNull() ?: ' ') && isWide(line.trimStart('*', '_', '~', '`', '[').firstOrNull() ?: ' '))) append(' ')
            append(line)
            if (hard) append('\n')
        }
    }

    private fun inline(source: String): BookText {
        val out = StringBuilder()
        val spans = ArrayList<StyleSpan>()
        parse(source, out, spans, 0)
        val text = out.toString()
        return BookText(text.trimEnd(), spans.mapNotNull { s -> s.copy(end = minOf(s.end, text.trimEnd().length)).takeIf { it.start < it.end } }.sortedBy { it.start })
    }

    private fun parse(s: String, out: StringBuilder, spans: MutableList<StyleSpan>, depth: Int) {
        if (depth > 12) { out.append(s); return }
        var i = 0
        fun styled(inner: String, kind: TextStyleKind) {
            val from = out.length
            parse(inner, out, spans, depth + 1)
            if (out.length > from) spans += StyleSpan(from, out.length, kind)
        }
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_{}[]()#+-.!|~$>") { out.append(s[i + 1]); i += 2; continue }
            if (c == '`') {
                var n = 1
                while (i + n < s.length && s[i + n] == '`') n++
                val end = s.indexOf("`".repeat(n), i + n)
                if (end > 0) {
                    val from = out.length
                    out.append(s.substring(i + n, end).trim())
                    if (out.length > from) spans += StyleSpan(from, out.length, TextStyleKind.CODE)
                    i = end + n
                    continue
                }
            }
            if (c == '$' && i + 1 < s.length && !s[i + 1].isWhitespace() && s[i + 1] != '$') {
                val end = s.indexOf('$', i + 1)
                if (end > i + 1 && !s[end - 1].isWhitespace() && !(end + 1 < s.length && s[end + 1].isDigit())) {
                    val source = s.substring(i + 1, end)
                    inlineMath(source, Latex.parse(source), out, spans)
                    i = end + 1
                    continue
                }
            }
            if (c == '[' && i + 2 < s.length && s[i + 1] == '^') {
                val end = s.indexOf(']', i)
                if (end > 0) {
                    val from = out.length
                    out.append(s, i + 2, end)
                    spans += StyleSpan(from, out.length, TextStyleKind.NOTE, s.substring(i + 2, end))
                    i = end + 1
                    continue
                }
            }
            val image = c == '!' && i + 1 < s.length && s[i + 1] == '['
            if (c == '[' || image) {
                val open = if (image) i + 1 else i
                val close = matching(s, open, '[', ']')
                if (close > 0) {
                    val after = s.getOrNull(close + 1)
                    val end = if (after == '(') matching(s, close + 1, '(', ')') else if (after == '[') s.indexOf(']', close + 1) else -1
                    if (end > 0) {
                        // Links are read, not followed: only their words stay.
                        parse(s.substring(open + 1, close), out, spans, depth + 1)
                        i = end + 1
                        continue
                    }
                }
            }
            if (c == '<') {
                val end = s.indexOf('>', i)
                if (end > 0) {
                    val tag = s.substring(i + 1, end).trim()
                    if (tag.startsWith("http")) { out.append(tag); i = end + 1; continue }
                    if (tag.matches(Regex("/?[a-zA-Z][^<]*"))) { if (tag.startsWith("br")) out.append('\n'); i = end + 1; continue }
                }
            }
            if (c == '&') {
                val end = s.indexOf(';', i)
                if (end in i + 2..i + 10) { out.append(Markup.unescape(s.substring(i, end + 1))); i = end + 1; continue }
            }
            if (c == '~' && s.startsWith("~~", i)) {
                val end = s.indexOf("~~", i + 2)
                if (end > i + 2) { styled(s.substring(i + 2, end), TextStyleKind.STRIKE); i = end + 2; continue }
            }
            if (c == '*' || c == '_') {
                val n = if (i + 1 < s.length && s[i + 1] == c) 2 else 1
                val mark = c.toString().repeat(n)
                val inWord = c == '_' && i > 0 && s[i - 1].isLetterOrDigit() && !isHan(s[i - 1])
                val opens = i + n < s.length && !s[i + n].isWhitespace() && !inWord
                val end = if (opens) closing(s, i + n, mark) else -1
                if (end > 0) {
                    styled(s.substring(i + n, end), if (n == 2) TextStyleKind.BOLD else TextStyleKind.ITALIC)
                    i = end + n
                    continue
                }
            }
            out.append(c)
            i++
        }
    }

    private fun closing(s: String, from: Int, mark: String): Int {
        var i = from
        while (true) {
            i = s.indexOf(mark, i)
            if (i < 0) return -1
            if (s[i - 1] == '\\' || s[i - 1].isWhitespace() || i == from) { i += 1; continue }
            // A single mark must not be half of a double one.
            if (mark.length == 1 && (s.getOrNull(i + 1) == mark[0])) { i += 2; continue }
            if (mark.length == 2 && s.getOrNull(i + 2) == mark[0]) { i += 1; continue }
            return i
        }
    }

    private fun matching(s: String, from: Int, open: Char, close: Char): Int {
        var depth = 0
        for (i in from until s.length) {
            if (s[i] == open) depth++
            if (s[i] == close && --depth == 0) return i
        }
        return -1
    }
}
