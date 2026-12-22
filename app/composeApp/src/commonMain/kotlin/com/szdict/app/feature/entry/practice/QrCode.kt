package com.szdict.app.feature.entry.practice

import kotlin.math.abs

/**
 * A QR code (ISO/IEC 18004) of some bytes, byte mode at error correction level M, the smallest
 * version that holds them, for the practice sheet's link back to the word page (MED-090). Drawn on
 * the device, so a sheet needs no network and no QR library.
 */
internal class QrCode private constructor(val size: Int, private val dark: Array<BooleanArray>) {
    /** True for a dark module at column [x], row [y]. */
    fun isDark(x: Int, y: Int): Boolean = dark[y][x]

    companion object {
        fun encode(text: String): QrCode = encode(text.encodeToByteArray())

        fun encode(data: ByteArray): QrCode {
            val version = (1..40).firstOrNull { capacityBits(it) >= headerBits(it) + data.size * 8 }
                ?: throw IllegalArgumentException("Too long for a QR code: ${data.size} bytes")
            val codewords = dataCodewords(data, version)
            val all = addEccAndInterleave(codewords, version)
            return Builder(version).build(all)
        }

        // Level M, versions 1–40 (index 0 unused).
        private val ECC_PER_BLOCK = intArrayOf(
            -1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26,
            26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
        )
        private val BLOCKS = intArrayOf(
            -1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16,
            17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49,
        )
        private const val FORMAT_LEVEL_M = 0

        private fun headerBits(version: Int) = 4 + if (version < 10) 8 else 16

        internal fun rawDataModules(version: Int): Int {
            var result = (16 * version + 128) * version + 64
            if (version >= 2) {
                val align = version / 7 + 2
                result -= (25 * align - 10) * align - 55
                if (version >= 7) result -= 36
            }
            return result
        }

        private fun dataCodewordCount(version: Int) = rawDataModules(version) / 8 - ECC_PER_BLOCK[version] * BLOCKS[version]

        private fun capacityBits(version: Int) = dataCodewordCount(version) * 8

        private fun dataCodewords(data: ByteArray, version: Int): ByteArray {
            val bits = BitBuffer()
            bits.append(0b0100, 4)
            bits.append(data.size, if (version < 10) 8 else 16)
            for (b in data) bits.append(b.toInt() and 0xFF, 8)
            val capacity = capacityBits(version)
            bits.append(0, minOf(4, capacity - bits.size))
            bits.append(0, (8 - bits.size % 8) % 8)
            var pad = 0xEC
            while (bits.size < capacity) {
                bits.append(pad, 8)
                pad = pad xor 0xEC xor 0x11
            }
            return bits.toBytes()
        }

        private fun addEccAndInterleave(data: ByteArray, version: Int): ByteArray {
            val blocks = BLOCKS[version]
            val eccLen = ECC_PER_BLOCK[version]
            val raw = rawDataModules(version) / 8
            val shortBlocks = blocks - raw % blocks
            val shortLen = raw / blocks
            val divisor = rsDivisor(eccLen)
            val out = ArrayList<ByteArray>(blocks)
            var k = 0
            for (i in 0 until blocks) {
                val len = shortLen - eccLen + if (i < shortBlocks) 0 else 1
                val dat = data.copyOfRange(k, k + len)
                k += len
                val ecc = rsRemainder(dat, divisor)
                val block = ByteArray(shortLen + 1)
                dat.copyInto(block, 0)
                ecc.copyInto(block, block.size - eccLen)
                out += block
            }
            val result = ByteArray(raw)
            var n = 0
            for (i in 0 until shortLen + 1) {
                for (j in 0 until blocks) {
                    // The short blocks' placeholder byte is skipped.
                    if (i != shortLen - eccLen || j >= shortBlocks) result[n++] = out[j][i]
                }
            }
            return result
        }

        private fun gfMultiply(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z and 0xFF
        }

        private fun rsDivisor(degree: Int): IntArray {
            val result = IntArray(degree)
            result[degree - 1] = 1
            var root = 1
            for (i in 0 until degree) {
                for (j in result.indices) {
                    result[j] = gfMultiply(result[j], root)
                    if (j + 1 < result.size) result[j] = result[j] xor result[j + 1]
                }
                root = gfMultiply(root, 0x02)
            }
            return result
        }

        private fun rsRemainder(data: ByteArray, divisor: IntArray): ByteArray {
            val result = IntArray(divisor.size)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor result[0]
                for (i in 0 until result.size - 1) result[i] = result[i + 1]
                result[result.size - 1] = 0
                for (i in result.indices) result[i] = result[i] xor gfMultiply(divisor[i], factor)
            }
            return ByteArray(result.size) { result[it].toByte() }
        }

