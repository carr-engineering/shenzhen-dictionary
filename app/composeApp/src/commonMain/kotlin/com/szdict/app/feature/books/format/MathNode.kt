package com.szdict.app.feature.books.format

/** A formula as it is set (TXT-112): read from LaTeX (Markdown) or MathML (EPUB), drawn by the reader. */
sealed interface MathNode {
    data class Row(val items: List<MathNode>) : MathNode
    /** [italic]: a variable. [operator]: takes space around it. */
    data class Symbol(val text: String, val italic: Boolean = false, val operator: Boolean = false) : MathNode
    data class Fraction(val top: MathNode, val bottom: MathNode, val line: Boolean = true) : MathNode
    data class Root(val body: MathNode, val index: MathNode? = null) : MathNode
    data class Script(val base: MathNode, val sub: MathNode?, val sup: MathNode?, val limits: Boolean = false) : MathNode
    /** Brackets that grow with what they hold; an empty string draws none on that side. */
    data class Fenced(val open: String, val body: MathNode, val close: String) : MathNode
    data class Grid(val rows: List<List<MathNode>>, val leftAligned: Boolean = false) : MathNode
    /** A mark over the body: a bar, a hat, an arrow. */
    data class Accent(val body: MathNode, val mark: String) : MathNode
    data class Space(val em: Float) : MathNode
}

private val OPERATORS = "+−-=<>≤≥≠≈≡±×÷·→←↔⇒⇐⇔∈∉⊂⊃⊆⊇∪∩∝∼≪≫∧∨".toSet()

internal object Latex {
    private val SYMBOLS: Map<String, String> = (
        "alpha α beta β gamma γ delta δ epsilon ϵ varepsilon ε zeta ζ eta η theta θ vartheta ϑ iota ι kappa κ lambda λ mu μ nu ν xi ξ pi π rho ρ " +
            "sigma σ tau τ upsilon υ phi φ varphi φ chi χ psi ψ omega ω Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω " +
            "times × cdot · div ÷ pm ± mp ∓ le ≤ leq ≤ ge ≥ geq ≥ ne ≠ neq ≠ approx ≈ equiv ≡ sim ∼ propto ∝ infty ∞ partial ∂ nabla ∇ " +
            "to → rightarrow → leftarrow ← leftrightarrow ↔ Rightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ iff ⇔ implies ⇒ mapsto ↦ " +
            "in ∈ notin ∉ subset ⊂ supset ⊃ subseteq ⊆ supseteq ⊇ cup ∪ cap ∩ emptyset ∅ forall ∀ exists ∃ neg ¬ land ∧ lor ∨ wedge ∧ vee ∨ " +
            "ldots … cdots ⋯ dots … vdots ⋮ ddots ⋱ prime ′ circ ∘ bullet • star ⋆ ast ∗ angle ∠ perp ⊥ parallel ∥ hbar ℏ ell ℓ Re ℜ Im ℑ " +
            "ll ≪ gg ≫ degree ° langle ⟨ rangle ⟩ lfloor ⌊ rfloor ⌋ lceil ⌈ rceil ⌉ mid | vert | Vert ‖ oplus ⊕ otimes ⊗ triangle △ therefore ∴ because ∵"
        ).split(' ').chunked(2).associate { it[0] to it[1] }
    private val BIG = mapOf("sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮", "iint" to "∬", "bigcup" to "⋃", "bigcap" to "⋂")
    private val FUNCTIONS = setOf("sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "exp", "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "gcd", "arg", "deg", "Pr")
    private val LIMITS = setOf("lim", "max", "min", "sup", "inf")
    private val ACCENTS = mapOf("bar" to "¯", "overline" to "¯", "hat" to "ˆ", "widehat" to "ˆ", "vec" to "→", "tilde" to "˜", "dot" to "˙", "ddot" to "¨")
    private val SPACES = mapOf("," to 0.17f, ":" to 0.22f, ";" to 0.28f, "!" to 0f, " " to 0.25f, "quad" to 1f, "qquad" to 2f)

    /** The formula, or null when part of it is not understood: the reader then shows its source. */
    fun parse(source: String): MathNode? = try {
        val p = Parser(source)
        p.row(null).takeIf { p.atEnd }
    } catch (_: Unknown) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    private class Unknown : Exception()

    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0
        val atEnd: Boolean get() { skip(); return i >= s.length }

        private fun skip() { while (i < s.length && (s[i].isWhitespace() || s[i] == '%')) i++ }

        private fun command(): String {
            i++
            if (i >= s.length) throw Unknown()
            if (!s[i].isLetter()) return s[i++].toString()
            val from = i
            while (i < s.length && s[i].isLetter()) i++
            return s.substring(from, i)
        }

