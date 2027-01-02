package com.szdict.core.engine

import kotlin.math.exp
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Proposal C of pipeline/word_choice: for each word of the finished cut that has several dictionary entries, a small
 * network gives every entry a probability from the whole sentence. Pure Kotlin, no I/O. Not safe to construct on the
 * main thread (it unpacks 1.4 MB); [choose] is safe from several threads at once.
 *
 * All positions are code points of one sentence, as in Segmenter.
 */
internal class WordChoice(model: ByteArray, tableJson: String) {
    /** A word of the cut. An unmatched stretch may be passed as one piece with [matched] false. */
    class Piece(val start: Int, val length: Int, val matched: Boolean)

    /** One possible answer: the entry to show, all entries it stands for, and its probability. */
    class Option(val entryId: Int, val entryIds: IntArray, val probability: Float)

    private class Choice(val row: Int, val flags: Int, val simplified: Int, val other: Int, val ids: IntArray)

    /** A matrix stored as one array per input, so that a zero input is skipped and the inner loop stays simple. */
    private class Linear(val inputs: Int, val outputs: Int, val byInput: Array<FloatArray>, val bias: FloatArray) {
        fun apply(x: FloatArray, from: Int = 0): FloatArray {
            val y = bias.copyOf()
            for (i in 0 until inputs) {
                val a = x[from + i]
                if (a != 0f) addScaled(y, byInput[i], a)
            }
            return y
        }
    }

    private class Block(val dilation: Int, val conv: Array<FloatArray>, val convBias: FloatArray, val mix: Linear, val scale: FloatArray, val shift: FloatArray)

    private val d: Int
    private val kernel: Int
    private val heads: Int
    private val charRow = HashMap<Int, Int>()
    private val alias = HashMap<Int, Int>()
    private val traditional = HashSet<Int>()
    private val simplified = HashSet<Int>()
    private val forms = HashMap<String, Array<Choice>>()
    private val temperature: Float

    // The two large matrices stay in 8 bits: one row is read per character or entry.
    private val charBytes: Int
    private val charScale: FloatArray
    private val entryBytes: Int
    private val entryScale: FloatArray
    private val data = model
    private val place: FloatArray
    private val blocks: List<Block>
    private val query: Linear
    private val key: Linear
    private val distance: FloatArray
    private val hidden: Linear
    private val output: Linear
    private val entryBias: FloatArray
    private val flagScore: FloatArray

