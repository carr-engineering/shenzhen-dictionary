package com.szdict.app.feature.conversion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.szdict.app.ui.kit.LocalSession
import com.szdict.core.api.DictMode
import com.szdict.core.api.EnglishCard
import com.szdict.core.api.EnglishPart
import com.szdict.core.api.Script
import kotlin.coroutines.cancellation.CancellationException

/**
 * The source writes the Chinese of an English word's meanings in Simplified; [card] with them in
 * [target] (ENT-151). A term's lookup text stays the source's own: a lookup finds either script.
 */
suspend fun ScriptConverter.convertMeanings(card: EnglishCard, target: ScriptVariant): EnglishCard {
    val texts = card.lines.flatMap { line -> line.parts.mapNotNull(::chineseOf) }.distinct()
    if (texts.isEmpty()) return card
    // One text a line, so no phrase is matched across two terms.
    val converted = convert(texts.joinToString("\n"), ScriptVariant.SIMPLIFIED, target).text.split('\n')
    if (converted.size != texts.size) return card
    val byText = texts.zip(converted).toMap()
    return card.copy(lines = card.lines.map { line ->
        line.copy(parts = line.parts.map { part ->
            when (part) {
                is EnglishPart.Term -> part.copy(text = byText[part.text] ?: part.text)
                is EnglishPart.Plain -> part.copy(text = byText[part.text] ?: part.text)
                else -> part
            }
        })
    })
}

private fun chineseOf(part: EnglishPart): String? = when (part) {
    is EnglishPart.Term -> part.text
    is EnglishPart.Plain -> part.text
    else -> null
}?.takeIf { text -> '\n' !in text && text.any { it.code >= 0x2E80 } }

/** [card] with its meanings in the user's script; as the source writes them until, or unless, that can be done. */
@Composable
fun inUserScript(card: EnglishCard, mode: DictMode): EnglishCard {
    val session = LocalSession.current
    val settings by session.settings.collectAsState()
    if (settings.script(mode) != Script.TRADITIONAL) return card
    val shown by produceState(card, card, mode) {
        value = card
        value = try {
            ScriptConverters.get(session.env).convertMeanings(card, ConversionRules.defaultTarget(ScriptVariant.SIMPLIFIED, mode))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            card
        }
    }
    return if (shown.id == card.id) shown else card
}
