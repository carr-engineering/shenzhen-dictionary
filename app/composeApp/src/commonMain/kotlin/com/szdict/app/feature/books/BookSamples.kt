package com.szdict.app.feature.books

import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.resources.Res

/**
 * The books every library starts with (TXT-126), easiest first: six illustrated stories of the African Storybook
 * Project (CC BY; the last page of the book names everyone who made them, and must stay), then three classics. Those
 * were written before 1942 by authors who died more than 80 years ago; the texts are the proofread Traditional ones of
 * Chinese Wikisource, with old character forms (旣, 喫, 着/著) in today's spelling and, in 落花生, the particle 底 written
 * 的 as in school books. Traditional is what is kept: turning it into Simplified loses nothing, the other way has to guess.
 * The covers of the classics are public-domain pictures made by people (design/book-covers/make.py).
 */
internal object BookSamples {
    private const val STORIES = "zhiminiao"
    /** Covers with the title in the picture; on the others the app puts it on a label, in the reader's script. */
    private val withTitle = setOf(BookRecord.SAMPLE_PREFIX + STORIES, BookRecord.SAMPLE_PREFIX + "hulanhezhuan")

    val all = listOf(
        sample(STORIES, "指蜜鸟的复仇：六个非洲插图故事", "African Storybook", 0xB8640F, ScriptVariant.SIMPLIFIED),
        sample("luohuasheng", "落花生", "許地山", 0x8A6A2F),
        sample("yijianxiaoshi", "一件小事", "魯迅", 0x8F3428),
        sample("hulanhezhuan", "呼蘭河傳", "蕭紅", 0x12283F),
    )

    /** Where a sample stands among them; books of the user come before. */
    fun rank(file: String): Int = all.indexOfFirst { it.file == file }

    private fun sample(name: String, title: String, author: String, color: Int, source: ScriptVariant = ScriptVariant.TRADITIONAL) = BookRecord(
        file = BookRecord.SAMPLE_PREFIX + name, title = title, author = author, color = color,
        source = source, cover = CoverKind.FILE,
    )

    fun titleInPicture(file: String): Boolean = file in withTitle

    /** The name of its file, which tells the reader its format. */
    fun fileName(file: String): String = file.removePrefix(BookRecord.SAMPLE_PREFIX).let { if (it == STORIES) "$it.epub" else "$it.md" }

    suspend fun bytes(file: String): ByteArray? =
        runCatching { Res.readBytes("files/books/${fileName(file)}") }.getOrNull()

    suspend fun cover(file: String): ByteArray? =
        runCatching { Res.readBytes("files/books/${file.removePrefix(BookRecord.SAMPLE_PREFIX)}.webp") }.getOrNull()
}
