package com.szdict.app.integration.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.widget.RemoteViews
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentHeight
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.szdict.app.MainActivity
import com.szdict.app.R
import com.szdict.app.feature.hsk.WidgetMeanings
import com.szdict.app.feature.hsk.WidgetPick
import com.szdict.app.feature.hsk.WidgetProjection
import com.szdict.app.feature.hsk.WidgetReading
import com.szdict.app.feature.hsk.WidgetRow
import com.szdict.app.i18n.AppStrings
import com.szdict.app.integration.AndroidIntegrations
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.theme.DarkDictionaryPalette
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import com.szdict.core.api.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal val MediumWidgetSize = DpSize(250.dp, 150.dp)

/**
 * Sizes the widget is laid out for; Android 12+ shows the largest that fits the widget's real
 * size (and stretches it to that size, so the text is measured against at most the space it has).
 * At most 16 (RemoteViews' limit). Every pixel between the size shown and the real size stays
 * empty, so the heights are closest where widgets are tall for their width: two cells wide (a
 * 2×3 on a vivo is about 196 dp tall inside, and fell back to the 150 dp layout with 46 dp
 * unused). A 270 dp wide widget under 190 dp tall uses the 220 dp layout.
 */
private val ResponsiveSizes: Set<DpSize> = buildSet {
    for (h in listOf(110, 140, 165, 190, 230)) add(DpSize(110.dp, h.dp))
    for (w in listOf(180, 220)) for (h in listOf(110, 150, 190)) add(DpSize(w.dp, h.dp))
    add(DpSize(270.dp, 190.dp))
    for (h in listOf(110, 150, 190, 250)) add(DpSize(320.dp, h.dp))
}


/**
 * The width the meanings are measured at. The layout shown is stretched to the widget's real width,
 * which lies somewhere between [bucket] and the next wider layout's; text measured narrower than it
 * is drawn wraps into fewer lines than counted and leaves the bottom empty (a vivo 2×3 is 154 dp
 * wide on the 110 dp layout, and reports 128 dp). So it is measured at the middle of that range, or
 * at the reported width when that is wider and still in range. A guess too wide only costs the last
 * line: the text view stops at the lines the height holds and ends in an ellipsis.
 */
internal fun fitWidth(bucket: Dp, reported: Dp): Dp {
    val next = ResponsiveSizes.map { it.width }.filter { it > bucket }.minOrNull() ?: (bucket + 40.dp)
    val middle = bucket + (next - bucket) / 2
    return maxOf(middle, reported.takeIf { it < next } ?: bucket)
}

/**
 * The height the meanings are measured at: the launcher's reported portrait height while it lies
 * between this layout's height and the next taller one's at the same width (any height above the
 * tallest), else the layout's own. Without it a widget taller than the tallest size of its width (a
 * vivo 3×3 is about 247 dp tall on the 220 × 190 layout) leaves lines empty under its meanings.
 */
internal fun fitHeight(bucket: DpSize, reported: Dp): Dp {
    val next = ResponsiveSizes.filter { it.width == bucket.width && it.height > bucket.height }.minOfOrNull { it.height }
    return if (reported > bucket.height && (next == null || reported < next)) reported else bucket.height
}

/**
 * HSK word-of-the-day widget (SET-060…068). Each instance keeps its own level mask; the word is
 * the deterministic daily pick shared with the in-app Word of the Day card (SET-063), read from
 * the widget projection only (SET-066). It follows the app's mode, script, tone-colour, theme and
 * language settings, and always shows the reading (SET-062).
 */
