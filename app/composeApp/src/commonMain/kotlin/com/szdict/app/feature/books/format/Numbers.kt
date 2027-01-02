package com.szdict.app.feature.books.format

/** Numbers of seven bits a byte, and texts with their length before them. */
internal class NumberWriter(room: Int = 1 shl 16) {
    private var out = ByteArray(room)
    private var size = 0

    private fun room(more: Int) { if (size + more > out.size) out = out.copyOf(maxOf(size + more, out.size * 2)) }

    fun number(value: Int) {
        room(5)
        var rest = value
        while (rest and 0x7F.inv() != 0) { out[size++] = (rest and 0x7F or 0x80).toByte(); rest = rest ushr 7 }
        out[size++] = rest.toByte()
    }

    fun text(value: String) {
        val bytes = value.encodeToByteArray()
        number(bytes.size)
        room(bytes.size)
        bytes.copyInto(out, size)
        size += bytes.size
    }

    fun bytes(value: ByteArray) {
        room(value.size)
        value.copyInto(out, size)
        size += value.size
    }

    fun bytes(): ByteArray = out.copyOf(size)
}

/** Reads what [NumberWriter] wrote, from [at] on. */
internal class NumberReader(private val bytes: ByteArray, at: Int = 0) {
    var at = at
        private set
    val atEnd: Boolean get() = at == bytes.size

    fun number(): Int {
        var out = 0
        var shift = 0
        while (true) {
            val b = bytes[at++].toInt()
            out = out or ((b and 0x7F) shl shift)
            if (b >= 0) return out
            shift += 7
        }
    }

    fun text(): String {
        val size = number()
        return bytes.decodeToString(at, at + size).also { at += size }
    }
}
