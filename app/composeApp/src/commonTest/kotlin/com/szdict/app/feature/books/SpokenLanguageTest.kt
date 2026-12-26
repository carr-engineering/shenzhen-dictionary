package com.szdict.app.feature.books

import kotlin.test.Test
import kotlin.test.assertEquals

/** Which voice reads which part of a text (MED-112). */
class SpokenLanguageTest {
    private fun read(text: String) = spokenParts(text).map { (if (it.chinese) "zh " else "en ") + text.substring(it.range.first, it.range.last + 1) }

    @Test
    fun sentencesAndLinesOfTwoLanguagesAreToldApart() {
        assertEquals(listOf("zh 小心地滑。", "en Caution, wet floor!", "zh 谢谢"), read("小心地滑。Caution, wet floor!\n谢谢"))
        assertEquals(listOf("en Hello.", "en How are you?"), read("Hello. How are you?"))
    }

    @Test
    fun aLineWithItsTranslationIsTwoParts() {
        assertEquals(listOf("zh 安全出口", "en EMERGENCY EXIT"), read("安全出口 EMERGENCY EXIT"))
        assertEquals(listOf("en PUSH", "zh 推"), read("PUSH / 推"))
        assertEquals(listOf("zh 宫保鸡丁", "en (Kung Pao Chicken) 38"), read("宫保鸡丁 (Kung Pao Chicken) 38"))
    }

    @Test
    fun englishWordsInAChineseSentenceStayInIt() {
        for (s in listOf("请扫码下载 App", "他用 Google Maps 找到了餐厅。", "这件T恤多少钱？", "WiFi密码", "T恤", "我在A座等你")) assertEquals(listOf("zh $s"), read(s))
        assertEquals(listOf("en Welcome to our 北京 office today."), read("Welcome to our 北京 office today."))
    }

    @Test
    fun numbersFollowTheRestAndPinyinIsChinese() {
        assertEquals(listOf("zh 牛肉面", "zh 38"), read("牛肉面\n38"))
        assertEquals(listOf("en Beef noodles", "en 38"), read("Beef noodles\n38"))
        assertEquals(listOf("zh 2026"), read("2026"))
        assertEquals(listOf("zh nǐ hǎo", "zh 你好"), read("nǐ hǎo\n你好"))
        assertEquals(emptyList(), read(""))
    }

    @Test
    fun aLongEnglishSentenceIsNotCutLikeAChineseOne() {
        val s = "This is a rather long sentence, printed on the wall of a museum, that nobody would want to hear in small pieces."
        assertEquals(listOf("zh 欢迎光临。", "en $s"), read("欢迎光临。\n$s"))
    }
}
