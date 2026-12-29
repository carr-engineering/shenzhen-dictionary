package com.szdict.recognition

import kotlin.test.Test
import kotlin.test.assertEquals

class CpuCoresTest {
    @Test
    fun oneThreadPerFastCoreFromTwoToFour() {
        // Snapdragon 8s Gen 3: three slow, four medium and one fast core.
        assertEquals(4, CpuCores.threads(listOf(380, 380, 380, 873, 873, 873, 873, 1024), 8))
        // Two fast and six slow cores.
        assertEquals(2, CpuCores.threads(listOf(260, 260, 260, 260, 260, 260, 1024, 1024), 8))
        assertEquals(2, CpuCores.threads(listOf(200, 200, 200, 1024), 4))
        assertEquals(4, CpuCores.threads(List(8) { 1024 }, 8))
    }

    @Test
    fun withoutCapacitiesTheCoresAreCounted() {
        assertEquals(4, CpuCores.threads(List(8) { null }, 8))
        assertEquals(2, CpuCores.threads(listOf(1024, null), 2))
        assertEquals(1, CpuCores.threads(listOf(null), 1))
    }
}
