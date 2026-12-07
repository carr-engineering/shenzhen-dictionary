package com.szdict.recognition.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Axis-aligned box `[x0, y0, x1, y1]`. */
internal class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    val width get() = x1 - x0
    val height get() = y1 - y0
    fun union(o: Box) = Box(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
}

/** Reading order of the recognised lines (Ocr2Pipeline). */
internal object Geometry {
    /** Sorts lines into reading order, recursively splitting on clear column gutters. */
    fun <T> readingOrder(lines: List<T>, vertical: Boolean, box: (T) -> Box): List<T> {
        if (lines.size < 2) return lines
        if (vertical) {
            // Columns right to left, glyph runs top to bottom inside a column.
            val sorted = lines.sortedByDescending { box(it).x0 }
            val out = ArrayList<T>()
            var column = ArrayList<T>()
            for (item in sorted) {
                if (column.isNotEmpty()) {
                    val first = box(column.first())
                    val b = box(item)
                    if (abs(first.x0 - b.x0) > min(first.width, b.width) * .5) {
                        out.addAll(column.sortedBy { box(it).y0 })
                        column = ArrayList()
                    }
                }
                column.add(item)
            }
            out.addAll(column.sortedBy { box(it).y0 })
            return out
        }
        fun rows(items: List<T>): List<T> {
            // Row-major with a tolerance; done by bucketing so the ordering stays a consistent total order.
            val sorted = items.sortedBy { box(it).y0 }
            val out = ArrayList<T>()
            var row = ArrayList<T>()
            for (item in sorted) {
                if (row.isNotEmpty()) {
                    val first = box(row.first())
                    val b = box(item)
                    if (abs(first.y0 - b.y0) > min(first.height, b.height) * .45) {
                        out.addAll(row.sortedBy { box(it).x0 })
                        row = ArrayList()
                    }
                }
                row.add(item)
            }
            out.addAll(row.sortedBy { box(it).x0 })
            return out
        }
        fun split(items: List<T>, depth: Int): List<T> {
            if (items.size < 2 || depth > 8) return items
            val leftEdge = items.minOf { box(it).x0 }
            val rightEdge = items.maxOf { box(it).x1 }
            val wide = items.filter { box(it).width > (rightEdge - leftEdge) * .7 }
            val body = items.filter { it !in wide }
            if (wide.isNotEmpty() && body.size > 1) {
                val top = body.minOf { box(it).y0 }
                val bottom = body.maxOf { box(it).y1 }
                val headers = wide.filter { box(it).y1 <= top }
                val footers = wide.filter { box(it).y0 >= bottom }
                if (headers.size + footers.size == wide.size) {
                    return headers.sortedBy { box(it).y0 } + split(body, depth + 1) + footers.sortedBy { box(it).y0 }
                }
            }
            val spans = items.map { doubleArrayOf(box(it).x0, box(it).x1) }.sortedBy { it[0] }
            var edge = spans[0][1]
            var gapX = Double.NaN
            var gapSize = 0.0
            val height = items.sumOf { box(it).height } / items.size
            for (span in spans.drop(1)) {
                if (span[0] - edge > height * 1.2 && span[0] - edge > gapSize) {
                    gapX = (span[0] + edge) / 2
                    gapSize = span[0] - edge
                }
                edge = max(edge, span[1])
            }
            if (!gapX.isNaN()) {
                val left = items.filter { box(it).x1 <= gapX }
                val right = items.filter { box(it).x0 >= gapX }
                if (left.size + right.size == items.size) return split(left, depth + 1) + split(right, depth + 1)
            }
            return rows(items)
        }
        return split(lines, 0)
    }
}
