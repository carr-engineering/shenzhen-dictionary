package com.szdict.app.feature.books.format

/**
 * Writes a small SQLite database in memory, without a database engine: tables with a whole-number key, filled in the
 * order of the key. No indexes, and no row longer than a page, which is all an Anki deck needs (TXT-144).
 */
internal class SqliteFile {
    /** [columns] is the SQL between the brackets; the first column is the `INTEGER PRIMARY KEY`. */
    private class Table(val name: String, val columns: String, val rows: List<Pair<Long, List<Any?>>>)

    private val tables = ArrayList<Table>()

    /** [rows]: the key and the values of the other columns (Long, Int, String or null). */
    fun table(name: String, columns: String, rows: List<Pair<Long, List<Any?>>>) {
        require(rows.zipWithNext().all { (a, b) -> a.first < b.first }) { "keys must rise" }
        tables += Table(name, columns, rows)
    }

    private val pages = ArrayList<ByteArray>()

    fun bytes(): ByteArray {
        pages.clear()
        pages += ByteArray(PAGE)
        val schema = tables.mapIndexed { i, t ->
            val root = tree(t.rows.map { (key, values) -> key to cell(key, listOf(null) + values) })
            val sql = "CREATE TABLE ${t.name} (${t.columns})"
            i + 1L to cell(i + 1L, listOf("table", t.name, t.name, root, sql))
        }
        leaf(schema.map { it.second }, pages[0], HEADER)
        header(pages[0])
        val out = ByteArray(PAGE * pages.size)
        pages.forEachIndexed { i, p -> p.copyInto(out, i * PAGE) }
        return out
    }

    /** Writes the pages of a table and returns the number of its first one. */
    private fun tree(cells: List<Pair<Long, ByteArray>>): Int {
        var level = ArrayList<Pair<Long, Int>>()   // the highest key of each page, and its number
        var group = ArrayList<ByteArray>()
        var used = 8
        var last = 0L
        fun close() {
            pages += ByteArray(PAGE).also { leaf(group, it, 0) }
            level += last to pages.size
            group = ArrayList()
            used = 8
        }
        for ((key, cell) in cells) {
            if (used + cell.size + 2 > PAGE) close()
            require(used + cell.size + 2 <= PAGE) { "row too long" }
            group += cell
            used += cell.size + 2
            last = key
        }
        if (group.isNotEmpty() || level.isEmpty()) close()
        // A branch cell has at most 4 + 9 bytes and its pointer 2. No page is left with a single child.
        val most = (PAGE - 12) / 15
        while (level.size > 1) {
            val parts = (level.size + most - 1) / most
            val next = ArrayList<Pair<Long, Int>>()
            for (n in 0 until parts) {
                val children = level.subList(level.size * n / parts, level.size * (n + 1) / parts)
                pages += ByteArray(PAGE).also { branch(children, it) }
                next += children.last().first to pages.size
            }
            level = next
        }
        return level.single().second
    }

    private fun leaf(cells: List<ByteArray>, page: ByteArray, at: Int) = fill(page, at, 0x0D, 8, cells)

    private fun branch(children: List<Pair<Long, Int>>, page: ByteArray) {
        fill(page, 0, 0x05, 12, children.dropLast(1).map { (key, child) -> Bytes().apply { number(child.toLong(), 4); varint(key) }.array() })
        put(page, 8, children.last().second, 4)
    }

    private fun fill(page: ByteArray, at: Int, kind: Int, head: Int, cells: List<ByteArray>) {
        var end = PAGE
        cells.forEachIndexed { i, c ->
            end -= c.size
            check(end >= at + head + 2 * cells.size) { "page too full" }
            c.copyInto(page, end)
            put(page, at + head + 2 * i, end, 2)
        }
        page[at] = kind.toByte()
        put(page, at + 3, cells.size, 2)
        put(page, at + 5, end, 2)
    }

