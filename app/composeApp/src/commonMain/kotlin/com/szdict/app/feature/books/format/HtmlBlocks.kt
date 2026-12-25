package com.szdict.app.feature.books.format

/**
 * Turns XHTML into blocks (TXT-112). Structure is kept, the publisher's styles are not. [resolve] makes
 * a path inside the book from a reference in this file.
 */
internal class HtmlBlocks(private val resolve: (String) -> String) {
    val blocks = ArrayList<Block>()
    /** `file#id` → the block that stands at that place, for the table of contents. */
    val anchors = HashMap<String, Int>()
    /** References to notes met on the way: `file#id`. */
    val noteRefs = LinkedHashSet<String>()

    private val out = StringBuilder()
    private val spans = ArrayList<StyleSpan>()
    private var quote = 0
    private var listDepth = -1
    private var marker: String? = null
    private var file = ""

    fun add(body: Element, file: String) {
        this.file = file
        anchors.getOrPut(file) { blocks.size }
        children(body)
        flush()
    }

    private fun mark(e: Element) {
        val id = e["id"] ?: (if (e.name == "a") e["name"] else null) ?: return
        anchors.getOrPut("$file#$id") { blocks.size }
    }

    private fun children(e: Element) {
        for (c in e.children) when (c) {
            is TextNode -> text(c.text)
            is Element -> element(c)
        }
    }

