package com.szdict.app.feature.books.format

import kotlinx.coroutines.yield

/** Reads EPUB 2 and 3 (TXT-110). */
internal object Epub {
    private const val ENCRYPTION = "META-INF/encryption.xml"
    /** Scrambled fonts are not a lock: the app does not use a book's fonts. */
    private val FONT_ALGORITHMS = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")

    /** Which lock keeps the book's text closed (TXT-113), or null when it can be read. */
    fun lock(zip: Zip): BookProblem? {
        val encryption = zip.text(ENCRYPTION)?.let(Markup::parse)
        val locked = encryption?.all("encrypteddata").orEmpty().any { data ->
            val algorithm = data.all("encryptionmethod").firstOrNull()?.get("algorithm")
            algorithm !in FONT_ALGORITHMS
        }
        if (!locked) return null
        val names = zip.names
        return when {
            "META-INF/license.lcpl" in names -> BookProblem.LOCKED_PASSWORD
            "META-INF/sinf.xml" in names -> BookProblem.LOCKED_APPLE
            "META-INF/rights.xml" in names -> BookProblem.LOCKED_ADOBE
            else -> BookProblem.LOCKED
        }
    }

    private class Item(val path: String, val type: String, val properties: String)

    suspend fun read(zip: Zip): BookContent {
        lock(zip)?.let { throw BookException(it) }
        val container = zip.text("META-INF/container.xml")?.let(Markup::parse) ?: throw BookException(BookProblem.DAMAGED)
        val opfPath = container.first("rootfile")?.get("full-path") ?: throw BookException(BookProblem.DAMAGED)
        val opf = zip.text(opfPath)?.let(Markup::parse) ?: throw BookException(BookProblem.DAMAGED)
        val base = opfPath.substringBeforeLast('/', "")
        val metadata = opf.first("metadata")
        val metas = metadata?.all("meta").orEmpty()
        if (metas.any { it["property"] == "rendition:layout" && it.textContent.trim() == "pre-paginated" } || metas.any { it["name"] == "fixed-layout" && it["content"] == "true" }) {
            throw BookException(BookProblem.FIXED_LAYOUT)
        }
        val items = LinkedHashMap<String, Item>()
        opf.first("manifest")?.all("item").orEmpty().forEach { e ->
            val id = e["id"] ?: return@forEach
            items[id] = Item(resolvePath(base, e["href"] ?: return@forEach), e["media-type"].orEmpty(), e["properties"].orEmpty())
        }
        val spine = opf.first("spine")
        val order = spine?.all("itemref").orEmpty().filter { it["linear"] != "no" }.mapNotNull { items[it["idref"]] }
        val nav = items.values.firstOrNull { "nav" in it.properties.split(' ') }
        val coverPath = coverPath(items, metas, opf, base, zip)

        // Every reading file becomes blocks in one run; the contents list then says where chapters begin.
        val blocks = ArrayList<Block>()
        val anchors = HashMap<String, Int>()
        val noteRefs = LinkedHashSet<String>()
        val documents = HashMap<String, Element>()
        for (item in order) {
            if (item === nav && order.size > 1) continue
            val document = zip.text(item.path)?.let(Markup::parse) ?: continue
            documents[item.path] = document
            val dir = item.path.substringBeforeLast('/', "")
            val html = HtmlBlocks { ref -> resolveReference(item.path, dir, ref) }
            html.add(document.first("body") ?: document, item.path)
            val offset = blocks.size
            html.anchors.forEach { (k, v) -> if (k !in anchors) anchors[k] = v + offset }
            noteRefs += html.noteRefs
            blocks += html.blocks
            yield()
        }
        if (blocks.none { b -> b.texts.any { !it.isBlank } }) throw BookException(BookProblem.EMPTY)

        val contents = nav?.let { navigation(zip, it.path) }?.takeIf { it.isNotEmpty() }
            ?: (items[spine?.get("toc")] ?: items.values.firstOrNull { it.type == "application/x-dtbncx+xml" })?.let { ncx(zip, it.path) }.orEmpty()
        val points = contents.mapNotNull { (title, target) -> (anchors[target] ?: anchors[target.substringBefore('#')])?.let { it to title } }
        val files = order.mapNotNull { anchors[it.path] }.distinct()
        // Project Gutenberg makes its Chinese EPUBs out of plain text and leaves the chapters unmarked.
        val divided = divide(blocks, points, files, coverPath)
        val whole = divided.sumOf { it.length }
        val unmarked = whole > 5_000 && divided.size <= whole / CHAPTER_LIMIT + 3 && documents.values.any { d -> "x-ebookmaker" in d.first("body")?.get("class").orEmpty() }
        val plain = if (!unmarked) null else PlainText.read(
            order.mapNotNull { documents[it.path] }.joinToString("\n\n") { d -> d.elementsOfText().joinToString("\n\n") { it.textContent.trim('\n') } }, "",
        ).chapters
        val chapters = if (plain != null && plain.size >= 3 && plain.size > 2 * divided.size && plain.sumOf { it.length } > whole * 0.95) plain else divided
        return BookContent(
            title = metadata?.all("title")?.firstOrNull()?.textContent.orEmpty().clean(),
            author = metadata?.all("creator").orEmpty().map { it.textContent.clean() }.filter { it.isNotEmpty() }.distinct().joinToString(", "),
            chapters = chapters,
            notes = notes(zip, documents, noteRefs),
            cover = coverPath?.let(zip::read),
            image = zip::read,
        )
    }