    init {
        require(model.size > 8 && model[0] == 'W'.code.toByte() && model[1] == 'C'.code.toByte() && model[2] == 'C'.code.toByte() && model[3] == '1'.code.toByte()) { "not a word-choice model" }
        val headerLength = int(4)
        val header = Json.parseToJsonElement(model.decodeToString(8, 8 + headerLength)).jsonObject
        val cfg = header.getValue("cfg").jsonObject
        fun cfg(name: String) = cfg.getValue(name).jsonPrimitive.int
        d = cfg("d"); kernel = cfg("k"); heads = cfg("heads")
        header.getValue("chars").jsonPrimitive.content.cpArray().forEachIndexed { i, c -> charRow[c] = i + 2 }

        class Tensor(val rows: Int, val cols: Int, val values: FloatArray, val scale: FloatArray, val at: Int)
        val tensors = HashMap<String, Tensor>()
        var p = 8 + headerLength
        for (t in header.getValue("tensors").jsonArray) {
            val name = t.jsonArray[0].jsonPrimitive.content
            val shape = t.jsonArray[1].jsonArray.map { it.jsonPrimitive.int }
            val first = FloatArray(shape[0]) { Float.fromBits(int(p + 4 * it)) }
            p += 4 * shape[0]
            if (t.jsonArray[2].jsonPrimitive.content == "f") {
                tensors[name] = Tensor(shape[0], 1, first, first, p)
            } else {
                val cols = shape[1]
                val at = p
                val keep = name == "e.weight" || name == "E.weight"
                val v = if (keep) FloatArray(0) else FloatArray(shape[0] * cols) { model[at + it] * first[it / cols] }
                tensors[name] = Tensor(shape[0], cols, v, first, at)
                p += shape[0] * cols
            }
        }
        require(p == model.size) { "word-choice model has $p of ${model.size} bytes" }
        fun t(name: String) = tensors.getValue(name)
        fun linear(name: String): Linear {
            val w = t("$name.weight")
            return Linear(w.cols, w.rows, Array(w.cols) { c -> FloatArray(w.rows) { w.values[it * w.cols + c] } }, t("$name.bias").values)
        }
        t("e.weight").let { charBytes = it.at; charScale = it.scale }
        t("E.weight").let { entryBytes = it.at; entryScale = it.scale; require(it.cols == d) }
        place = t("t.weight").values
        blocks = List(cfg("layers")) { i ->
            val w = t("B.$i.dw.weight").values
            Block(DILATION[i], Array(kernel) { q -> FloatArray(d) { w[it * kernel + q] } }, t("B.$i.dw.bias").values, linear("B.$i.pw"), t("B.$i.n.weight").values, t("B.$i.n.bias").values)
        }
        query = linear("q"); key = linear("kk"); hidden = linear("o"); output = linear("o2")
        distance = t("rp.weight").values; entryBias = t("b.weight").values; flagScore = t("fl").values

        val table = Json.parseToJsonElement(tableJson).jsonObject
        require(table.getValue("format").jsonPrimitive.int == 1)
        temperature = table.getValue("temperature").jsonPrimitive.float
        fun text(name: String) = table.getValue(name).jsonPrimitive.content.cpArray()
        text("alias").let { a -> for (i in a.indices step 2) alias[a[i]] = a[i + 1] }
        text("trad").forEach { traditional.add(it) }
        text("simp").forEach { simplified.add(it) }
        for ((form, choices) in table.getValue("forms").jsonObject) forms[form] = Array(choices.jsonArray.size) {
            val c = choices.jsonArray[it].jsonArray
            fun n(i: Int) = c[i].jsonPrimitive.int
            Choice(n(0), n(1), n(2), n(3), (c[4] as JsonArray).map { id -> id.jsonPrimitive.int }.toIntArray())
        }
    }

    private fun int(at: Int) = (data[at].toInt() and 255) or (data[at + 1].toInt() and 255 shl 8) or (data[at + 2].toInt() and 255 shl 16) or (data[at + 3].toInt() shl 24)

    /** Whether [form] stands for several words, so that the sentence has to choose. */
    fun asks(form: String): Boolean = form in forms

    /**
     * The options of every piece of [sentence] that has a choice, most probable first; null for the others.
     * A piece with null keeps the entry the segmenter picked.
     */
    fun choose(sentence: IntArray, pieces: List<Piece>): List<List<Option>?> {
        val n = sentence.size
        val asked = arrayOfNulls<Array<Choice>>(pieces.size)
        var any = false
        for ((i, p) in pieces.withIndex()) if (p.matched) forms[string(sentence, p.start, p.length)]?.let { asked[i] = it; any = true }
        if (!any) return asked.map { null }
        val trad = sentence.count { it in traditional }
        val simp = sentence.count { it in simplified }

        // Every character: its vector plus where it stands in its word.
        val places = IntArray(n) { NOT_HANZI }
        for (p in pieces) {
            if (p.length == 1 || !p.matched) for (i in p.start until p.start + p.length) places[i] = SINGLE
            else for (i in 0 until p.length) places[p.start + i] = if (i == 0) FIRST else if (i == p.length - 1) LAST else INSIDE
        }
        var h = FloatArray(n * d)
        for (i in 0 until n) {
            val row = charRow[alias[sentence[i]] ?: sentence[i]] ?: UNKNOWN
            val from = charBytes + row * d
            val s = charScale[row]
            for (j in 0 until d) h[i * d + j] = data[from + j] * s + place[places[i] * d + j]
        }
        for (b in blocks) h = apply(b, h, n)
        val keys = Array(n) { key.apply(h, it * d) }

        return pieces.mapIndexed { i, p ->
            asked[i]?.let { choices ->
                val z = FloatArray(choices.size)
                val y = wordVector(h, keys, n, p.start, p.start + p.length - 1)
                for ((c, choice) in choices.withIndex()) {
                    if (choice.row < 0) { z[c] = -1e4f; continue }
                    val from = entryBytes + choice.row * d
                    var s = 0f
                    for (j in 0 until d) s += data[from + j] * y[j]
                    val flags = if (trad > simp) choice.flags else choice.flags and 1
                    z[c] = s * entryScale[choice.row] + entryBias[choice.row] + flagScore[flags]
                }
                val max = z.max()
                var sum = 0f
                for (c in z.indices) { z[c] = exp((z[c] - max) / temperature); sum += z[c] }
                choices.indices.map { c -> Option(if (simp > trad) choices[c].simplified else choices[c].other, choices[c].ids, z[c] / sum) }.sortedByDescending { it.probability }
            }
        }
    }