    /** White space collapses as in a browser; a line break between two Chinese characters disappears. */
    private fun text(raw: String) {
        for (c in raw) {
            if (c == '\u00AD' || c == '\uFEFF' || c == '\u200B') continue
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                if (out.isNotEmpty() && !out.last().isWhitespace()) out.append(if (c == ' ' || c == '\t') ' ' else SOFT_BREAK)
            } else {
                if (out.isNotEmpty() && out.last() == SOFT_BREAK) {
                    val before = out.getOrNull(out.length - 2)
                    if (before != null && isWide(before) && isWide(c)) out.deleteAt(out.length - 1) else out[out.length - 1] = ' '
                }
                out.append(c)
            }
        }
    }

    private inline fun styled(kind: TextStyleKind, data: String? = null, inside: () -> Unit) {
        val from = out.length
        inside()
        if (out.length > from) spans += StyleSpan(from, out.length, kind, data)
    }

    /** Ends the text gathered so far as a paragraph, or as [make] says. */
    private fun flush(make: ((BookText) -> Block?)? = null) {
        val text = take()
        if (text.isBlank) return
        val block = if (make != null) make(text) else marker?.let { Block.ListItem(text, it, maxOf(listDepth, 0)) }
            ?: Block.Paragraph(text, quote, verse = '\n' in text.text, centered = isDivider(text.text))
        marker = null
        if (block != null) blocks += block
    }

    private fun take(): BookText {
        val raw = out.toString().replace(SOFT_BREAK, ' ')
        val from = raw.indexOfFirst { !it.isWhitespace() }
        val to = raw.indexOfLast { !it.isWhitespace() } + 1
        val text = if (from < 0) BookText.Empty else BookText(
            raw.substring(from, to),
            spans.mapNotNull { s ->
                val a = maxOf(s.start, from) - from
                val b = minOf(s.end, to) - from
                if (a < b) s.copy(start = a, end = b) else null
            }.sortedBy { it.start },
        )
        out.clear()
        spans.clear()
        return text
    }

    private fun element(e: Element) {
        val type = e["epub:type"].orEmpty() + " " + e["role"].orEmpty()
        val id = e["id"].orEmpty()
        if (e["hidden"] != null || "pagebreak" in type || id == "pg-header" || id == "pg-footer" || id == "pg-machine-header") return
        // A note is shown when its number is tapped, not where the file keeps it.
        if (e.name == "aside" && "footnote" in type) return
        if (e.name !in BLOCK_TAGS) mark(e)
        when (e.name) {
            "p", "div", "section", "article", "main", "header", "footer", "body", "center", "address", "dt", "aside", "nav" -> {
                flush(); mark(e); children(e); flush()
            }
            "dd" -> { flush(); quote++; children(e); flush(); quote-- }
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                flush(); mark(e); children(e)
                flush { Block.Heading(e.name[1] - '0', it.copy(text = it.text.replace('\n', ' '))) }
            }
            "br" -> { while (out.isNotEmpty() && (out.last() == ' ' || out.last() == SOFT_BREAK)) out.deleteAt(out.length - 1); if (out.isNotEmpty()) out.append('\n') }
            "hr" -> { flush(); blocks += Block.Rule }
            "blockquote" -> { flush(); mark(e); quote++; children(e); flush(); quote-- }
            "ul", "ol" -> list(e)
            "pre" -> { flush(); mark(e); blocks += Block.Code(e.textContent.trim('\n')) }
            "table" -> { flush(); mark(e); table(e) }
            "img", "image" -> image(e, BookText.Empty)
            "svg" -> e.all("image").forEach { image(it, BookText.Empty) }
            "figure" -> figure(e)
            "math" -> math(e)
            "ruby" -> for (c in e.children) when {
                c is TextNode -> text(c.text)
                // The pinyin printed in the book is dropped: the app adds its own.
                c is Element && c.name !in RUBY_READING -> children(c)
            }
            "rt", "rp", "rtc", "script", "style", "head", "audio", "video", "iframe", "object", "form", "button", "input", "select", "template" -> Unit
            "b", "strong" -> styled(TextStyleKind.BOLD) { children(e) }
            "i", "em", "cite", "dfn", "var" -> styled(if ("emphasis" in e["style"].orEmpty()) TextStyleKind.DOTS else TextStyleKind.ITALIC) { children(e) }
            "u", "ins" -> styled(TextStyleKind.UNDERLINE) { children(e) }
            "s", "del", "strike" -> styled(TextStyleKind.STRIKE) { children(e) }
            "sub" -> styled(TextStyleKind.SUB) { children(e) }
            "sup" -> if (e.elements.any { noteTarget(it) != null }) children(e) else styled(TextStyleKind.SUPER) { children(e) }
            "code", "kbd", "samp", "tt" -> styled(TextStyleKind.CODE) { children(e) }
            "a" -> {
                val note = noteTarget(e)
                if (note != null) { noteRefs += note; styled(TextStyleKind.NOTE, note) { children(e) } } else children(e)
            }
            "span" -> if ("emphasis" in e["style"].orEmpty()) styled(TextStyleKind.DOTS) { children(e) } else children(e)
            else -> children(e)
        }
    }

    /** `file#id` when [a] is the small number of a note. The link back from the note to the text is none: it opens its block. */
    private fun noteTarget(a: Element): String? {
        val href = a["href"] ?: return null
        if (a.name != "a" || '#' !in href || "://" in href) return null
        val explicit = "noteref" in a["epub:type"].orEmpty() || "noteref" in a["role"].orEmpty()
        val label = a.textContent.trim()
        if (!explicit && (!NOTE_LABEL.matches(label) || out.toString().substringAfterLast('\n').isBlank())) return null
        return resolve(href)
    }

    private fun list(e: Element) {
        flush()
        mark(e)
        listDepth++
        var n = e["start"]?.toIntOrNull() ?: 1
        for (c in e.elements) {
            if (c.name != "li") { element(c); continue }
            marker = if (e.name == "ol") "${n++}." else "•"
            mark(c)
            children(c)
            flush()
            marker = null
        }
        listDepth--
    }

    private fun table(e: Element) {
        val rows = ArrayList<List<BookText>>()
        var header = false
        e.all("tr").forEach { tr ->
            val cells = tr.elements.filter { it.name == "td" || it.name == "th" }
            if (cells.isEmpty()) return@forEach
            if (rows.isEmpty() && cells.all { it.name == "th" }) header = true
            rows += cells.flatMap { cell ->
                children(cell)
                listOf(take()) + List(((cell["colspan"]?.toIntOrNull() ?: 1) - 1).coerceIn(0, 20)) { BookText.Empty }
            }
        }
        e.child("caption")?.let { children(it); flush() }
        if (rows.isEmpty()) return
        val width = rows.maxOf { it.size }
        // One column is layout, not a table.
        if (width == 1) rows.forEach { r -> if (!r[0].isBlank) blocks += Block.Paragraph(r[0], quote) }
        else blocks += Block.Table(rows.map { r -> r + List(width - r.size) { BookText.Empty } }, header)
    }

    private fun image(e: Element, caption: BookText) {
        val source = e["src"] ?: e["xlink:href"] ?: e["href"] ?: return
        if (source.startsWith("data:") || "://" in source) return
        // A picture inside a line of text goes under the line.
        val before = if (caption.isBlank) out.isNotBlank() else false
        val image = Block.Image(resolve(source).substringBefore('#'), caption)
        if (!before) flush()
        blocks += image
    }

    private fun figure(e: Element) {
        flush()
        mark(e)
        val captions = e.all("figcaption")
        val caption = captions.firstOrNull()?.let { children(it); take() } ?: BookText.Empty
        val images = e.all("img") + e.all("image")
        if (images.size == 1) image(images[0], caption)
        else {
            for (c in e.children) if (c is Element && c.name != "figcaption") element(c)
            flush()
            if (!caption.isBlank) blocks += Block.Paragraph(caption, quote)
        }
    }

    private fun math(e: Element) {
        val node = MathMl.parse(e)
        val source = e.all("annotation").firstOrNull()?.textContent?.trim() ?: e["alttext"] ?: e.textContent.replace(Regex("\\s+"), " ").trim()
        if (e["display"] == "block") { flush(); blocks += Block.Formula(node, source) }
        else inlineMath(source, node, out, spans)
    }

    companion object {
        /** Stands for a line break of the source until the next character shows whether it is a space. */
        private const val SOFT_BREAK = '\u000B'
        private val NOTE_LABEL = Regex("[\\[(（〔【]?(\\d{1,4}|[a-z]|[ivxl]{1,5}|[*†‡§]+|注\\d*|[①-⑳])[\\])）〕】]?")
        private val RUBY_READING = setOf("rt", "rp", "rtc")
        private val BLOCK_TAGS = setOf("p", "div", "section", "article", "main", "header", "footer", "body", "center", "address", "dt", "aside", "nav", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "pre", "table", "blockquote", "figure")
    }
}