/** The word-of-the-day widget in [style], one per picker entry (SET-069). */
class HskWidget internal constructor(private val style: WidgetStyle) : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    // A grid of sizes: Android 12+ shows the largest one that fits the widget's real size. Launchers
    // do not all report that size truthfully (one adds its label to the height), so the meanings are
    // measured against each grid size rather than the reported one.
    override val sizeMode = SizeMode.Responsive(ResponsiveSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext
        val initial = WidgetSettings.current(app)
        val settingsFlow = WidgetSettings.flow(app)
        val appWidgetId = runCatching { GlanceAppWidgetManager(app).getAppWidgetId(id) }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        // The word is picked before the first frame, so the widget never shows `Loading` over a word
        // it had: the system may pause the app at any moment, and the first frame must be the word.
        val startState = runCatching { getAppWidgetState(app, PreferencesGlanceStateDefinition, id) }.getOrNull()
        val startInterval = HskWidgetUpdater.interval(startState?.get(WidgetIntervalKey))
        val startPick = WidgetWord.pick(
            app, appWidgetId, initial.dictionaryMode, startState?.get(WidgetLevelMaskKey) ?: 0,
            startInterval, HskWidgetUpdater.currentSlot(startInterval), startState?.get(WidgetVariantKey) ?: 0,
        )
        provideContent {
            val preferences = currentState<Preferences>()
            val levelMask = preferences[WidgetLevelMaskKey] ?: 0
            val tick = preferences[WidgetRefreshTickKey] ?: 0L
            val interval = HskWidgetUpdater.interval(preferences[WidgetIntervalKey])
            val variant = preferences[WidgetVariantKey] ?: 0
            val slot = remember(tick, interval) { HskWidgetUpdater.currentSlot(interval) }
            val settings by settingsFlow.collectAsState(initial)
            val mode = settings.dictionaryMode
            // A change of slot, levels or mode keeps the current word until the new one is picked.
            val word by produceState(startPick, mode, levelMask, interval, slot, variant) {
                value = WidgetWord.pick(app, appWidgetId, mode, levelMask, interval, slot, variant)
            }
            val row = word.row
            val strings = remember(settings.uiLanguage) { AppStrings(settings.uiLanguage.resolve(WidgetSettings.systemLocaleTag(app))) }
            val showReading = preferences[WidgetShowReadingKey] ?: true
            HskWidgetContent(row, levelMask, settings, strings, appWidgetId, style, showReading)
        }
    }
}

/**
 * What every picker entry's provider shares (SET-069): it refreshes every SZ Dict widget on date,
 * time, time-zone and locale changes and on the app's own refresh (SET-067). Those system
 * broadcasts are registered on the first entry only, so each reaches the app once.
 */
abstract class HskWidgetReceiver : GlanceAppWidgetReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RefreshActions) {
            super.onReceive(context, intent)
            return
        }
        // Glance owns goAsync() for its own broadcasts; these refresh broadcasts are ours alone.
        val pending = goAsync() ?: return
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                HskWidgetUpdater.refreshAll(context)
            } finally {
                pending.finish()
            }
        }
    }

    // The system's own update (install, restart, a new widget) draws directly too, inside this
    // broadcast, rather than through Glance's background session (see HskWidgetUpdater.refreshAll).
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                HskWidgetUpdater.refreshAll(context)
            } finally {
                pending.finish()
            }
        }
    }

    // The last widget of this entry is gone: stop the refresh alarm when no other entry has one.
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (HskWidgetUpdater.placedIds(context).isEmpty()) HskWidgetUpdater.cancelScheduled(context)
    }

    private companion object {
        val RefreshActions = setOf(
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED, HskWidgetUpdater.ACTION_REFRESH,
        )
    }
}

/** The Big character picker entry, listed first; it receives the date, time and locale broadcasts. */
class HskBigCharacterWidgetReceiver : HskWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HskWidget(WidgetStyle.WATERMARK)
}

/** The Material You picker entry. */
class HskMaterialWidgetReceiver : HskWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HskWidget(WidgetStyle.MATERIAL)
}

@Composable
private fun HskWidgetContent(
    row: WidgetRow?, levelMask: Int, settings: Settings, strings: AppStrings, appWidgetId: Int,
    style: WidgetStyle, showReading: Boolean,
) {
    val colors = if (style.wallpaper) materialColors(settings.themeMode) else widgetColors(settings.themeMode, settings.dictionaryMode)
    // Both styles take the launcher's large corners, like the system's own widgets; Material You has
    // no frame, Big character a thin border.
    val frame = if (style.wallpaper) {
        GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.bg).cornerRadius(CornerRadius)
    } else {
        GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.border).cornerRadius(CornerRadius).padding(BorderWidth)
    }
    Box(frame) {
        when {
            row != null -> WordContent(row, settings, colors, strings, style, showReading)
            levelMask and WidgetPick.ALL_LEVELS == 0 -> MessageContent(strings.text("Choose HSK levels"), colors, appWidgetId)   // SET-061
            else -> MessageContent(strings.text("Word unavailable"), colors, AppWidgetManager.INVALID_APPWIDGET_ID)              // SET-082
        }
    }
}