    private fun Element.elementsOfText(): List<Element> = buildList { walk { if ((it.name == "p" || it.name in HEADINGS) && !ofGutenberg(it)) add(it) } }
    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6", "pre")

    private fun ofGutenberg(e: Element): Boolean = generateSequence(e) { it.parent }.any { it["id"].orEmpty().startsWith("pg-") }

    private fun coverPath(items: Map<String, Item>, metas: List<Element>, opf: Element, base: String, zip: Zip): String? {
        fun Item.isImage() = type.startsWith("image/") && type != "image/svg+xml"
        items.values.firstOrNull { "cover-image" in it.properties && it.isImage() }?.let { return it.path }
        metas.firstOrNull { it["name"] == "cover" }?.get("content")?.let { id -> (items[id] ?: items.values.firstOrNull { it.path.endsWith(id) })?.takeIf { it.isImage() }?.let { return it.path } }
        // The guide names a page that shows the cover.
        opf.first("guide")?.all("reference")?.firstOrNull { it["type"] == "cover" }?.get("href")?.let { href ->
            val page = resolvePath(base, href.substringBefore('#'))
            val document = zip.text(page)?.let(Markup::parse)
            val source = document?.let { (it.all("img").firstOrNull()?.get("src")) ?: it.all("image").firstOrNull()?.get("xlink:href") }
            if (source != null) return resolvePath(page.substringBeforeLast('/', ""), source)
        }
        return items.values.firstOrNull { it.isImage() && "cover" in it.path.substringAfterLast('/').lowercase() }?.path
    }

    private fun navigation(zip: Zip, path: String): List<Pair<String, String>> {
        val document = zip.text(path)?.let(Markup::parse) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "")
        val nav = document.all("nav").let { all -> all.firstOrNull { "toc" in it["epub:type"].orEmpty() } ?: all.firstOrNull() } ?: return emptyList()
        return nav.all("a").mapNotNull { a -> a["href"]?.let { a.textContent.clean() to resolveReference(path, dir, it) } }.filter { it.first.isNotEmpty() }
    }

    private fun ncx(zip: Zip, path: String): List<Pair<String, String>> {
        val document = zip.text(path)?.let(Markup::parse) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "")
        return document.all("navpoint").mapNotNull { p ->
            val title = p.child("navlabel")?.textContent?.clean().orEmpty()
            val source = p.child("content")?.get("src") ?: return@mapNotNull null
            if (title.isEmpty()) null else title to resolveReference(path, dir, source)
        }
    }

    private fun notes(zip: Zip, documents: MutableMap<String, Element>, refs: Set<String>): Map<String, List<Block>> {
        val out = HashMap<String, List<Block>>()
        for ((file, targets) in refs.groupBy { it.substringBefore('#') }) {
            val document = documents[file] ?: zip.text(file)?.let(Markup::parse) ?: continue
            val byId = HashMap<String, Element>()
            document.walk { e -> (e["id"] ?: if (e.name == "a") e["name"] else null)?.let { byId.getOrPut(it) { e } } }
            for (target in targets) {
                var e: Element = byId[target.substringAfter('#')] ?: continue
                // The id often sits on the link back; the note is the block around it.
                while (e.name !in NOTE_BLOCKS && e.parent != null && e.parent!!.name != "body") e = e.parent!!
                val html = HtmlBlocks { it }
                html.add(Element("body", emptyMap(), null).also { it.children += if (e.name == "aside") Element("div", emptyMap(), null).also { d -> d.children += e.children } else e }, file)
                html.blocks.filter { b -> b.texts.any { !it.isBlank } }.takeIf { it.isNotEmpty() }?.let { out[target] = it }
            }
        }
        return out
    }

    private val NOTE_BLOCKS = setOf("p", "div", "li", "aside", "dd", "section", "td", "blockquote", "body")

    private fun resolveReference(file: String, dir: String, ref: String): String {
        val fragment = ref.substringAfter('#', "")
        val path = ref.substringBefore('#')
        val target = if (path.isEmpty()) file else resolvePath(dir, path)
        return if (fragment.isEmpty()) target else "$target#${percentDecoded(fragment)}"
    }
}