        private fun peekCommand(): String? {
            if (i >= s.length || s[i] != '\\') return null
            val at = i
            return command().also { i = at }
        }

        fun row(end: ((String?, Char) -> Boolean)?): MathNode {
            if (++depth > 60) throw Unknown()
            val items = ArrayList<MathNode>()
            while (true) {
                skip()
                if (i >= s.length) break
                if (end != null && end(peekCommand(), s[i])) break
                if (s[i] == '}' || s[i] == '&') throw Unknown()
                items += scripts(atom())
            }
            depth--
            return items.singleOrNull() ?: MathNode.Row(items)
        }

        private fun group(): MathNode {
            skip()
            if (i >= s.length) throw Unknown()
            if (s[i] != '{') return atom()
            i++
            val body = row { _, c -> c == '}' }
            if (i >= s.length) throw Unknown()
            i++
            return body
        }

        private fun rawGroup(): String {
            skip()
            if (i >= s.length || s[i] != '{') throw Unknown()
            val end = s.indexOf('}', i).also { if (it < 0) throw Unknown() }
            return s.substring(i + 1, end).also { i = end + 1 }
        }

        private fun scripts(base: MathNode): MathNode {
            var sub: MathNode? = null
            var sup: MathNode? = null
            while (true) {
                skip()
                if (i >= s.length) break
                when (s[i]) {
                    '_' -> { i++; sub = group() }
                    '^' -> { i++; sup = group() }
                    '\'' -> { i++; val p = MathNode.Symbol("′"); sup = sup?.let { MathNode.Row(listOf(it, p)) } ?: p }
                    else -> break
                }
            }
            if (sub == null && sup == null) return base
            val limits = base is MathNode.Symbol && (base.text in "∑∏⋃⋂" || base.text in LIMITS)
            return MathNode.Script(base, sub, sup, limits)
        }

        private fun delimiter(): String {
            skip()
            if (i >= s.length) throw Unknown()
            if (s[i] != '\\') return s[i++].let { if (it == '.') "" else it.toString() }
            return when (val c = command()) { "{" -> "{"; "}" -> "}"; "|" -> "‖"; else -> SYMBOLS[c] ?: throw Unknown() }
        }

        private fun atom(): MathNode {
            val c = s[i]
            if (c == '{') return group()
            if (c != '\\') {
                if (c.isDigit()) {
                    val from = i
                    while (i < s.length && (s[i].isDigit() || (s[i] == '.' && i + 1 < s.length && s[i + 1].isDigit()))) i++
                    return MathNode.Symbol(s.substring(from, i))
                }
                i++
                if (c == '~') return MathNode.Space(0.25f)
                val t = if (c == '-') "−" else c.toString()
                return MathNode.Symbol(t, italic = c in 'a'..'z' || c in 'A'..'Z', operator = t[0] in OPERATORS)
            }
            val name = command()
            SPACES[name]?.let { return MathNode.Space(it) }
            BIG[name]?.let { return MathNode.Symbol(it) }
            SYMBOLS[name]?.let { return MathNode.Symbol(it, italic = it[0] in 'α'..'ω', operator = it[0] in OPERATORS) }
            if (name in FUNCTIONS) return MathNode.Row(listOf(MathNode.Symbol(name), MathNode.Space(0.12f))).let { r -> skip(); if (i < s.length && s[i] in "_^") r.items[0] else r }
            ACCENTS[name]?.let { return MathNode.Accent(group(), it) }
            return when (name) {
                "frac", "dfrac", "tfrac", "cfrac" -> MathNode.Fraction(group(), group())
                "binom" -> MathNode.Fenced("(", MathNode.Fraction(group(), group(), line = false), ")")
                "sqrt" -> {
                    skip()
                    var index: MathNode? = null
                    if (i < s.length && s[i] == '[') { i++; index = row { _, ch -> ch == ']' }; i++ }
                    MathNode.Root(group(), index)
                }
                "left" -> {
                    val open = delimiter()
                    val body = row { cmd, _ -> cmd == "right" }
                    if (peekCommand() != "right") throw Unknown()
                    command()
                    MathNode.Fenced(open, body, delimiter())
                }
                "text", "mathrm", "textrm", "operatorname", "mathbf", "textbf", "mathit", "mathsf" -> MathNode.Symbol(rawGroup())
                "mathbb" -> MathNode.Symbol(rawGroup().map { "ℝℕℤℚℂ".getOrNull("RNZQC".indexOf(it)) ?: it }.joinToString(""))
                "mathcal" -> MathNode.Symbol(rawGroup(), italic = true)
                "begin" -> environment(rawGroup())
                "{", "}", "%", "$", "#", "&", "_" -> MathNode.Symbol(name)
                "|" -> MathNode.Symbol("‖")
                "displaystyle", "textstyle", "limits", "nolimits", "big", "Big", "bigg", "Bigg" -> MathNode.Space(0f)
                else -> throw Unknown()
            }
        }