@Composable
private fun MessageContent(text: String, colors: WidgetColors, configureWidgetId: Int) {
    val context = LocalContext.current
    val action = if (configureWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) GlanceModifier else GlanceModifier.clickable(
        actionStartActivity(
            Intent(context, HskWidgetConfigureActivity::class.java)
                .setData(Uri.parse("szdict-widget://configure/$configureWidgetId"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configureWidgetId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    )
    Column(
        modifier = GlanceModifier.fillMaxSize().background(colors.panel).cornerRadius(CornerRadius - BorderWidth).padding(16.dp).then(action),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Text(text, style = TextStyle(color = colors.fg, fontSize = 17.sp, fontWeight = FontWeight.Medium))
    }
}

/**
 * SET-062: what each size shows. Medium and up always show the level badges; compact shows them
 * only when every meaning still fits, since the definition comes first.
 */
private enum class Tier(
    val head: Int, val reading: Int, val meaning: Int, val padding: Dp, val speaker: Dp, val alwaysBadges: Boolean,
    val watermark: Float,
) {
    // Two launcher cells wide: smaller type, and the watermark kept to the bottom-right corner.
    NARROW(21, 13, 12, 10.dp, 32.dp, alwaysBadges = false, watermark = 0.62f),
    COMPACT(24, 14, 13, 12.dp, 36.dp, alwaysBadges = false, watermark = 0.95f),
    MEDIUM(29, 16, 15, 16.dp, 44.dp, alwaysBadges = true, watermark = 0.95f),
    LARGE(34, 17, 16, 16.dp, 44.dp, alwaysBadges = true, watermark = 0.95f);

    companion object {
        fun of(size: DpSize): Tier = when {
            size.width < 160.dp -> NARROW
            size.width < 200.dp || size.height < 130.dp -> COMPACT
            size.width >= 300.dp && size.height >= 190.dp -> LARGE
            else -> MEDIUM
        }
    }
}

@Composable
private fun WordContent(row: WidgetRow, settings: Settings, colors: WidgetColors, strings: AppStrings, style: WidgetStyle, showReading: Boolean) {
    val context = LocalContext.current
    val size = LocalSize.current
    val tier = Tier.of(size)
    val mode = settings.dictionaryMode
    val traditional = settings.script == Script.TRADITIONAL
    val primary = (if (traditional) row.trad else row.simp).ifEmpty { row.simp.ifEmpty { row.trad } }
    val syllables = remember(mode, row.reading) { WidgetReading.syllables(mode, row.reading) }
    // SET-064: the entry route of the widget's mode, carrying the natural key — never the entry id.
    val openEntry = Intent(Intent.ACTION_VIEW, Uri.parse(WidgetPick.url(mode, row)))
        .setClass(context, MainActivity::class.java)
        .putExtra(AndroidIntegrations.EXTRA_FROM_WIDGET, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    // Material You colours the text from the wallpaper, so tone colours would clash with it.
    val toned = settings.toneColors && !style.wallpaper
    val inset = if (style.wallpaper) 0.dp else BorderWidth
    val readingShown = showReading && (syllables.isNotEmpty() || mode == DictMode.CANTONESE)
    Box(
        modifier = GlanceModifier.fillMaxSize().background(colors.bg).cornerRadius(CornerRadius - inset)
            .clickable(actionStartActivity(openEntry)),
        contentAlignment = Alignment.BottomEnd,
    ) {
        // Both styles: the first character, huge and faint, running off the bottom-right corner behind the text.
        run {
            val first = codePoints(primary).firstOrNull().orEmpty()
            val side = (minOf(size.height, size.width) - inset * 2).value * tier.watermark
            AndroidRemoteViews(
                remoteViews = RemoteViews(context.packageName, R.layout.hsk_widget_watermark).apply {
                    setTextViewText(R.id.hsk_widget_watermark, first)
                    setTextViewTextSize(R.id.hsk_widget_watermark, TypedValue.COMPLEX_UNIT_DIP, side)
                    if (Build.VERSION.SDK_INT >= 31) {
                        setViewLayoutMargin(R.id.hsk_widget_watermark, RemoteViews.MARGIN_END, -side * 0.18f, TypedValue.COMPLEX_UNIT_DIP)
                        setViewLayoutMargin(R.id.hsk_widget_watermark, RemoteViews.MARGIN_BOTTOM, -side * 0.24f, TypedValue.COMPLEX_UNIT_DIP)
                    }
                    watermarkColor(context, style, settings.themeMode, settings.dictionaryMode)(this, R.id.hsk_widget_watermark)
                },
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
        Column(modifier = GlanceModifier.fillMaxSize().padding(tier.padding)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.Top) {
                Column(GlanceModifier.defaultWeight()) {
                    val headTones = syllables.map { it.tone }.takeIf { toned && it.size == primary.codePointCount(0, primary.length) }
                    TonedParts(codePoints(primary), headTones, colors, colors.fg, tier.head, FontWeight.Medium, gap = 0)
                    if (readingShown) {
                        Spacer(GlanceModifier.height(ReadingGap))
                        if (syllables.isEmpty()) {
                            Text(strings.text("No Cantonese reading"), style = TextStyle(color = colors.muted, fontSize = tier.reading.sp), maxLines = 1)
                        } else {
                            TonedParts(syllables.map { it.text }, syllables.map { it.tone }.takeIf { toned }, colors, colors.accent,
                                tier.reading, FontWeight.Normal, gap = 4)
                        }
                    }
                }
                Spacer(GlanceModifier.width(8.dp))
                SpeakerButton(mode, row, primary, colors, strings, filled = style == WidgetStyle.MATERIAL, size = tier.speaker)
            }
            Spacer(GlanceModifier.height(GlossGap))
            val paint = remember(style, settings.themeMode, settings.dictionaryMode) { meaningPaint(context, style, settings.themeMode, settings.dictionaryMode) }
            val options = LocalAppWidgetOptions.current
            val reportedWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).dp
            val reportedHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).dp
            val fitted = remember(row, size, reportedWidth, reportedHeight, tier, readingShown, primary, paint, strings.lang) {
                val density = context.resources.displayMetrics.density
                val widthPx = ((fitWidth(size.width, reportedWidth) - inset * 2 - tier.padding * 2).value * density).toInt() - (2 * density).toInt()
                // Line heights as measured on a device: Glance's text is tighter than a TextView's default.
                val scale = context.resources.configuration.fontScale
                val header = density * maxOf(
                    tier.speaker.value,
                    tier.head * 0.95f * scale + (if (readingShown) ReadingGap.value + tier.reading * 1.1f * scale else 0f),
                )
                val badges = density * (BadgeGap.value + 11 * 1.15f * scale + 2 * BorderWidth.value)
                val heightPx = (fitHeight(size, reportedHeight) - inset * 2 - tier.padding * 2).value * density - header - GlossGap.value * density - 2 * density
                val meanings = WidgetMeanings.tagged(row, strings.lang)
                val more = { n: Int -> strings.text("+{0} more", n) }
                val withBadges = fitMeanings(context, meanings, widthPx, (heightPx - badges).toInt(), tier.meaning, paint, more)
                // The definition comes before the badges: a compact widget whose meanings do not all
                // fit with the badge row gives that row's room to them; medium and up keep the badges.
                (if (tier.alwaysBadges || withBadges.complete) {
                    withBadges.also { it.badges = true }
                } else {
                    fitMeanings(context, meanings, widthPx, heightPx.toInt(), tier.meaning, paint, more).also { it.badges = false }
                }).also { android.util.Log.w("SZWidgetSize", "bucket=$size rw=$reportedWidth rh=$reportedHeight opts=$options tier=$tier w=${widthPx / density} h=${heightPx / density} shown=${it.shown} list=${it.text.contains('\n')}") } // DEBUG-SIZE
            }
            AndroidRemoteViews(
                remoteViews = RemoteViews(context.packageName, R.layout.hsk_widget_meanings).apply {
                    setTextViewText(R.id.hsk_widget_meanings, fitted.text)
                    setTextViewTextSize(R.id.hsk_widget_meanings, TypedValue.COMPLEX_UNIT_SP, tier.meaning.toFloat())
                    setInt(R.id.hsk_widget_meanings, "setMaxLines", fitted.maxLines)
                    paint.applyTextColor(this, R.id.hsk_widget_meanings)
                },
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            )
            if (fitted.badges) {
                Spacer(GlanceModifier.height(BadgeGap))
                Row(GlanceModifier.fillMaxWidth().wrapContentHeight()) { LevelBadges(row.levels, colors, filled = style == WidgetStyle.MATERIAL) }
            }
        }
    }
}

private val BorderWidth = 1.dp
private val CornerRadius = 24.dp
private val ReadingGap = 2.dp
private val GlossGap = 4.dp
private val BadgeGap = 8.dp

/**
 * SET-069: how a widget looks; each is its own entry in the widget picker, Big character
 * ([WATERMARK]) first. [MATERIAL] takes its colours from the wallpaper.
 */
internal enum class WidgetStyle {
    WATERMARK, MATERIAL;

    val wallpaper: Boolean get() = this == MATERIAL
}

/**
 * The numbered meanings as laid out: the text, its line limit, how many meanings it shows, whether
 * all of them fit in full, and whether the badges stay.
 */
private class FittedMeanings(val text: CharSequence, val maxLines: Int, val shown: Int, val complete: Boolean) {
    var badges: Boolean = true
}

/**
 * Colours of the meanings text. The numbers are bold in the text's own colour, as the app's
 * numbered senses are; `+N more` and the sense tags are spans in the muted colour, resolved for the
 * current light/dark state. The text colour itself follows day and night (and, in Material You, the
 * wallpaper) through the launcher on Android 12+.
 */
private class MeaningPaint(val more: Int, val applyTextColor: (RemoteViews, Int) -> Unit)

private fun meaningPaint(context: Context, style: WidgetStyle, themeMode: ThemeMode, mode: DictMode): MeaningPaint {
    val night = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    if (style.wallpaper) {
        val palette = MaterialPalette
        val text = palette.gloss.res(themeMode)
        val gloss = context.getColor(if (night) palette.gloss.dark else palette.gloss.light)
        return MeaningPaint(ColorUtils.setAlphaComponent(gloss, 0x99)) { views, id ->
            if (Build.VERSION.SDK_INT >= 31) views.setColorStateList(id, "setTextColor", text) else views.setTextColor(id, context.getColor(text))
        }
    }
    val light = if (mode == DictMode.CANTONESE) LightDictionaryPalette.forCantonese(false) else LightDictionaryPalette
    val dark = if (mode == DictMode.CANTONESE) DarkDictionaryPalette.forCantonese(true) else DarkDictionaryPalette
    val current = if (night) dark else light
    return MeaningPaint(current.muted.toArgb()) { views, id ->
        if (themeMode == ThemeMode.SYSTEM && Build.VERSION.SDK_INT >= 31) {
            views.setColorInt(id, "setTextColor", light.fg.toArgb(), dark.fg.toArgb())
        } else {
            views.setTextColor(id, current.fg.toArgb())
        }
    }
}

private fun textPaint(context: Context, sizeSp: Int): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat(), context.resources.displayMetrics)
}

private fun layout(text: CharSequence, paint: TextPaint, widthPx: Int): StaticLayout =
    StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
        .setIncludePad(true)
        .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .build()


/**
 * SET-062: the meanings, measured against the space they have. One meaning per line when all of
 * them fit; then all of them running on one after another; then as many as fit, followed by `+N more`.
 */
private fun fitMeanings(
    context: Context, meanings: List<WidgetMeanings.Meaning>, widthPx: Int, heightPx: Int, sizeSp: Int, paint: MeaningPaint,
    more: (Int) -> String,
): FittedMeanings {
    val text = textPaint(context, sizeSp)
    val lineHeight = text.getFontMetricsInt(null).coerceAtLeast(1)
    val lines = (heightPx / lineHeight).coerceAtLeast(1)
    fun fits(candidate: CharSequence) = layout(candidate, text, widthPx).height <= heightPx
    if (meanings.size <= 1) {
        val only = SpannableStringBuilder().apply { meanings.firstOrNull()?.let { appendMeaning(it, paint) } }
        return FittedMeanings(only, lines, meanings.size, complete = fits(only))
    }
    val list = numberedList(meanings, text, paint)
    if (fits(list)) return FittedMeanings(list, lines, meanings.size, complete = true)
    // All of them running on one after another, then as many as fit with `+N more`.
    for (k in meanings.size downTo 1) {
        val inline = numberedInline(meanings, k, paint, more)
        if (fits(inline)) return FittedMeanings(inline, lines, k, complete = k == meanings.size)
    }
    return FittedMeanings(numberedInline(meanings, 1, paint, more), lines, 1, complete = false)
}

private fun label(n: Int) = "$n."

private fun SpannableStringBuilder.number(n: Int) {
    val start = length
    append(label(n))
    setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

/**
 * A meaning led by its sense tags (ENT-058, SET-062): each a small bold label in capitals in the
 * muted colour, like the app's section labels, then the meaning. Plain text only: a widget's
 * TextView carries no outline, and a tinted box does not sit evenly on the line.
 */
private fun SpannableStringBuilder.appendMeaning(meaning: WidgetMeanings.Meaning, paint: MeaningPaint) {
    for (tag in meaning.tags) {
        val start = length
        append(tag.uppercase().replace(' ', '\u00A0'))
        setSpan(RelativeSizeSpan(TAG_SCALE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(paint.more), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append('\u202F')   // no padding: one narrow space, smaller than a word space, before the meaning
    }
    append(meaning.text)
}

/**
 * One meaning per line. The numbers are right-aligned in a column as wide as the widest of them,
 * and every meaning, wrapped lines included, starts at the same place after it.
 */
private fun numberedList(meanings: List<WidgetMeanings.Meaning>, text: TextPaint, paint: MeaningPaint): CharSequence {
    val bold = TextPaint(text).apply { typeface = Typeface.create(typeface, Typeface.BOLD) }
    val column = bold.measureText(label(meanings.size))
    val gap = text.measureText(NUMBER_GAP)
    return SpannableStringBuilder().apply {
        meanings.forEachIndexed { i, meaning ->
            val start = length
            number(i + 1)
            append(NUMBER_GAP)
            appendMeaning(meaning, paint)
            val first = (column - bold.measureText(label(i + 1))).toInt()
            setSpan(LeadingMarginSpan.Standard(first, (column + gap).toInt()), start, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            if (i < meanings.lastIndex) append('\n')
        }
    }
}

/** The first [count] meanings on running lines, then `+N more` when some are left out. */
private fun numberedInline(meanings: List<WidgetMeanings.Meaning>, count: Int, paint: MeaningPaint, more: (Int) -> String): CharSequence =
    SpannableStringBuilder().apply {
        for (i in 0 until count.coerceAtMost(meanings.size)) {
            if (i > 0) append(MEANING_GAP)
            number(i + 1)
            append('\u00A0')
            appendMeaning(meanings[i], paint)
        }
        val left = meanings.size - count
        if (left > 0) {
            append(MEANING_GAP)
            val start = length
            append(more(left).replace(' ', '\u00A0'))
            setSpan(ForegroundColorSpan(paint.more), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

private const val NUMBER_GAP = " "
/** Sense tags read at 72 %, in capitals. */
private const val TAG_SCALE = 0.72f
private const val MEANING_GAP = "  "

@Composable
private fun SpeakerButton(mode: DictMode, row: WidgetRow, text: String, colors: WidgetColors, strings: AppStrings, filled: Boolean, size: Dp) {
    val action = actionRunCallback<PlayWidgetAudioAction>(
        actionParametersOf(WidgetAudioModeKey to mode.name, WidgetAudioReadingKey to row.reading, WidgetAudioTextKey to text)
    )
    if (filled) {
        // Material You: a filled tonal circle, no outline.
        Box(GlanceModifier.size(size).background(colors.chip).cornerRadius(size / 2).clickable(action), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_speaker),
                contentDescription = strings.text("Play pronunciation"),
                modifier = GlanceModifier.size(size / 2),
                colorFilter = ColorFilter.tint(colors.onChip),
            )
        }
        return
    }
    Box(
        modifier = GlanceModifier.size(size).background(colors.border).cornerRadius(size / 2).padding(BorderWidth).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Box(GlanceModifier.fillMaxSize().background(colors.bg).cornerRadius(size / 2 - BorderWidth), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_speaker),
                contentDescription = strings.text("Play pronunciation"),
                modifier = GlanceModifier.size(size / 2),
                colorFilter = ColorFilter.tint(colors.accent),
            )
        }
    }
}

/** One text per character or syllable so each can carry its tone colour (GLB-066). */
@Composable
private fun TonedParts(parts: List<String>, tones: List<Int>?, colors: WidgetColors, fallback: ColorProvider, fontSize: Int, weight: FontWeight, gap: Int) {
    if (tones == null || tones.size != parts.size || parts.size > 8) {
        Text(parts.joinToString(if (gap > 0) " " else ""), style = TextStyle(color = fallback, fontSize = fontSize.sp, fontWeight = weight), maxLines = 1)
        return
    }
    Row {
        parts.forEachIndexed { index, part ->
            if (gap > 0 && index > 0) Spacer(GlanceModifier.width(gap.dp))
            Text(part, style = TextStyle(color = colors.tones.getOrElse(tones[index] - 1) { colors.muted }, fontSize = fontSize.sp, fontWeight = weight), maxLines = 1)
        }
    }
}

@Composable
private fun LevelBadges(levels: List<Int>, colors: WidgetColors, filled: Boolean) {
    Row(GlanceModifier.wrapContentHeight()) {
        levels.distinct().sorted().forEachIndexed { index, level ->
            if (index > 0) Spacer(GlanceModifier.width(4.dp))
            if (filled) {
                Text(
                    hskLevelLabel(level),
                    modifier = GlanceModifier.wrapContentHeight().background(colors.chip).cornerRadius(8.dp).padding(horizontal = 9.dp, vertical = 1.dp),
                    style = TextStyle(color = colors.onChip, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                return@forEachIndexed
            }
            val color = colors.hsk.getOrElse(level - 1) { colors.accent }
            Box(GlanceModifier.wrapContentHeight().background(color).cornerRadius(8.dp).padding(BorderWidth)) {
                Text(
                    hskLevelLabel(level),
                    modifier = GlanceModifier.wrapContentHeight().background(colors.bg).cornerRadius(7.dp).padding(horizontal = 8.dp, vertical = 0.dp),
                    style = TextStyle(color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

private fun codePoints(text: String): List<String> {
    val out = ArrayList<String>()
    var i = 0
    while (i < text.length) {
        val n = Character.charCount(text.codePointAt(i))
        out += text.substring(i, i + n)
        i += n
    }
    return out
}

private class WidgetColors(
    val bg: ColorProvider,
    val panel: ColorProvider,
    val fg: ColorProvider,
    val muted: ColorProvider,
    val border: ColorProvider,
    val accent: ColorProvider,
    val tones: List<ColorProvider>,
    val hsk: List<ColorProvider>,
    val gloss: ColorProvider = fg,
    val chip: ColorProvider = border,
    val onChip: ColorProvider = fg,
    val watermark: ColorProvider = accent,
)

/** SET-021 / SET-062: the app's fixed palette under the app's theme setting, six tones in Cantonese mode. */
private fun widgetColors(themeMode: ThemeMode, mode: DictMode): WidgetColors {
    val light = if (mode == DictMode.CANTONESE) LightDictionaryPalette.forCantonese(false) else LightDictionaryPalette
    val dark = if (mode == DictMode.CANTONESE) DarkDictionaryPalette.forCantonese(true) else DarkDictionaryPalette
    fun color(pick: (DictionaryPalette) -> Color): ColorProvider = when (themeMode) {
        ThemeMode.LIGHT -> ColorProvider(pick(light))
        ThemeMode.DARK -> ColorProvider(pick(dark))
        ThemeMode.SYSTEM -> androidx.glance.color.ColorProvider(pick(light), pick(dark))
    }
    return WidgetColors(
        bg = color { it.bg },
        panel = color { it.panel },
        fg = color { it.fg },
        muted = color { it.muted },
        border = color { it.border },
        accent = color { it.accent },
        tones = light.tones.indices.map { i -> color { it.tones[i] } },
        hsk = light.hskColors.indices.map { i -> color { it.hskColors[i] } },
        // Big character style: the accent, faint enough that the text over it stays easy to read.
        watermark = color { it.accent.copy(alpha = if (it === dark) 0.16f else 0.10f) },
    )
}

/** A colour resource for the app's light and dark themes and for following the system. */
private class YouColor(val light: Int, val dark: Int, val auto: Int) {
    fun res(themeMode: ThemeMode): Int = when (themeMode) {
        ThemeMode.LIGHT -> light
        ThemeMode.DARK -> dark
        ThemeMode.SYSTEM -> auto
    }
}

/** The wallpaper colours of Material You; [watermark] is a colour state list with its alpha. */
private class YouPalette(
    val bg: YouColor, val fg: YouColor, val gloss: YouColor, val reading: YouColor,
    val chip: YouColor, val onChip: YouColor, val watermark: YouColor,
)

/** Material You: a light tonal card (dark at night), filled chips. */
private val MaterialPalette = YouPalette(
    bg = YouColor(R.color.widget_my_bg_light, R.color.widget_my_bg_dark, R.color.widget_my_bg),
    fg = YouColor(R.color.widget_my_fg_light, R.color.widget_my_fg_dark, R.color.widget_my_fg),
    gloss = YouColor(R.color.widget_my_gloss_light, R.color.widget_my_gloss_dark, R.color.widget_my_gloss),
    reading = YouColor(R.color.widget_my_reading_light, R.color.widget_my_reading_dark, R.color.widget_my_reading),
    chip = YouColor(R.color.widget_my_chip_light, R.color.widget_my_chip_dark, R.color.widget_my_chip),
    onChip = YouColor(R.color.widget_my_on_chip_light, R.color.widget_my_on_chip_dark, R.color.widget_my_on_chip),
    watermark = YouColor(R.color.widget_my_wm_light, R.color.widget_my_wm_dark, R.color.widget_my_wm),
)


/**
 * SET-069: Material You takes its colours from the wallpaper (Android 12+, fixed colours before),
 * resolved by the launcher so they follow a wallpaper change. The app's theme setting still picks
 * light or dark.
 */
private fun materialColors(themeMode: ThemeMode): WidgetColors {
    val palette = MaterialPalette
    fun res(color: YouColor): ColorProvider = ColorProvider(color.res(themeMode))
    val bg = res(palette.bg)
    val reading = res(palette.reading)
    val chip = res(palette.chip)
    val onChip = res(palette.onChip)
    return WidgetColors(
        bg = bg, panel = bg, fg = res(palette.fg), muted = reading, border = chip, accent = reading,
        tones = emptyList(), hsk = emptyList(),
        gloss = res(palette.gloss),
        chip = chip,
        onChip = onChip,
        watermark = res(palette.watermark),
    )
}

/**
 * The big character's colour: in Material You the card's next tone at reduced strength, following
 * the wallpaper; otherwise the accent at about 10 % (16 % in dark). Day and night follow the
 * launcher on Android 12+.
 */
private fun watermarkColor(context: Context, style: WidgetStyle, themeMode: ThemeMode, mode: DictMode): (RemoteViews, Int) -> Unit {
    val night = themeMode == ThemeMode.DARK ||
        (themeMode == ThemeMode.SYSTEM && context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    if (style.wallpaper) {
        val res = MaterialPalette.watermark.res(themeMode)
        return { views, id ->
            if (Build.VERSION.SDK_INT >= 31) views.setColorStateList(id, "setTextColor", res)
            else views.setTextColor(id, context.getColorStateList(res).defaultColor)
        }
    }
    val light = (if (mode == DictMode.CANTONESE) LightDictionaryPalette.forCantonese(false) else LightDictionaryPalette).accent.copy(alpha = 0.08f).toArgb()
    val dark = (if (mode == DictMode.CANTONESE) DarkDictionaryPalette.forCantonese(true) else DarkDictionaryPalette).accent.copy(alpha = 0.13f).toArgb()
    return { views, id ->
        if (themeMode == ThemeMode.SYSTEM && Build.VERSION.SDK_INT >= 31) views.setColorInt(id, "setTextColor", light, dark)
        else views.setTextColor(id, if (night) dark else light)
    }
}
