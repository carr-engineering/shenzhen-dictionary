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

    /** What the package file says: what is in the book, and in which order. */
    private class Package(val opf: Element, val base: String, val metadata: Element?, val metas: List<Element>, val items: Map<String, Item>)

    private fun open(zip: Zip): Package {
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
        return Package(opf, base, metadata, metas, items)
    }

    fun cover(zip: Zip): ByteArray? = open(zip).run { coverPath(items, metas, opf, base, zip) }?.let(zip::read)

    suspend fun read(zip: Zip): BookContent {
        lock(zip)?.let { throw BookException(it) }
        val book = open(zip)
        val opf = book.opf
        val metadata = book.metadata
        val items = book.items
        val spine = opf.first("spine")
        val order = spine?.all("itemref").orEmpty().filter { it["linear"] != "no" }.mapNotNull { items[it["idref"]] }
        val nav = items.values.firstOrNull { "nav" in it.properties.split(' ') }
        val coverPath = coverPath(items, book.metas, opf, book.base, zip)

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
        val points = contents.mapNotNull { link -> (anchors[link.target] ?: anchors[link.target.substringBefore('#')])?.let { Point(it, link.title, link.level, link.linked) } }
        val files = order.mapNotNull { anchors[it.path] }.distinct()
        // Project Gutenberg makes its Chinese EPUBs out of plain text and leaves the chapters unmarked.
        val divided = divide(blocks, points, files, coverPath)
        val whole = divided.chapters.sumOf { it.length }
        val unmarked = whole > 5_000 && divided.chapters.size <= whole / CHAPTER_LIMIT + 3 && documents.values.any { d -> "x-ebookmaker" in d.first("body")?.get("class").orEmpty() }
        val plain = if (!unmarked) null else PlainText.read(
            order.mapNotNull { documents[it.path] }.joinToString("\n\n") { d -> d.elementsOfText().joinToString("\n\n") { it.textContent.trim('\n') } }, "",
        ).takeIf { it.chapters.size >= 3 && it.chapters.size > 2 * divided.chapters.size && it.length > whole * 0.95 }
        return BookContent(
            title = metadata?.all("title")?.firstOrNull()?.textContent.orEmpty().clean(),
            author = metadata?.all("creator").orEmpty().map { it.textContent.clean() }.filter { it.isNotEmpty() }.distinct().joinToString(", "),
            chapters = plain?.chapters ?: divided.chapters,
            notes = notes(zip, documents, noteRefs),
            cover = coverPath?.let(zip::read),
            image = { zip.read(it) },
            contents = plain?.contents ?: divided.contents,
            coverPath = coverPath,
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

    /** A line of the file's contents list; not [linked]: a heading over others, which leads where the first of them does. */
    private class Link(val title: String, val target: String, val level: Int, val linked: Boolean)

    private fun links(found: List<Triple<String, String?, Int>>): List<Link> {
        val out = ArrayList<Link>()
        for ((title, target, level) in found.asReversed()) {
            val to = target ?: out.lastOrNull()?.takeIf { it.level > level }?.target ?: continue
            if (title.isNotEmpty()) out += Link(title, to, level, linked = target != null)
        }
        return out.asReversed()
    }

    private fun navigation(zip: Zip, path: String): List<Link> {
        val document = zip.text(path)?.let(Markup::parse) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "")
        val nav = document.all("nav").let { all -> all.firstOrNull { "toc" in it["epub:type"].orEmpty() } ?: all.firstOrNull() } ?: return emptyList()
        val found = ArrayList<Triple<String, String?, Int>>()
        fun add(e: Element, level: Int) {
            for (c in e.elements) when (c.local) {
                "ol", "ul" -> add(c, level + 1)
                // A heading without a link stands beside its list: `<li><span>Part One</span><ol>…`.
                "span" -> if (c.first("a") == null && e.local == "li" && e.elements.any { it.local == "ol" || it.local == "ul" }) found += Triple(c.textContent.clean(), null, level) else add(c, level)
                "a" -> c["href"]?.let { found += Triple(c.textContent.clean(), resolveReference(path, dir, it), level) }
                else -> add(c, level)
            }
        }
        add(nav, 0)
        return links(found)
    }

    private fun ncx(zip: Zip, path: String): List<Link> {
        val document = zip.text(path)?.let(Markup::parse) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "")
        return links(document.all("navpoint").map { p ->
            val level = generateSequence(p.parent) { it.parent }.count { it.local == "navpoint" }
            Triple(p.child("navlabel")?.textContent?.clean().orEmpty(), p.child("content")?.get("src")?.takeIf { it.isNotBlank() }?.let { resolveReference(path, dir, it) }, level)
        })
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

internal class Divided(val chapters: List<Chapter>, val contents: List<ContentsEntry>)

/**
 * Cuts [blocks] into chapters at the [points] of the contents list, or at the starts of the book's
 * [files] without one. Text before the first point stays readable; a cover page and empty pages go.
 */
internal fun divide(blocks: List<Block>, points: List<Point>, files: List<Int>, coverPath: String?): Divided {
    val cuts = LinkedHashMap<Int, String?>()
    if (points.isNotEmpty()) points.filter { it.cuts }.sortedBy { it.at }.groupBy { it.at }.forEach { (at, here) -> cuts[at] = (here.firstOrNull { it.linked } ?: here.first()).title }
    else files.forEach { cuts[it] = null }
    if (0 !in cuts) cuts[0] = null
    val starts = cuts.keys.sorted()
    val out = ArrayList<Pair<Int, Chapter>>()   // with the block each begins at
    var held: List<Block> = emptyList()
    var heldTitle: String? = null
    for ((n, from) in starts.withIndex()) {
        if (from >= blocks.size) break
        val to = starts.getOrElse(n + 1) { blocks.size }.coerceAtMost(blocks.size)
        val own = blocks.subList(from, to)
        if (n == 0 && own.all { it is Block.Image && it.path == coverPath || it is Block.Rule }) continue
        if (own.isEmpty()) continue
        val begins = from - held.size
        val part = held + own
        val title = listOfNotNull(heldTitle, cuts[from]).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        // A page with only a title (`Part One`) opens the chapter after it.
        if (n < starts.lastIndex && part.all { it is Block.Heading || it is Block.Rule }) { held = part; heldTitle = title.ifBlank { null }; continue }
        held = emptyList()
        heldTitle = null
        // Text before the first chapter has no title of its own; the reader calls it the beginning.
        val opening = n == 0 && points.isNotEmpty() && cuts[from] == null
        var at = begins
        for (c in split(title.takeIf { it.isNotBlank() } ?: if (opening) "" else titleOf(part), part)) { out += at to c; at += c.blocks.size }
    }
    if (held.isNotEmpty()) out += blocks.size - held.size to Chapter(heldTitle ?: titleOf(held), held)
    val kept = out.filter { (_, c) -> c.blocks.any { b -> b !is Block.Rule } }
    val chapters = kept.map { it.second }
    return Divided(chapters, contentsOf(chapters, kept.map { it.first }, points))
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