        private fun environment(name: String): MathNode {
            val kind = name.removeSuffix("*")
            if (kind !in setOf("matrix", "pmatrix", "bmatrix", "vmatrix", "cases", "aligned", "align", "gathered", "array")) throw Unknown()
            if (kind == "array") rawGroup()
            val rows = ArrayList<List<MathNode>>()
            var cells = ArrayList<MathNode>()
            while (true) {
                cells += row { cmd, c -> c == '&' || cmd == "\\" || cmd == "end" }
                if (i >= s.length) throw Unknown()
                if (s[i] == '&') { i++; continue }
                val ended = command() == "end"
                if (cells.size > 1 || cells[0] != MathNode.Row(emptyList())) rows += cells
                cells = ArrayList()
                if (ended) break
            }
            if (rawGroup() != name) throw Unknown()
            val grid = MathNode.Grid(rows, leftAligned = kind == "cases" || kind.startsWith("align"))
            return when (kind) {
                "pmatrix" -> MathNode.Fenced("(", grid, ")")
                "bmatrix" -> MathNode.Fenced("[", grid, "]")
                "vmatrix" -> MathNode.Fenced("|", grid, "|")
                "cases" -> MathNode.Fenced("{", grid, "")
                else -> grid
            }
        }
    }
}

internal object MathMl {
    /** The formula of a `math` element, or null when it holds something unknown. */
    fun parse(math: Element): MathNode? = try { row(math) } catch (_: Unknown) { null }

    private class Unknown : Exception()

    private fun row(e: Element): MathNode {
        val items = e.elements.filter { !it.local.startsWith("annotation") }.map(::node)
        return items.singleOrNull() ?: MathNode.Row(items)
    }

    private fun parts(e: Element, count: Int): List<MathNode> = e.elements.map(::node).also { if (it.size < count) throw Unknown() }

    private fun node(e: Element): MathNode = when (e.local) {
        "math", "mrow", "semantics", "mstyle", "mpadded", "mphantom", "merror" -> row(e)
        "mi" -> e.textContent.trim().let { MathNode.Symbol(it, italic = it.length == 1 && it[0].isLetter() && e["mathvariant"] != "normal") }
        "mn", "mtext", "ms" -> MathNode.Symbol(e.textContent.trim())
        "mo" -> e.textContent.trim().let { t ->
            val shown = if (t == "-") "−" else t.filter { it !in '\u2061'..'\u2064' }
            MathNode.Symbol(shown, operator = shown.length == 1 && shown[0] in OPERATORS)
        }
        "mspace" -> MathNode.Space(e["width"]?.removeSuffix("em")?.toFloatOrNull()?.coerceIn(0f, 3f) ?: 0.2f)
        "mfrac" -> parts(e, 2).let { MathNode.Fraction(it[0], it[1], line = e["linethickness"] != "0") }
        "msqrt" -> MathNode.Root(row(e))
        "mroot" -> parts(e, 2).let { MathNode.Root(it[0], it[1]) }
        "msub" -> parts(e, 2).let { MathNode.Script(it[0], it[1], null) }
        "msup" -> parts(e, 2).let { MathNode.Script(it[0], null, it[1]) }
        "msubsup" -> parts(e, 3).let { MathNode.Script(it[0], it[1], it[2]) }
        "munder" -> parts(e, 2).let { MathNode.Script(it[0], it[1], null, limits = true) }
        "mover" -> parts(e, 2).let { p ->
            val mark = (p[1] as? MathNode.Symbol)?.text
            if (mark != null && mark in setOf("¯", "‾", "^", "ˆ", "→", "~", "˜", "˙", "¨", "―")) MathNode.Accent(p[0], if (mark == "^") "ˆ" else if (mark == "~") "˜" else if (mark == "‾" || mark == "―") "¯" else mark)
            else MathNode.Script(p[0], null, p[1], limits = true)
        }
        "munderover" -> parts(e, 3).let { MathNode.Script(it[0], it[1], it[2], limits = true) }
        "mfenced" -> MathNode.Fenced(e["open"] ?: "(", MathNode.Row(e.elements.flatMapIndexed { i, c -> if (i == 0) listOf(node(c)) else listOf(MathNode.Symbol(","), node(c)) }), e["close"] ?: ")")
        "mtable" -> MathNode.Grid(e.elements.filter { it.local == "mtr" || it.local == "mlabeledtr" }.map { r -> r.elements.map(::row) })
        else -> throw Unknown()
    }
}
