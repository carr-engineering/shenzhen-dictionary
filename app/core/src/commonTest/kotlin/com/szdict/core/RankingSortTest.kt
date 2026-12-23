package com.szdict.core

import com.szdict.core.engine.Candidate
import com.szdict.core.engine.MatchClass
import com.szdict.core.engine.Ranking
import com.szdict.core.store.FLAG_CANTO
import com.szdict.core.store.FLAG_PROPER
import com.szdict.core.store.FLAG_UNIHAN
import com.szdict.core.store.Proj
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class RankingSortTest {
    /** [Ranking.sorted] packs the first fields into numbers; the order must stay that of the comparator. */
    @Test
    fun packedOrderIsTheComparatorsOrder() {
        val random = Random(20261223)
        fun <T> any(vararg values: T): T = values[random.nextInt(values.size)]
        for (cantoFirst in listOf(false, true)) repeat(40) {
            val rows = List(400) { id ->
                val flags = any(0, FLAG_UNIHAN) or any(0, 0, FLAG_CANTO) or any(0, 0, FLAG_PROPER) or (random.nextInt(4) shl 4)
                val proj = Proj(id, flags, any(1, 250, 7000, 7001, 90000, Int.MAX_VALUE), 1 + random.nextInt(3), -1, -1, hskLevel = random.nextInt(8))
                Candidate(
                    proj, MatchClass.EXACT + random.nextInt(MatchClass.EN_ENTRY), alt = any(false, false, true),
                    cost = any(0.0, 0.0, 0.5, 2.25), missingGs = random.nextInt(3),
                )
            }.shuffled(random)
            assertEquals(rows.sortedWith(Ranking.comparator(cantoFirst)).map { it.proj.id }, Ranking.sorted(rows, cantoFirst).map { it.proj.id })
        }
    }
}
