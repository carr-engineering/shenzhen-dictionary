package com.szdict.app.feature.books

/**
 * Keeps the sound card supplied with the sentences of a book, one behind the other (MED-107). It starts once there is
 * enough to go on, and when the voice falls behind it waits once until there is enough again: a single pause instead of
 * a stutter. Not safe for several threads: the owner locks.
 */
class SpeechFeed(private val rate: Int, private val out: Out, private val speed: Float = 1f) {
    /** Where the sound goes. Counts samples in the voice's own time. */
    interface Out {
        /** Takes up to [count] samples without waiting and returns how many; negative when it is broken. */
        fun write(samples: FloatArray, from: Int, count: Int): Int
        /** Samples heard so far. */
        fun played(): Long
        fun play()
        fun hold()
    }

    /** Speech that is still being made. Chunks stay, so that a sentence can be heard twice. */
    interface Source {
        /** Chunk [index], or null when it is not there yet or never will be. */
        fun chunk(index: Int): FloatArray?
        /** No more chunks will come. Read before [chunk]. */
        val done: Boolean
    }

    /** [source] and the silence behind it. */
    class Item(val source: Source, val pause: Silence) {
        /** Its first sample in the count of [Out]; -1 while none was written. */
        var start = -1L
            internal set
        /** The end of its pause; -1 until everything was written. */
        var end = -1L
            internal set
        /** Samples of speech, without the pause. */
        var speech = 0L
            internal set
        /** Samples of silence behind it; -1 until all of the speech was written. */
        var quiet = -1
            internal set
        /** Set by the owner when it was heard to its end: the next [follow] leaves it out. */
        var heard = false
        internal var chunk = 0
        internal var at = 0
        internal var silence = -1
    }

    private val items = ArrayList<Item>()
    private var written = 0L
    private var playing = false
    private var wanted = rate * START / 1000
    /** How often the voice was too slow. */
    var waits = 0
        private set
    var broken = false
        private set

    val idle: Boolean get() = broken || (items.all { it.end >= 0 } && playing)

    /**
     * Says what is heard from now on: the first item, then the others. Returns the items in use, or null when something
     * else was written already and the sound has to begin anew.
     */
    fun follow(next: List<Pair<Source, Silence>>): List<Item>? {
        while (items.firstOrNull()?.heard == true) items.removeAt(0)
        var same = 0
        while (same < items.size && same < next.size && items[same].source === next[same].first && items[same].pause == next[same].second) same++
        if (items.drop(same).any { it.start >= 0 }) return null
        while (items.size > same) items.removeAt(items.lastIndex)
        for (i in same until next.size) items += Item(next[i].first, next[i].second)
        return items.toList()
    }

    /** Writes what fits and starts or holds the sound. Call it every few hundredths of a second. */
    fun step() {
        if (broken) return
        for (item in items) if (item.end < 0 && !write(item)) break
        if (broken) return
        val left = written - out.played()
        val complete = items.all { it.end >= 0 }
        if (!playing) {
            if (left > 0 && (complete || left >= wanted)) { playing = true; out.play() }
        } else if (!complete && left < rate / 20) {
            playing = false
            waits++
            wanted = rate * AGAIN / 1000
            out.hold()
        }
    }

    /** True when [item] is written to its end. */
    private fun write(item: Item): Boolean {
        while (item.silence < 0) {
            val done = item.source.done
            val chunk = item.source.chunk(item.chunk)
            if (chunk == null) {
                if (!done) return false
                item.quiet = (rate.toLong() * item.pause.own(speed, (item.speech * 1000 / rate).toInt()) / 1000).toInt()
                item.silence = item.quiet
                break
            }
            if (item.start < 0) item.start = written
            while (item.at < chunk.size) {
                val n = put(chunk, item.at, chunk.size - item.at)
                if (n <= 0) return false
                item.at += n
                item.speech += n
            }
            item.chunk++
            item.at = 0
        }
        if (item.start < 0) item.start = written
        while (item.silence > 0) {
            val n = put(NOTHING, 0, minOf(item.silence, NOTHING.size))
            if (n <= 0) return false
            item.silence -= n
        }
        item.end = written
        return true
    }

    private fun put(samples: FloatArray, from: Int, count: Int): Int {
        val n = out.write(samples, from, count)
        if (n < 0) broken = true else written += n
        return n
    }

    companion object {
        /** Milliseconds of speech before the sound starts, and before it goes on after the voice was too slow. */
        const val START = 600
        const val AGAIN = 2_000
        private val NOTHING = FloatArray(2_400)
    }
}
