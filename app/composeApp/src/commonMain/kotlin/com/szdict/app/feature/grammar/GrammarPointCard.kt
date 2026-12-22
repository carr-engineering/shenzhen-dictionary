package com.szdict.app.feature.grammar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.GrammarLessonRef
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.Script

/** One HSK grammar point (HSK-101): its Chinese and description on the level's tint, then its lessons. */
@Composable
internal fun GrammarPointCard(
    point: GrammarPoint,
    script: Script,
    expanded: Boolean,
    onExpand: () -> Unit,
    onOpen: (GrammarLessonRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDictionaryPalette.current
    RowsCard(modifier.padding(vertical = 4.dp)) {
        Column(Modifier.fillMaxWidth().background(palette.hskTint(point.level)).padding(horizontal = 16.dp, vertical = 12.dp).semantics { heading() }) {
            Text(point.title(script), fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, color = palette.fg)
            Text(point.gloss.text(appStrings().lang), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
        LessonRows(point.lessons, script, expanded, onExpand, onOpen, leadingDivider = true)
    }
}
