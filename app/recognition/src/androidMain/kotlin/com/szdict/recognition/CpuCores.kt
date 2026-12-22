package com.szdict.recognition

import java.io.File

/** How many threads inference should use on this phone's mix of fast and slow cores. */
internal object CpuCores {
    val inferenceThreads: Int by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        threads((0 until cores).map(::capacity), cores)
    }

    /**
     * One thread per fast core, from two to four: a thread on a slow core holds up the others at the
     * end of every operation. (Measured with two fast and three slow cores: two threads take 9 % less
     * time than four; with five fast ones, four are best.) A core is fast when it does at least
     * half the work of the fastest; without [capacities] up to four threads are used.
     */
    fun threads(capacities: List<Int?>, cores: Int): Int {
        val known = capacities.filterNotNull()
        val fast = if (known.size < cores) cores else known.count { it * 2 >= known.max() }
        return fast.coerceIn(2, 4).coerceAtMost(cores.coerceAtLeast(1))
    }

    /** The scheduler's relative speed of a core (1,024 for the fastest), or null where the kernel does not tell. */
    private fun capacity(core: Int): Int? =
        runCatching { File("/sys/devices/system/cpu/cpu$core/cpu_capacity").readText().trim().toInt() }.getOrNull()?.takeIf { it > 0 }
}