/** A formula inside a line: its span carries the source, which the reader sets again. */
internal fun inlineMath(source: String, node: MathNode?, out: StringBuilder, spans: MutableList<StyleSpan>) {
    if (source.isBlank()) return
    val from = out.length
    out.append(node?.let(::linear) ?: source)
    spans += StyleSpan(from, out.length, TextStyleKind.MATH)
}

private const val SUPERS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ"
private const val SUPER_FROM = "0123456789+−=()ni"
private const val SUBS = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₒₓₙᵢⱼₖₘₜ"
private const val SUB_FROM = "0123456789+−=()aeoxnijkmt"

/** A formula written in one line of text: `√(a² + b²)`, `(x − vt)/c`. */
internal fun linear(n: MathNode): String = when (n) {
    is MathNode.Row -> n.items.joinToString("") { linear(it) }
    is MathNode.Symbol -> if (n.operator) " ${n.text} " else n.text
    is MathNode.Fraction -> "${wrapped(n.top)}/${wrapped(n.bottom)}"
    is MathNode.Root -> "${n.index?.let { raise(linear(it), SUPER_FROM, SUPERS) ?: "" } ?: ""}√${wrapped(n.body)}"
    is MathNode.Script -> buildString {
        append(linear(n.base))
        n.sub?.let { s -> linear(s).trim().let { append(raise(it, SUB_FROM, SUBS) ?: "_${wrapped(s)}") } }
        n.sup?.let { s -> linear(s).trim().let { append(raise(it, SUPER_FROM, SUPERS) ?: if (it == "′") it else "^${wrapped(s)}") } }
    }
    is MathNode.Fenced -> n.open + linear(n.body) + n.close
    is MathNode.Grid -> n.rows.joinToString("; ") { r -> r.joinToString(", ") { linear(it) } }
    is MathNode.Accent -> linear(n.body) + when (n.mark) { "¯" -> "\u0304"; "ˆ" -> "\u0302"; "→" -> "\u20D7"; "˜" -> "\u0303"; "˙" -> "\u0307"; else -> "\u0308" }
    is MathNode.Space -> if (n.em > 0.1f) " " else ""
}

private fun wrapped(n: MathNode): String = linear(n).trim().let { if (it.length <= 1 || it.all { c -> c.isLetterOrDigit() } || n is MathNode.Fenced) it else "($it)" }
private fun raise(s: String, from: String, to: String): String? =
    s.filter { it != ' ' }.map { c -> from.indexOf(c).let { if (it < 0) return null else to[it] } }.joinToString("")

/** Chinese characters and their punctuation: text that is written without spaces. */
internal fun isWide(c: Char): Boolean = isHan(c) || c in '\u3000'..'\u303F' || c in '\uFF00'..'\uFFEF' || c in "“”‘’…—" || c.isLowSurrogate()

/** `* * *` and its relatives: a break between scenes. */
internal fun isDivider(text: String): Boolean = text.length <= 24 && text.any { it in "*＊※·•◆◇—-" } && text.all { it in "*＊※·•◆◇—- \u3000" }