    /** A row: its length, its key, the type of each value, the values. */
    private fun cell(key: Long, values: List<Any?>): ByteArray {
        val types = Bytes()
        val body = Bytes()
        for (v in values) when (v) {
            null -> types.varint(0)
            is String -> v.encodeToByteArray().let { types.varint(13L + 2 * it.size); body.bytes(it) }
            is Int, is Long -> (v as Number).toLong().let { n ->
                if (n in Int.MIN_VALUE..Int.MAX_VALUE) { types.varint(4); body.number(n, 4) } else { types.varint(6); body.number(n, 8) }
            }
            else -> error("no such type")
        }
        // The length of the types counts itself.
        val head = if (types.size + 1 < 128) types.size + 1 else types.size + 2
        val row = Bytes().apply { varint(head.toLong()); bytes(types.array()); bytes(body.array()) }
        return Bytes().apply { varint(row.size.toLong()); varint(key); bytes(row.array()) }.array()
    }

    private fun header(page: ByteArray) {
        "SQLite format 3\u0000".encodeToByteArray().copyInto(page)
        put(page, 16, PAGE, 2)
        page[18] = 1; page[19] = 1
        page[21] = 64; page[22] = 32; page[23] = 32
        put(page, 24, 1, 4)            // change counter
        put(page, 28, pages.size, 4)
        put(page, 40, 1, 4)            // schema cookie
        put(page, 44, 4, 4)            // schema format
        put(page, 56, 1, 4)            // UTF-8
        put(page, 92, 1, 4)            // the change counter the size above is valid for
        put(page, 96, 3_045_000, 4)
    }

    private fun put(page: ByteArray, at: Int, value: Int, size: Int) {
        for (i in 0 until size) page[at + i] = (value shr 8 * (size - 1 - i)).toByte()
    }

    private companion object {
        const val PAGE = 16_384
        const val HEADER = 100
    }
}

/** Bytes that grow; numbers have their highest byte first. */
private class Bytes {
    private var data = ByteArray(64)
    var size = 0
        private set

    fun byte(b: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = b.toByte()
    }

    fun bytes(b: ByteArray) {
        if (size + b.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + b.size))
        b.copyInto(data, size)
        size += b.size
    }

    fun number(n: Long, length: Int) { for (i in length - 1 downTo 0) byte((n shr 8 * i).toInt() and 0xFF) }

    /** SQLite's own: seven bits a byte, the highest first. Keys and lengths here stay below 2^56. */
    fun varint(n: Long) {
        require(n in 0 until (1L shl 56))
        var shift = 49
        while (shift > 0 && n shr shift == 0L) shift -= 7
        while (shift > 0) { byte((n shr shift).toInt() and 0x7F or 0x80); shift -= 7 }
        byte(n.toInt() and 0x7F)
    }

    fun array(): ByteArray = data.copyOf(size)
}

/** A zip of files that are stored as they are. */
internal fun storedZip(files: List<Pair<String, ByteArray>>): ByteArray {
    val out = Bytes()
    fun little(n: Int, length: Int) { for (i in 0 until length) out.byte(n ushr 8 * i and 0xFF) }
    // 1 January 1980, the first day a zip knows; the version that can read it, then no flags, method, time and date.
    fun common(name: ByteArray, data: ByteArray, sum: Int) {
        little(20, 2); little(0, 2); little(0, 2); little(0, 2); little(0x21, 2)
        little(sum, 4); little(data.size, 4); little(data.size, 4); little(name.size, 2); little(0, 2)
    }
    val sums = files.map { crc32(it.second) }
    val at = files.mapIndexed { i, (name, data) ->
        val start = out.size
        val n = name.encodeToByteArray()
        little(0x04034b50, 4); common(n, data, sums[i]); out.bytes(n); out.bytes(data)
        start
    }
    val central = out.size
    files.forEachIndexed { i, (name, data) ->
        val n = name.encodeToByteArray()
        little(0x02014b50, 4); little(20, 2); common(n, data, sums[i]); little(0, 2); little(0, 2); little(0, 2); little(0, 4); little(at[i], 4); out.bytes(n)
    }
    val size = out.size - central
    little(0x06054b50, 4); little(0, 2); little(0, 2); little(files.size, 2); little(files.size, 2); little(size, 4); little(central, 4); little(0, 2)
    return out.array()
}

internal fun crc32(data: ByteArray): Int {
    val table = IntArray(256) { n -> var c = n; repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor -0x12477ce0 else c ushr 1 }; c }
    var c = -1
    for (b in data) c = table[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
    return c.inv()
}
