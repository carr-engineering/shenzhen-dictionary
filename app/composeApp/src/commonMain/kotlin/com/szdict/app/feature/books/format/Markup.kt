package com.szdict.app.feature.books.format

/** A node of a parsed XHTML, HTML or XML document. Tag and attribute names are lower case, without `xlink:`-like changes. */
internal sealed interface Node
internal class TextNode(val text: String) : Node
internal class Element(val name: String, val attributes: Map<String, String>, var parent: Element?) : Node {
    val children = ArrayList<Node>()
    /** The name without its namespace prefix: `dc:title` → `title`. */
    val local: String get() = name.substringAfterLast(':')

    operator fun get(attribute: String): String? = attributes[attribute]
    val elements: List<Element> get() = children.filterIsInstance<Element>()
    fun child(local: String): Element? = elements.firstOrNull { it.local == local }

    fun all(local: String): List<Element> = buildList { walk { if (it.local == local) add(it) } }
    fun first(local: String): Element? = all(local).firstOrNull()

    fun walk(visit: (Element) -> Unit) {
        visit(this)
        for (c in children) if (c is Element) c.walk(visit)
    }

    val textContent: String get() = buildString { collect(this) }
    private fun collect(out: StringBuilder) {
        for (c in children) when (c) {
            is TextNode -> out.append(c.text)
            is Element -> c.collect(out)
        }
    }
}

