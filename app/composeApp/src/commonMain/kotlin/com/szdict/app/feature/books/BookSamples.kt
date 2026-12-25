package com.szdict.app.feature.books

import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.resources.Res

/**
 * The three classics every library starts with (TXT-126), easiest first. All were written before 1942 by authors
 * who died more than 80 years ago; the texts are the proofread Traditional ones of Chinese Wikisource, with old
 * character forms (旣, 喫, 着/著) in today's spelling and, in 落花生, the particle 底 written 的 as in school books.
 * Traditional is what is kept: turning it into Simplified loses nothing, the other way has to guess.
 * The covers are drawn for the app and carry no letters: the title goes over them in the reader's script.
 */
internal object BookSamples {
    val all = listOf(
        sample("luohuasheng", "落花生", "許地山", 0x8A6A2F),
        sample("yijianxiaoshi", "一件小事", "魯迅", 0x8F3428),
        sample("hulanhezhuan", "呼蘭河傳", "蕭紅", 0x2F4F4A),
    )

    /** Where a sample stands among them; books of the user come before. */
    fun rank(file: String): Int = all.indexOfFirst { it.file == file }

    private fun sample(name: String, title: String, author: String, color: Int) = BookRecord(
        file = BookRecord.SAMPLE_PREFIX + name, title = title, author = author, color = color,
        source = ScriptVariant.TRADITIONAL, cover = CoverKind.FILE,
    )

    suspend fun bytes(file: String): ByteArray? =
        runCatching { Res.readBytes("files/books/${file.removePrefix(BookRecord.SAMPLE_PREFIX)}.md") }.getOrNull()

    suspend fun cover(file: String): ByteArray? =
        runCatching { Res.readBytes("files/books/${file.removePrefix(BookRecord.SAMPLE_PREFIX)}.webp") }.getOrNull()
}
