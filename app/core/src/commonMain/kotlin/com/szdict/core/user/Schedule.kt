package com.szdict.core.user

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** How an answer went, with the numbers FSRS gives them. */
enum class Grade(val rating: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

/**
 * When a flashcard comes back (CARD-020): FSRS-6 with its published default parameters and whole days. Only the first
 * answer of a day is given to it. [retention]: how likely a word is still to be known on the day it comes back; [longest]: the most days until then, 0 for no limit.
 */
class Schedule(private val retention: Double = 0.9, private val longest: Int = 0) {
    fun after(memory: Memory?, grade: Grade, today: Int): Memory {
        val stability: Double
        val difficulty: Double
        if (memory == null) {
            stability = W[grade.rating - 1]
            difficulty = firstDifficulty(grade).coerceIn(1.0, 10.0)
        } else {
            val recall = recall(memory, today)
            stability = if (grade == Grade.AGAIN) afterMiss(memory, recall) else afterRecall(memory, recall, grade)
            difficulty = nextDifficulty(memory.difficulty, grade)
        }
        val wrong = grade == Grade.AGAIN
        val kept = stability.coerceIn(MIN_STABILITY, MAX_DAYS.toDouble())
        return Memory(
            kept, difficulty, due = today + if (wrong) 1 else days(kept).let { if (longest > 0) minOf(it, longest) else it }, last = today, lastWrong = wrong,
            // A miss counts once the word had been learned; the misses of its first days are part of learning it.
            misses = (memory?.misses ?: 0) + if (wrong && memory != null && !memory.lastWrong) 1 else 0,
        )
    }

    /** The days until a word of [stability] has sunk to [retention]. */
    fun days(stability: Double): Int = (stability / FACTOR * (retention.pow(1 / DECAY) - 1)).roundToInt().coerceIn(1, MAX_DAYS)

    private fun recall(memory: Memory, today: Int): Double = (1 + FACTOR * (today - memory.last).coerceAtLeast(0) / memory.stability).pow(DECAY)

    private fun afterRecall(m: Memory, recall: Double, grade: Grade): Double {
        val hard = if (grade == Grade.HARD) W[15] else 1.0
        val easy = if (grade == Grade.EASY) W[16] else 1.0
        return m.stability * (1 + exp(W[8]) * (11 - m.difficulty) * m.stability.pow(-W[9]) * (exp((1 - recall) * W[10]) - 1) * hard * easy)
    }

    private fun afterMiss(m: Memory, recall: Double): Double {
        val long = W[11] * m.difficulty.pow(-W[12]) * ((m.stability + 1).pow(W[13]) - 1) * exp((1 - recall) * W[14])
        return minOf(long, m.stability / exp(W[17] * W[18]))
    }

    private fun firstDifficulty(grade: Grade): Double = W[4] - exp(W[5] * (grade.rating - 1)) + 1

    private fun nextDifficulty(difficulty: Double, grade: Grade): Double {
        val moved = difficulty + (10 - difficulty) * (-W[6] * (grade.rating - 3)) / 9
        return (W[7] * firstDifficulty(Grade.EASY) + (1 - W[7]) * moved).coerceIn(1.0, 10.0)
    }

    companion object {
        private val W = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
        private val DECAY = -W[20]
        private val FACTOR = 0.9.pow(1 / DECAY) - 1
        private const val MIN_STABILITY = 0.001
        private const val MAX_DAYS = 36_500

        /** A word kept this long is known (KNOW-003). */
        const val KNOWN_DAYS = 21.0

        /** Missed this often after it had been learned, a card is put aside (CARD-024). */
        const val MISSES_UNTIL_ASIDE = 8
    }
}