/** A forgiving parser: books contain unclosed tags, stray ampersands and HTML called XHTML. It never fails. */
internal object Markup {
    private val VOID = setOf("br", "hr", "img", "link", "input", "col", "area", "base", "embed", "source", "track", "wbr")
    private val RAW = setOf("script", "style")
    /** Tags whose start ends an open paragraph. */
    private val BLOCKS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "dl", "dt", "dd", "table", "blockquote", "pre", "hr",
        "section", "article", "aside", "figure", "header", "footer", "nav",
    )

    fun parse(source: String): Element {
        val root = Element("#root", emptyMap(), null)
        var open = root
        var i = 0
        val n = source.length
        fun text(raw: String) { if (raw.isNotEmpty()) open.children += TextNode(unescape(raw)) }
        while (i < n) {
            val lt = source.indexOf('<', i)
            if (lt < 0) { text(source.substring(i)); break }
            if (lt > i) text(source.substring(i, lt))
            i = lt
            when {
                source.startsWith("<!--", i) -> i = after(source, "-->", i + 4)
                source.startsWith("<![CDATA[", i) -> {
                    val end = source.indexOf("]]>", i + 9).let { if (it < 0) n else it }
                    open.children += TextNode(source.substring(i + 9, end))
                    i = minOf(n, end + 3)
                }
                source.startsWith("<!", i) -> i = afterDoctype(source, i + 2)
                source.startsWith("<?", i) -> i = after(source, ">", i + 2)
                source.startsWith("</", i) -> {
                    val end = source.indexOf('>', i).let { if (it < 0) n else it }
                    val name = source.substring(i + 2, end).trim().lowercase()
                    var at: Element? = open
                    while (at != null && at !== root && at.name != name) at = at.parent
                    if (at != null && at !== root) open = at.parent ?: root
                    i = minOf(n, end + 1)
                }
                i + 1 < n && (source[i + 1].isLetter() || source[i + 1] == '_') -> {
                    var p = i + 1
                    while (p < n && !source[p].isWhitespace() && source[p] != '>' && source[p] != '/') p++
                    val name = source.substring(i + 1, p).lowercase()
                    val attributes = LinkedHashMap<String, String>()
                    var closed = false
                    while (p < n && source[p] != '>') {
                        val c = source[p]
                        if (c == '/') { closed = p + 1 < n && source[p + 1] == '>'; p++; continue }
                        if (c.isWhitespace()) { p++; continue }
                        val from = p
                        while (p < n && source[p] != '=' && source[p] != '>' && source[p] != '/' && !source[p].isWhitespace()) p++
                        val key = source.substring(from, p).lowercase()
                        while (p < n && source[p].isWhitespace()) p++
                        var value = ""
                        if (p < n && source[p] == '=') {
                            p++
                            while (p < n && source[p].isWhitespace()) p++
                            if (p < n && (source[p] == '"' || source[p] == '\'')) {
                                val end = source.indexOf(source[p], p + 1).let { if (it < 0) n else it }
                                value = source.substring(p + 1, end)
                                p = minOf(n, end + 1)
                            } else {
                                val start = p
                                while (p < n && source[p] != '>' && !source[p].isWhitespace()) p++
                                value = source.substring(start, p)
                            }
                        } else if (p == from) p++
                        if (key.isNotEmpty() && key !in attributes) attributes[key] = unescape(value)
                    }
                    i = minOf(n, p + 1)
                    if (name in BLOCKS) {
                        var at: Element? = open
                        while (at != null && at !== root && at.name != "p" && (at.name !in BLOCKS)) at = at.parent
                        if (at != null && at.name == "p") open = at.parent ?: root
                    }
                    if (name == "li" && open.name == "li") open = open.parent ?: root
                    if ((name == "td" || name == "th") && (open.name == "td" || open.name == "th")) open = open.parent ?: root
                    if (name == "tr") {
                        if (open.name == "td" || open.name == "th") open = open.parent ?: root
                        if (open.name == "tr") open = open.parent ?: root
                    }
                    val element = Element(name, attributes, open)
                    open.children += element
                    if (name in RAW && !closed) {
                        val end = source.indexOf("</$name", i, ignoreCase = true).let { if (it < 0) n else it }
                        element.children += TextNode(source.substring(i, end))
                        i = after(source, ">", end)
                    } else if (!closed && name !in VOID) open = element
                }
                else -> { text("<"); i++ }
            }
        }
        return root
    }

    private fun after(s: String, what: String, from: Int): Int = s.indexOf(what, from).let { if (it < 0) s.length else it + what.length }

    /** A doctype may hold declarations in brackets. */
    private fun afterDoctype(s: String, from: Int): Int {
        var depth = 0
        var i = from
        while (i < s.length) {
            when (s[i]) {
                '[' -> depth++
                ']' -> depth--
                '>' -> if (depth <= 0) return i + 1
            }
            i++
        }
        return s.length
    }

    fun unescape(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '&') { out.append(c); i++; continue }
            val end = s.indexOf(';', i + 1)
            if (end < 0 || end - i > 12) { out.append(c); i++; continue }
            val name = s.substring(i + 1, end)
            val value = if (name.startsWith("#")) {
                val code = if (name.length > 1 && name[1] in "xX") name.substring(2).toIntOrNull(16) else name.substring(1).toIntOrNull()
                code?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let(::codePoint)
            } else ENTITIES[name]
            if (value == null) { out.append(c); i++ } else { out.append(value); i = end + 1 }
        }
        return out.toString()
    }

    private fun codePoint(cp: Int): String =
        if (cp < 0x10000) cp.toChar().toString()
        else charArrayOf((0xD800 + ((cp - 0x10000) shr 10)).toChar(), (0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar()).concatToString()

    private val ENTITIES: Map<String, String> = (
        "amp & lt < gt > quot \" apos ' nbsp \u00A0 ensp \u2002 emsp \u2003 thinsp \u2009 shy \u00AD zwnj \u200C zwj \u200D " +
            "ndash – mdash — lsquo ‘ rsquo ’ sbquo ‚ ldquo “ rdquo ” bdquo „ hellip … middot · bull • prime ′ Prime ″ " +
            "copy © reg ® trade ™ deg ° plusmn ± times × divide ÷ frac12 ½ frac14 ¼ frac34 ¾ sup1 ¹ sup2 ² sup3 ³ micro µ " +
            "para ¶ sect § dagger † Dagger ‡ laquo « raquo » iexcl ¡ iquest ¿ pound £ euro € yen ¥ cent ¢ " +
            "agrave à aacute á acirc â atilde ã auml ä aring å aelig æ ccedil ç egrave è eacute é ecirc ê euml ë igrave ì iacute í icirc î iuml ï " +
            "ntilde ñ ograve ò oacute ó ocirc ô otilde õ ouml ö oslash ø ugrave ù uacute ú ucirc û uuml ü yacute ý yuml ÿ szlig ß oelig œ " +
            "Agrave À Aacute Á Acirc Â Atilde Ã Auml Ä Aring Å AElig Æ Ccedil Ç Egrave È Eacute É Ecirc Ê Euml Ë Ntilde Ñ Oacute Ó Ocirc Ô Ouml Ö " +
            "Oslash Ø Uacute Ú Uuml Ü OElig Œ alpha α beta β gamma γ delta δ epsilon ε theta θ lambda λ mu μ pi π rho ρ sigma σ tau τ phi φ psi ψ omega ω " +
            "Gamma Γ Delta Δ Theta Θ Lambda Λ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω minus − le ≤ ge ≥ ne ≠ asymp ≈ equiv ≡ infin ∞ int ∫ sum ∑ prod ∏ " +
            "radic √ part ∂ nabla ∇ isin ∈ notin ∉ cap ∩ cup ∪ sub ⊂ sup ⊃ rarr → larr ← harr ↔ rArr ⇒ lArr ⇐ hArr ⇔ forall ∀ exist ∃ empty ∅ spades ♠ hearts ♥"
        ).split(' ').chunked(2).associate { it[0] to it[1] }
}