/** Joins a relative reference to a folder inside the zip, with `..` and `%20`. */
internal fun resolvePath(dir: String, ref: String): String {
    val parts = ArrayList<String>()
    if (!ref.startsWith("/") && dir.isNotEmpty()) parts += dir.split('/')
    for (p in percentDecoded(ref.substringBefore('?')).split('/')) when (p) {
        "", "." -> Unit
        ".." -> parts.removeLastOrNull()
        else -> parts += p
    }
    return parts.joinToString("/")
}

private fun percentDecoded(s: String): String {
    if ('%' !in s) return s
    val source = s.encodeToByteArray()
    val out = ArrayList<Byte>(source.size)
    var i = 0
    while (i < source.size) {
        val hex = if (source[i] == '%'.code.toByte() && i + 2 < source.size) source.decodeToString(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) { out += hex.toByte(); i += 3 } else out += source[i++]
    }
    return out.toByteArray().decodeToString()
}

internal fun String.clean(): String = replace(Regex("[\\s\u00A0]+"), " ").trim()

/** Longest run of one chapter before it is split where a paragraph ends. */
internal const val CHAPTER_LIMIT = 60_000

/**
 * Cuts [blocks] into chapters at the [points] of the contents list (block index, title), or at the starts of the book's
 * [files] without one. Text before the first point stays readable; a cover page and empty pages go.
 */
internal fun divide(blocks: List<Block>, points: List<Pair<Int, String>>, files: List<Int>, coverPath: String?): List<Chapter> {
    val cuts = LinkedHashMap<Int, String?>()
    if (points.isNotEmpty()) points.sortedBy { it.first }.forEach { (at, title) -> if (at !in cuts) cuts[at] = title }
    else files.forEach { cuts[it] = null }
    if (0 !in cuts) cuts[0] = null
    val starts = cuts.keys.sorted()
    val out = ArrayList<Chapter>()
    var held: List<Block> = emptyList()
    var heldTitle: String? = null
    for ((n, from) in starts.withIndex()) {
        if (from >= blocks.size) break
        val to = starts.getOrElse(n + 1) { blocks.size }.coerceAtMost(blocks.size)
        val own = blocks.subList(from, to)
        if (n == 0 && own.all { it is Block.Image && it.path == coverPath || it is Block.Rule }) continue
        if (own.isEmpty()) continue
        val part = held + own
        val title = listOfNotNull(heldTitle, cuts[from]).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        // A page with only a title (`Part One`) opens the chapter after it.
        if (n < starts.lastIndex && part.all { it is Block.Heading || it is Block.Rule }) { held = part; heldTitle = title.ifBlank { null }; continue }
        held = emptyList()
        heldTitle = null
        // Text before the first chapter has no title of its own; the reader calls it the beginning.
        val opening = n == 0 && points.isNotEmpty() && cuts[from] == null
        out += split(title.takeIf { it.isNotBlank() } ?: if (opening) "" else titleOf(part), part)
    }
    if (held.isNotEmpty()) out += Chapter(heldTitle ?: titleOf(held), held)
    return out.filter { c -> c.blocks.any { b -> b !is Block.Rule } }
}

internal fun titleOf(blocks: List<Block>): String =
    (blocks.firstOrNull { it is Block.Heading } as? Block.Heading)?.text?.text
        ?: blocks.firstNotNullOfOrNull { b -> b.texts.firstOrNull { !it.isBlank } }?.text?.take(24).orEmpty()

internal fun split(title: String, blocks: List<Block>): List<Chapter> {
    val whole = Chapter(title, blocks)
    if (whole.length <= CHAPTER_LIMIT) return listOf(whole)
    val out = ArrayList<Chapter>()
    var from = 0
    for (i in blocks.indices) {
        if (whole.starts[i + 1] - whole.starts[from] >= CHAPTER_LIMIT || i == blocks.lastIndex) {
            out += Chapter(if (out.isEmpty()) title else "$title (${out.size + 1})", blocks.subList(from, i + 1))
            from = i + 1
        }
    }
    return out
}
