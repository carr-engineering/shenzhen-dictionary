package com.szdict.app.feature.voice

/**
 * Where a selected character of a revised line is now (VOICE-041).
 *
 * The recogniser revises the live line by rewriting part of it, and a length-changing conversion
 * shifts characters; either way the old and new texts share a prefix and a suffix around one
 * changed span. A character in the shared prefix keeps its offset, one in the shared suffix keeps
 * its distance from the end, and one inside the changed span moves to the same relative place in
 * the replacement — for a same-length rewrite, the character that took its place; when the span was
 * deleted, the character before it. When that lands on a space or punctuation, the nearest word
 * character is taken, preferring the earlier one on a tie.
 */
internal object OffsetRemap {
    /** The UTF-16 offset in [new] of the character at [offset] in [old], or null when [new] has no word character. */
    fun map(old: String, new: String, offset: Int): Int? {
        if (new.isEmpty()) return null
        if (old == new) return offset.coerceIn(0, new.length - 1)
        val o = offset.coerceIn(0, maxOf(old.length - 1, 0))
        var prefix = old.commonPrefixWith(new).length
        var suffix = old.commonSuffixWith(new).length
        // The suffix may not overlap the prefix in either text.
        suffix = minOf(suffix, old.length - prefix, new.length - prefix)
        // Keep surrogate pairs whole on both boundaries.
        if (prefix > 0 && old[prefix - 1].isHighSurrogate()) prefix--
        if (suffix > 0 && old[old.length - suffix].isLowSurrogate()) suffix--
        val oldEnd = old.length - suffix
        val newEnd = new.length - suffix
        val mapped = when {
            o < prefix -> return o   // unchanged
            o >= oldEnd -> return o - oldEnd + newEnd   // unchanged
            newEnd == prefix -> (prefix - 1).coerceIn(0, new.length - 1)   // the span was deleted: the character before it
            else -> {
                val oldSpan = oldEnd - prefix
                val newSpan = newEnd - prefix
                // The start of the old character's share of the span, scaled into the new span.
                val relative = (o - prefix).toLong() * newSpan / oldSpan
                prefix + relative.toInt().coerceIn(0, newSpan - 1)
            }
        }
        return nearestWordCharacter(new, startOf(new, mapped))
    }

    private fun startOf(text: String, offset: Int): Int =
        if (offset > 0 && text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate()) offset - 1 else offset

    private fun nearestWordCharacter(text: String, from: Int): Int? {
        if (isWord(text, from)) return from
        for (distance in 1 until text.length) {
            val before = from - distance
            val after = from + distance
            if (before < 0 && after >= text.length) break
            if (before >= 0 && isWord(text, before)) return startOf(text, before)
            if (after < text.length && isWord(text, after)) return startOf(text, after)
        }
        return null
    }

    private fun isWord(text: String, at: Int): Boolean {
        val c = text[at]
        return c.isLetterOrDigit() || c.isSurrogate()
    }
}
