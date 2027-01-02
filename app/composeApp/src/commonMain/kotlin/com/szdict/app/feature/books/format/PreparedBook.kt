package com.szdict.app.feature.books.format

/**
 * A book as it was read once, kept so that it opens at once from then on (TXT-114): a list of its chapters, then the
 * blocks of each. Opening it takes the list apart and nothing else, so a novel of 1,400 chapters opens like a short
 * story. Pictures stay in the book's own file.
 */
internal object PreparedBook {
    private const val MAGIC = "SZ pages 1"

    /** [stamp] names everything the copy depends on: the file, and the app that read it. */
    fun write(book: BookContent, stamp: String): ByteArray {
        val chapters = book.chapters.map { c -> NumberWriter(1 shl 12).also { it.blocks(c.blocks) }.bytes() }
        val notes = NumberWriter(1 shl 12).also { out ->
            out.number(book.notes.size)
            for ((id, blocks) in book.notes) { out.text(id); out.blocks(blocks) }
        }.bytes()
        val out = NumberWriter(chapters.sumOf { it.size } + notes.size + 64 * chapters.size + 1024)
        out.text(MAGIC)
        out.text(stamp)
        out.text(book.title)
        out.text(book.author)
        out.optional(book.coverPath)
        out.number(chapters.size)
        for ((i, c) in book.chapters.withIndex()) { out.text(c.title); out.number(c.length); out.number(chapters[i].size) }
        out.number(book.contents.size)
        for (e in book.contents) { out.text(e.title); out.number(e.level); out.number(e.chapter); out.number(e.block) }
        out.number(notes.size)
        out.bytes(notes)
        chapters.forEach(out::bytes)
        return out.bytes()
    }

    /** What [write] wrote for the same [stamp]; null for anything else, and the book is read again. [image]: see [BookContent.image]. */
    fun read(bytes: ByteArray, stamp: String, image: suspend (String) -> ByteArray?): BookContent? = runCatching {
        val from = NumberReader(bytes)
        if (from.text() != MAGIC || from.text() != stamp) return null
        val title = from.text()
        val author = from.text()
        val cover = from.optional()
        val listed = List(from.number()) { Triple(from.text(), from.number(), from.number()) }
        val contents = List(from.number()) { ContentsEntry(from.text(), from.number(), from.number(), from.number()) }
        val notes = from.number()
        val notesAt = from.at
        var at = notesAt + notes
        val chapters = listed.map { (name, length, size) ->
            val start = at
            at += size
            Chapter(name, length) { NumberReader(bytes, start).blocks() }
        }
        check(at == bytes.size && chapters.isNotEmpty())
        BookContent(title, author, chapters, LateNotes { NumberReader(bytes, notesAt).run { List(number()) { text() to blocks() }.toMap() } }, null, image, contents, cover)
    }.getOrNull()

    /** The notes, taken out of the copy when the first one is opened. */
    private class LateNotes(read: () -> Map<String, List<Block>>) : AbstractMap<String, List<Block>>() {
        private val all by lazy(read)
        override val entries get() = all.entries
        override fun get(key: String) = all[key]
        override fun containsKey(key: String) = key in all
    }

    // ---- blocks ----

    private fun NumberWriter.optional(text: String?) { flag(text != null); if (text != null) text(text) }
    private fun NumberReader.optional(): String? = if (flag()) text() else null
    private fun NumberWriter.flag(on: Boolean) = number(if (on) 1 else 0)
    private fun NumberReader.flag(): Boolean = number() == 1

    private fun NumberWriter.styled(text: BookText) {
        text(text.text)
        number(text.spans.size)
        for (s in text.spans) { number(s.start); number(s.end); number(s.kind.ordinal); optional(s.data) }
    }

    private fun NumberReader.styled(): BookText {
        val text = text()
        val spans = number()
        return BookText(text, if (spans == 0) emptyList() else List(spans) { StyleSpan(number(), number(), TextStyleKind.entries[number()], optional()) })
    }

    private fun NumberWriter.blocks(blocks: List<Block>) {
        number(blocks.size)
        for (b in blocks) when (b) {
            is Block.Paragraph -> { number(0); styled(b.text); number(b.quote); flag(b.verse); flag(b.centered) }
            is Block.Heading -> { number(1); number(b.level); styled(b.text) }
            is Block.ListItem -> { number(2); styled(b.text); text(b.marker); number(b.depth) }
            is Block.Image -> { number(3); optional(b.path); styled(b.caption) }
            is Block.Table -> { number(4); flag(b.header); number(b.rows.size); for (row in b.rows) { number(row.size); row.forEach { styled(it) } } }
            is Block.Formula -> { number(5); text(b.source); flag(b.math != null); b.math?.let { math(it) } }
            is Block.Code -> { number(6); text(b.text) }
            Block.Rule -> number(7)
        }
    }

    private fun NumberReader.blocks(): List<Block> = List(number()) {
        when (val kind = number()) {
            0 -> Block.Paragraph(styled(), number(), flag(), flag())
            1 -> Block.Heading(number(), styled())
            2 -> Block.ListItem(styled(), text(), number())
            3 -> Block.Image(optional(), styled())
            4 -> { val header = flag(); Block.Table(List(number()) { List(number()) { styled() } }, header) }
            5 -> { val source = text(); Block.Formula(if (flag()) math() else null, source) }
            6 -> Block.Code(text())
            7 -> Block.Rule
            else -> error("block $kind")
        }
    }

    private fun NumberWriter.maths(nodes: List<MathNode>) { number(nodes.size); nodes.forEach { math(it) } }
    private fun NumberReader.maths(): List<MathNode> = List(number()) { math() }
    private fun NumberWriter.maybe(node: MathNode?) { flag(node != null); if (node != null) math(node) }
    private fun NumberReader.maybe(): MathNode? = if (flag()) math() else null

    private fun NumberWriter.math(node: MathNode) {
        when (node) {
            is MathNode.Row -> { number(0); maths(node.items) }
            is MathNode.Symbol -> { number(1); text(node.text); flag(node.italic); flag(node.operator) }
            is MathNode.Fraction -> { number(2); math(node.top); math(node.bottom); flag(node.line) }
            is MathNode.Root -> { number(3); math(node.body); maybe(node.index) }
            is MathNode.Script -> { number(4); math(node.base); maybe(node.sub); maybe(node.sup); flag(node.limits) }
            is MathNode.Fenced -> { number(5); text(node.open); math(node.body); text(node.close) }
            is MathNode.Grid -> { number(6); flag(node.leftAligned); number(node.rows.size); node.rows.forEach { maths(it) } }
            is MathNode.Accent -> { number(7); math(node.body); text(node.mark) }
            is MathNode.Space -> { number(8); number(node.em.toRawBits()) }
        }
    }

    private fun NumberReader.math(): MathNode = when (val kind = number()) {
        0 -> MathNode.Row(maths())
        1 -> MathNode.Symbol(text(), flag(), flag())
        2 -> MathNode.Fraction(math(), math(), flag())
        3 -> MathNode.Root(math(), maybe())
        4 -> MathNode.Script(math(), maybe(), maybe(), flag())
        5 -> MathNode.Fenced(text(), math(), text())
        6 -> { val left = flag(); MathNode.Grid(List(number()) { maths() }, left) }
        7 -> MathNode.Accent(math(), text())
        8 -> MathNode.Space(Float.fromBits(number()))
        else -> error("formula $kind")
    }
}
