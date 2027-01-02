package com.szdict.app.feature.books

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.theme.DarkDictionaryPalette
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.oklch
import com.szdict.app.ui.theme.onPage
import com.szdict.core.api.BookLook
import com.szdict.core.api.BookPage
import com.szdict.core.api.DictMode
import com.szdict.core.api.PageColor
import com.szdict.core.api.Script
import kotlin.math.roundToInt

/** SET-045: the user's own page colour. One choice makes a light and a dark page, both shown as it changes. The open book wears it meanwhile and keeps it with the button. */
@Composable
internal fun PageColorSheet(session: AppSession, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val first = remember { settings.bookLook.custom }
    var hue by rememberSaveable { mutableIntStateOf(first.hue) }
    var strength by rememberSaveable { mutableIntStateOf(first.strength) }
    var contrast by rememberSaveable { mutableIntStateOf(first.contrast) }
    val color = PageColor(hue, strength, contrast)
    val look = BookLook(BookPage.CUSTOM, color)
    val cantonese = session.mode == DictMode.CANTONESE
    fun page(app: DictionaryPalette, dark: Boolean) = (if (cantonese) app.forCantonese(dark) else app).onPage(look, dark)
    val light = remember(look, cantonese) { page(LightDictionaryPalette, false) }
    val dark = remember(look, cantonese) { page(DarkDictionaryPalette, true) }
    // The reader fades to the look the sheet starts with; from then on the page follows every move.
    val start = remember { look }
    LaunchedEffect(look) { if (look != start || session.triedLook != null) session.triedLook = look }
    AppSheet(onDismiss, wide, strings.text("Custom page color"), veil = false) { close ->
        SheetTitle(strings.text("Custom page color")) { close() }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val passages = settings.bookPassages
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((name, colors) in listOf("Light" to light, "Dark" to dark)) {
                    PagePreview(strings.text(name), colors, session.script == Script.TRADITIONAL, cantonese, passages.showPronunciation, passages.toneColors, Modifier.weight(1f).fillMaxHeight())
                }
            }
            ColorSlider(strings.text("Color"), "$hue°", hue, 359, light, remember { Brush.horizontalGradient(List(25) { Color(oklch(0.76f, 0.13f, it * 15f)) }) }) { hue = it }
            ColorSlider(
                strings.text("Color strength"), "$strength%", strength, 100, light,
                remember(hue) { Brush.horizontalGradient(List(5) { Color(oklch(0.8f, 0.13f * it / 4, hue.toFloat())) }) },
            ) { strength = it }
            ColorSlider(
                strings.text("Contrast"), "$contrast%", contrast, 100, light,
                // From the muted page to the bright one.
                remember(hue, strength) { Brush.horizontalGradient(listOf(0, 50, 100).map { c -> LightDictionaryPalette.onPage(BookLook(BookPage.CUSTOM, PageColor(hue, strength, c)), false).bg }) },
            ) { contrast = it }
            WideButton(strings.text("Use this color"), enabled = true) {
                session.updateSettings { it.copy(bookPage = BookPage.CUSTOM, bookPageColor = color) }
                close()
            }
        }
    }
}

/** A piece of a page in [colors]: a heading and a line of text as the book would show them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PagePreview(name: String, colors: DictionaryPalette, traditional: Boolean, cantonese: Boolean, readings: Boolean, tones: Boolean, modifier: Modifier) {
    val outline = LocalDictionaryPalette.current.border
    val text = if (traditional) "天氣很好" else "天气很好"
    val sounds = if (cantonese) listOf("tin1", "hei3", "han2", "hou2") else listOf("tiān", "qì", "hěn", "hǎo")
    val tone = if (cantonese) listOf(1, 3, 2, 2) else listOf(1, 4, 3, 3)
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(colors.bg).border(1.dp, outline, RoundedCornerShape(14.dp)).padding(14.dp).semantics(mergeDescendants = true) { },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.accent)
        FlowRow(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            text.forEachIndexed { i, c ->
                val ink = if (tones) colors.tone(tone[i]) else colors.fg
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (readings) Text(sounds[i], fontSize = 11.sp, lineHeight = 14.sp, color = if (tones) ink else colors.muted)
                    Text(c.toString(), fontSize = 22.sp, lineHeight = 27.sp, color = ink)
                }
            }
        }
    }
}

/** A slider on a track that shows what it chooses from; the thumb has the colour of the light page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorSlider(label: String, value: String, at: Int, last: Int, page: DictionaryPalette, track: Brush, onChange: (Int) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.fg)
        Slider(
            at.toFloat(), { onChange(it.roundToInt()) }, Modifier.semantics { contentDescription = label; stateDescription = value }, valueRange = 0f..last.toFloat(),
            thumb = { Box(Modifier.size(28.dp).clip(CircleShape).background(palette.panel).border(2.dp, palette.fg, CircleShape).padding(6.dp).clip(CircleShape).background(page.accent)) },
            track = { Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(track).border(1.dp, palette.border, CircleShape)) },
        )
    }
}