    /** Each character mixes with its neighbours at the block's distance, then its numbers with each other. */
    private fun apply(b: Block, h: FloatArray, n: Int): FloatArray {
        val out = FloatArray(n * d)
        val y = FloatArray(d)
        for (i in 0 until n) {
            b.convBias.copyInto(y)
            for (q in 0 until kernel) {
                val a = i + (q - kernel / 2) * b.dilation
                if (a < 0 || a >= n) continue
                addProduct(y, h, a * d, b.conv[q])
            }
            for (j in 0 until d) if (y[j] < 0f) y[j] = 0f
            val r = b.mix.apply(y)
            var mean = 0f
            for (j in 0 until d) { r[j] += h[i * d + j]; mean += r[j] }
            mean /= d
            var variance = 0f
            for (j in 0 until d) { val u = r[j] - mean; variance += u * u }
            val s = 1f / sqrt(variance / d + 1e-5f)
            for (j in 0 until d) out[i * d + j] = (r[j] - mean) * s * b.scale[j] + b.shift[j]
        }
        return out
    }

    /** The word's first and last character plus one look at the whole sentence. */
    private fun wordVector(h: FloatArray, keys: Array<FloatArray>, n: Int, first: Int, last: Int): FloatArray {
        val y = FloatArray(3 * d)
        h.copyInto(y, 0, first * d, first * d + d)
        h.copyInto(y, d, last * d, last * d + d)
        val q = query.apply(y)
        val size = d / heads
        val r = 1f / sqrt(size.toFloat())
        val s = FloatArray(n)
        for (u in 0 until heads) {
            var max = Float.NEGATIVE_INFINITY
            for (i in 0 until n) {
                var v = 0f
                for (j in u * size until (u + 1) * size) v += q[j] * keys[i][j]
                s[i] = v * r + distance[((i - first).coerceIn(-16, 16) + 16) * heads + u]
                if (s[i] > max) max = s[i]
            }
            var sum = 0f
            for (i in 0 until n) { s[i] = exp(s[i] - max); sum += s[i] }
            for (i in 0 until n) {
                val v = s[i] / sum
                for (j in u * size until (u + 1) * size) y[2 * d + j] += v * h[i * d + j]
            }
        }
        val z = hidden.apply(y)
        for (j in z.indices) if (z[j] < 0f) z[j] = 0f
        return output.apply(z)
    }

    private fun addProduct(y: FloatArray, h: FloatArray, from: Int, w: FloatArray) {
        for (j in w.indices) y[j] += h[from + j] * w[j]
    }

    private fun string(cps: IntArray, start: Int, length: Int) = cps.cpString(start, start + length)

    companion object {
        /** y += a * x, in a function of its own so that compilers turn it into vector instructions. */
        private fun addScaled(y: FloatArray, x: FloatArray, a: Float) {
            for (j in y.indices) y[j] += a * x[j]
        }

        private const val UNKNOWN = 1
        private const val SINGLE = 1
        private const val FIRST = 2
        private const val INSIDE = 3
        private const val LAST = 4
        private const val NOT_HANZI = 5
        private val DILATION = intArrayOf(1, 2, 4, 1, 2, 4)

        private fun String.cpArray(): IntArray = cps()
    }
}