        internal fun alignmentPositions(version: Int): IntArray {
            if (version == 1) return IntArray(0)
            val count = version / 7 + 2
            val size = version * 4 + 17
            val step = (version * 8 + count * 3 + 5) / (count * 4 - 4) * 2
            val result = IntArray(count)
            result[0] = 6
            var pos = size - 7
            for (i in count - 1 downTo 1) {
                result[i] = pos
                pos -= step
            }
            return result
        }
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        val size: Int get() = bits.size
        fun append(value: Int, length: Int) {
            for (i in length - 1 downTo 0) bits += (value ushr i) and 1 != 0
        }
        fun toBytes(): ByteArray = ByteArray(bits.size / 8) { i ->
            var b = 0
            for (j in 0 until 8) if (bits[i * 8 + j]) b = b or (0x80 ushr j)
            b.toByte()
        }
    }

    private class Builder(private val version: Int) {
        val size = version * 4 + 17
        val modules = Array(size) { BooleanArray(size) }
        val function = Array(size) { BooleanArray(size) }

        fun set(x: Int, y: Int, dark: Boolean) {
            modules[y][x] = dark
            function[y][x] = true
        }

        fun build(codewords: ByteArray): QrCode {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            finder(3, 3)
            finder(size - 4, 3)
            finder(3, size - 4)
            val align = alignmentPositions(version)
            val last = align.size - 1
            for (i in align.indices) for (j in align.indices) {
                if (i == 0 && j == 0 || i == 0 && j == last || i == last && j == 0) continue
                for (dy in -2..2) for (dx in -2..2) set(align[i] + dx, align[j] + dy, maxOf(abs(dx), abs(dy)) != 1)
            }
            format(0)
            versionBits()
            place(codewords)
            var best = 0
            var bestScore = Int.MAX_VALUE
            for (mask in 0 until 8) {
                applyMask(mask)
                format(mask)
                val score = penalty()
                if (score < bestScore) {
                    best = mask
                    bestScore = score
                }
                applyMask(mask)   // undoes it
            }
            applyMask(best)
            format(best)
            return QrCode(size, modules)
        }

        private fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) {
                    val d = maxOf(abs(dx), abs(dy))
                    set(x, y, d != 2 && d != 4)
                }
            }
        }

        private fun format(mask: Int) {
            val data = FORMAT_LEVEL_M shl 3 or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = (data shl 10 or rem) xor 0x5412
            fun bit(i: Int) = (bits ushr i) and 1 != 0
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9 until 15) set(14 - i, 8, bit(i))
            for (i in 0 until 8) set(size - 1 - i, 8, bit(i))
            for (i in 8 until 15) set(8, size - 15 + i, bit(i))
            set(8, size - 8, true)
        }

        private fun versionBits() {
            if (version < 7) return
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = version shl 12 or rem
            for (i in 0 until 18) {
                val dark = (bits ushr i) and 1 != 0
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, dark)
                set(b, a, dark)
            }
        }

        private fun place(data: ByteArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0..1) {
                        val x = right - j
                        val upward = (right + 1) and 2 == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!function[y][x] && i < data.size * 8) {
                            modules[y][x] = (data[i ushr 3].toInt() ushr (7 - (i and 7))) and 1 != 0
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        private fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                if (function[y][x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert) modules[y][x] = !modules[y][x]
            }
        }

        /** The standard's four penalty rules; any mask decodes, the lowest score scans best. */
        private fun penalty(): Int {
            var score = 0
            fun at(x: Int, y: Int, columns: Boolean) = if (columns) modules[x][y] else modules[y][x]
            for (columns in listOf(false, true)) {
                for (y in 0 until size) {
                    var run = 1
                    for (x in 1 until size) {
                        if (at(x, y, columns) == at(x - 1, y, columns)) {
                            run++
                        } else {
                            if (run >= 5) score += run - 2
                            run = 1
                        }
                    }
                    if (run >= 5) score += run - 2
                    // 1:1:3:1:1 finder-like patterns with four light modules on either side.
                    for (x in 0..size - 7) {
                        val p = at(x, y, columns) && !at(x + 1, y, columns) && at(x + 2, y, columns) && at(x + 3, y, columns) &&
                            at(x + 4, y, columns) && !at(x + 5, y, columns) && at(x + 6, y, columns)
                        if (!p) continue
                        val before = (x - 4 until x).all { it < 0 || !at(it, y, columns) }
                        val after = (x + 7 until x + 11).all { it >= size || !at(it, y, columns) }
                        if (before || after) score += 40
                    }
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = modules[y][x]
                if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) score += 3
            }
            val total = size * size
            val darkCount = modules.sumOf { row -> row.count { it } }
            val k = (abs(darkCount * 20 - total * 10) + total - 1) / total - 1
            return score + k * 10
        }
    }
}
