package com.szdict.app.feature.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import kotlin.coroutines.cancellation.CancellationException

/** SET-037: the example has a word of every HSK level, so each step of the level control hides one more reading. */
internal fun previewSentence(mode: DictMode, script: Script): String = when (mode) {
    DictMode.MANDARIN -> if (script == Script.SIMPLIFIED) "我经常去公园，感受古老建筑的宁静氛围。" else "我經常去公園，感受古老建築的寧靜氛圍。"
    DictMode.CANTONESE -> if (script == Script.SIMPLIFIED) "我经常去公园，感受古老建筑嘅宁静氛围。" else "我經常去公園，感受古老建築嘅寧靜氛圍。"
}

/** The example of [mode] and [script] once the dictionary has read it. Kept by the screen, so that scrolling back does not read it again. */
@Composable
internal fun rememberPreviewPassage(session: AppSession, mode: DictMode, script: Script): State<AnalysedPassage?> {
    val arrivals by session.companionArrivals.collectAsState()
    return produceState<AnalysedPassage?>(null, session, mode, script, arrivals) {
        value = try {
            session.dictionary(mode).analyse(previewSentence(mode, script), SegmentationMode.HANZI)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null   // The controls work without the example.
        }
    }
}

/** A live example at the head of Sentences and texts (SET-037): a passage like any other, so it follows the settings by itself. */
@Composable
internal fun SentencePreviewCard(session: AppSession, passage: AnalysedPassage, mode: DictMode) {
    val palette = LocalDictionaryPalette.current
    val owner = "settings-example"
    // Grows with the readings, in step with the level control that unfolds below it.
    val grows = if (LocalReduceMotion.current) Modifier else Modifier.animateContentSize(tween(280, easing = FastOutSlowInEasing))
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        PassageText(
            passage,
            selectedOffset = session.selectionFor(owner, passage),
            onTap = { offset -> session.toggleWordSheet(WordSheetRequest(owner, passage, offset, mode, nested = true)) },
            modifier = grows.padding(14.dp).fillMaxWidth(),
        )
    }
}
