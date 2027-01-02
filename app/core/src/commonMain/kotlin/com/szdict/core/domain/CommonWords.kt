package com.szdict.core.domain

/** How far down the list of use the common words for flashcards go: far beyond what anybody learns this way. */
internal const val COMMON_WORDS = 30_000

private const val FIRST = "一二两三四五六七八九十百千万几半多每某这那哪此该各另不没别未无非很太最更挺真好再又也都还就才只已曾正将会能可要想敢得在是有被把给对向从跟和与或我你您他她它咱谁"
private const val LAST = "的了着过吗呢吧啊呀嘛到掉出完住上下中进开来去起回成给在得里内外是们些个次种人岁点块句件条张只天年月日时分秒"
private const val PARTICLES = "的了着过吗呢吧啊"
private const val PRONOUNS = "这那哪我你您他她它咱"

/** Credits and typefaces of the subtitles the list was counted in. */
private val FROM_CREDITS = setOf("黑体", "宋体", "楷体", "简体", "繁体", "方正", "校对", "时间轴", "片名", "字幕")

/** Whether [word], outside HSK, is one to learn by itself and not two words that often stand together, like 一个, 不会 or 看到. */
internal fun isWordOfItsOwn(word: String): Boolean {
    if (word.length !in 2..4 || word.any { it !in '\u3400'..'\u9fff' } || word.toSet().size == 1 || word in FROM_CREDITS) return false
    return when (word.length) {
        2 -> word[0] !in FIRST && word[1] !in LAST
        3 -> word[0] !in FIRST && word[2] !in PARTICLES && word[2] !in "到们"
        else -> word[0] !in PRONOUNS && word[3] !in PARTICLES
    }
}
