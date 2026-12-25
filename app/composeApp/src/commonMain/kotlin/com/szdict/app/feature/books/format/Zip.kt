package com.szdict.app.feature.books.format

import com.szdict.core.api.inflate

/** Reads a zip held in memory through its central directory. Entries are unpacked when asked for. */
class Zip private constructor(private val bytes: ByteArray, private val entries: Map<String, Entry>) {
    private class Entry(val method: Int, val flags: Int, val packed: Int, val size: Long, val header: Int)

    val names: Set<String> get() = entries.keys

    /** The unpacked entry, or null when there is none, it is encrypted, or it is damaged. */
    fun read(name: String): ByteArray? {
        val e = entries[name] ?: return null
        if (e.flags and 1 != 0 || e.size > MAX_ENTRY) return null
        return try {
            if (int(bytes, e.header) != LOCAL) return null
            val start = e.header + 30 + short(bytes, e.header + 26) + short(bytes, e.header + 28)
            if (start < 0 || e.packed < 0 || start + e.packed > bytes.size) return null
            val data = bytes.copyOfRange(start, start + e.packed)
            when (e.method) {
                0 -> data
                8 -> inflate(data)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun text(name: String): String? = read(name)?.let(::decodeMarkup)

    companion object {
        private const val LOCAL = 0x04034b50
        private const val CENTRAL = 0x02014b50
        private const val END = 0x06054b50
        /** One unpacked entry: more than any picture or chapter, less than what would exhaust a phone. */
        private const val MAX_ENTRY = 64L shl 20

        fun open(bytes: ByteArray): Zip? {
            var at = bytes.size - 22
            val lowest = maxOf(0, bytes.size - 22 - 0xFFFF)
            while (at >= lowest && int(bytes, at) != END) at--
            if (at < lowest || at < 0) return null
            val count = short(bytes, at + 10)
            var p = int(bytes, at + 16)
            val out = LinkedHashMap<String, Entry>()
            repeat(count) {
                if (p < 0 || p + 46 > bytes.size || int(bytes, p) != CENTRAL) return@repeat
                val nameLength = short(bytes, p + 28)
                if (p + 46 + nameLength > bytes.size) return@repeat
                val name = bytes.decodeToString(p + 46, p + 46 + nameLength)
                out[name] = Entry(
                    method = short(bytes, p + 10), flags = short(bytes, p + 8), packed = int(bytes, p + 20),
                    size = int(bytes, p + 24).toLong() and 0xFFFFFFFFL, header = int(bytes, p + 42),
                )
                p += 46 + nameLength + short(bytes, p + 30) + short(bytes, p + 32)
            }
            return if (out.isEmpty()) null else Zip(bytes, out)
        }

        private fun short(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
        private fun int(b: ByteArray, i: Int) = short(b, i) or (short(b, i + 2) shl 16)
    }
}
