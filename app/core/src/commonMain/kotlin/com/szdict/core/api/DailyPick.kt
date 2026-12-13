package com.szdict.core.api

/**
 * Deterministic word pick shared by the Word of the Day card and the widgets (SET-063): the
 * candidates are dealt as a shuffled deck, one per time slot, so no word comes back until every
 * candidate has been shown. Nothing is stored: the slot number alone decides the word.
 */
object DailyPick {
    /** splitmix64, exactly as specified in SET-063 (unsigned 64-bit, wrap-around). */
    fun splitmix64(x: ULong): ULong {
        var z = x + GOLDEN
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return z xor (z shr 31)
    }

    /**
     * A cycle's shuffle seed: `cycle XOR (levelMask << 32) XOR (intervalHours << 40)` on 64-bit
     * two's complement, so the levels and the interval each give their own order.
     */
    fun seed(cycle: Long, levelMask: Int, intervalHours: Int = DAY_HOURS): ULong =
        cycle.toULong() xor ((levelMask.toULong() and 0x7FuL) shl 32) xor ((intervalHours.toULong() and 0xFFuL) shl 40)

    /** The update intervals a widget offers, in hours; each divides a day, so slots start at local midnight. */
    val INTERVALS: List<Int> = listOf(1, 2, 3, 4, 6, 8, 12, 24)

    const val DAY_HOURS: Int = 24

    /**
     * SET-063: the time slot of a local date and hour: `floor((epochDay * 24 + hour) / intervalHours)`.
     * With the daily interval this is the epoch day itself.
     */
    fun slot(epochDay: Long, hour: Int, intervalHours: Int = DAY_HOURS): Long =
        (epochDay * DAY_HOURS + hour).floorDiv(intervalHours.coerceIn(1, DAY_HOURS).toLong())

    /**
     * SET-063: how far into the cycle's deck a widget's [variant] reads, for [n] candidates: the
     * share 0, ½, ¼, ¾, ⅛, ⅝, ⅜, ⅞… of the deck (the base-2 van der Corput sequence), so each new
     * variant falls in the widest gap left by the ones before it and none of them ever moves.
     */
    fun offset(variant: Int, n: Int): Int {
        if (variant <= 0 || n <= 0) return 0
        var v = variant
        var numerator = 0L
        var denominator = 1L
        while (v > 0) {
            numerator = numerator * 2 + (v and 1)
            denominator *= 2
            v = v shr 1
        }
        return (numerator * n / denominator).toInt()
    }

    /**
     * Index into the candidate list (sorted by entry id, de-duplicated) for [slot], or -1 when
     * [candidateCount] is 0. Slot `s` is position `s mod n` of cycle `floor(s / n)`'s shuffle, so
     * every candidate appears once per cycle; a cycle never opens with the word the last one ended on.
     * A [variant] reads the same deck [offset] places further on, wrapping within the cycle, so
     * widgets with different variants never show the same word at once; variant 0 is the plain pick.
     */
    fun index(slot: Long, levelMask: Int, candidateCount: Int, intervalHours: Int = DAY_HOURS, variant: Int = 0): Int {
        val n = candidateCount
        if (n <= 0) return -1
        if (n == 1) return 0
        if (n == 2) return (slot + offset(variant, 2)).mod(2)   // a two-word deck alternates, which is what any shuffle allows
        val cycle = slot.floorDiv(n.toLong())
        val position = ((slot.mod(n.toLong()) + offset(variant, n)) % n).toInt()
        val deck = deck(cycle, levelMask, n, intervalHours)
        if (position <= 1) {
            // The swap touches the first two places only, so the previous cycle's last word is its plain shuffle's.
            val previousLast = deck(cycle - 1, levelMask, n, intervalHours)[n - 1]
            if (deck[0] == previousLast) return deck[1 - position]
        }
        return deck[position]
    }

    /**
     * Fisher–Yates over `0 until n`: for `i` from `n - 1` down to 1, swap `i` with
     * `j = r mod (i + 1)`, where the k-th draw (k from 0) is `splitmix64(seed + k * GOLDEN)`.
     */
    fun deck(cycle: Long, levelMask: Int, n: Int, intervalHours: Int = DAY_HOURS): IntArray {
        val order = IntArray(n) { it }
        val seed = seed(cycle, levelMask, intervalHours)
        var k = 0uL
        for (i in n - 1 downTo 1) {
            val j = (splitmix64(seed + k * GOLDEN) % (i + 1).toULong()).toInt()
            k++
            val t = order[i]
            order[i] = order[j]
            order[j] = t
        }
        return order
    }

    private const val GOLDEN: ULong = 0x9E3779B97F4A7C15uL

    /** Full level mask (all seven levels) used by the in-app Word of the Day card (SRCH-115). */
    const val ALL_LEVELS: Int = 0x7F
}
