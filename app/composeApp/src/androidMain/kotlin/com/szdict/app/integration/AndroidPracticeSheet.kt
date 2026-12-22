package com.szdict.app.integration

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.szdict.app.feature.entry.PracticeSheetPrinter
import com.szdict.app.feature.entry.practice.PracticeSheet
import com.szdict.app.feature.entry.practice.PracticeSheetRenderer
import com.szdict.app.feature.entry.practice.SheetCanvas
import com.szdict.app.feature.entry.practice.SheetFont
import com.szdict.app.feature.entry.practice.SheetPaper
import com.szdict.app.feature.entry.practice.SheetPath
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * MED-092 on Android: the sheet is drawn here with PdfDocument and handed to the system print
 * dialog, which prints it or saves it as a PDF. No network, nothing stored by the app: the PDF is
 * written straight into the print framework's file and drawn again when the paper size changes.
 */
internal class AndroidPracticeSheet(context: Context) : PracticeSheetPrinter, Application.ActivityLifecycleCallbacks {
    private val app = context.applicationContext as Application
    private var front = WeakReference<Activity>(null)
    private val fonts by lazy { SheetTypefaces(app) }

    init {
        app.registerActivityLifecycleCallbacks(this)
    }

    override fun print(sheet: PracticeSheet, paper: SheetPaper) {
        val activity = front.get() ?: return
        val manager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val media = if (paper == SheetPaper.LETTER) PrintAttributes.MediaSize.NA_LETTER else PrintAttributes.MediaSize.ISO_A4
        runCatching {
            manager.print("${sheet.word} practice sheet", SheetAdapter(sheet, paper, fonts), PrintAttributes.Builder().setMediaSize(media).build())
        }
    }

    override fun onActivityResumed(activity: Activity) { front = WeakReference(activity) }
    override fun onActivityStarted(activity: Activity) { front = WeakReference(activity) }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {
        if (front.get() === activity) front = WeakReference(null)
    }

    private class SheetAdapter(val sheet: PracticeSheet, var paper: SheetPaper, val fonts: SheetTypefaces) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) {
                callback.onLayoutCancelled()
                return
            }
            val chosen = paperFor(new.mediaSize) ?: paper
            val changed = chosen != paper || old == null
            paper = chosen
            val info = PrintDocumentInfo.Builder("${sheet.word} practice sheet.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PracticeSheetRenderer.pageCount(sheet, paper))
                .build()
            callback.onLayoutFinished(info, changed)
        }

        override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
            try {
                val bytes = renderPdf(sheet, paper, fonts)
                if (cancel.isCanceled) {
                    callback.onWriteCancelled()
                    return
                }
                FileOutputStream(destination.fileDescriptor).use { it.write(bytes) }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }

        /** Letter for the North American sizes, A4 for the rest; null when the dialog has none yet. */
        private fun paperFor(media: PrintAttributes.MediaSize?): SheetPaper? = when {
            media == null -> null
            minOf(media.widthMils, media.heightMils) in 8400..8600 -> SheetPaper.LETTER
            else -> SheetPaper.A4
        }
    }
}

private const val MM = 72f / 25.4f
private const val PT = 25.4f / 72f

internal fun renderPdf(sheet: PracticeSheet, paper: SheetPaper, fonts: SheetTypefaces): ByteArray {
    val doc = PdfDocument()
    try {
        PracticeSheetRenderer.render(sheet, paper, AndroidSheetCanvas(doc, (paper.width * MM).roundToInt(), (paper.height * MM).roundToInt(), fonts))
        return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
    } finally {
        doc.close()
    }
}

/** The app's bundled Source Sans 3 (Compose resources, already in the APK). */
internal class SheetTypefaces(context: Context) {
    private val assets = context.assets
    private fun load(name: String, fallback: Typeface): Typeface =
        runCatching { Typeface.createFromAsset(assets, "composeResources/com.szdict.app.resources/font/$name.otf") }.getOrDefault(fallback)
    val regular = load("source_sans_3_regular", Typeface.DEFAULT)
    val semibold = load("source_sans_3_semibold", Typeface.DEFAULT_BOLD)
    val bold = load("source_sans_3_bold", Typeface.DEFAULT_BOLD)
    operator fun get(font: SheetFont): Typeface = when (font) {
        SheetFont.REGULAR -> regular
        SheetFont.SEMIBOLD -> semibold
        SheetFont.BOLD -> bold
    }
}

/** The sheet's canvas on a PdfDocument page: points scaled to millimetres. */
private class AndroidSheetCanvas(val doc: PdfDocument, val widthPt: Int, val heightPt: Int, val fonts: SheetTypefaces) : SheetCanvas {
    private var page: PdfDocument.Page? = null
    private var number = 0
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }

    override fun beginPage() {
        val p = doc.startPage(PdfDocument.PageInfo.Builder(widthPt, heightPt, ++number).create())
        p.canvas.scale(MM, MM)
        page = p
    }

    override fun endPage() {
        page?.let { doc.finishPage(it) }
        page = null
    }

    private fun path(p: SheetPath, evenOdd: Boolean = false) = Path().apply {
        fillType = if (evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
        p.replay(::moveTo, ::lineTo, ::cubicTo, ::close)
    }

    private fun Paint.colour(color: Long, alpha: Float = 1f) {
        this.color = color.toInt()
        this.alpha = ((color ushr 24 and 0xFF) * alpha).roundToInt().coerceIn(0, 255)
    }

    override fun fill(path: SheetPath, color: Long, alpha: Float, evenOdd: Boolean) {
        fillPaint.colour(color, alpha)
        page?.canvas?.drawPath(path(path, evenOdd), fillPaint)
    }

    override fun stroke(path: SheetPath, color: Long, width: Float, dash: FloatArray?, round: Boolean) {
        strokePaint.colour(color)
        strokePaint.strokeWidth = width
        strokePaint.pathEffect = dash?.let { DashPathEffect(it, 0f) }
        strokePaint.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        strokePaint.strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
        page?.canvas?.drawPath(path(path), strokePaint)
    }

    private fun textSetup(font: SheetFont, sizePt: Float) {
        textPaint.typeface = fonts[font]
        textPaint.textSize = sizePt * PT
    }

    override fun text(x: Float, baseline: Float, text: String, font: SheetFont, sizePt: Float, color: Long) {
        textSetup(font, sizePt)
        textPaint.colour(color)
        page?.canvas?.drawText(text, x, baseline, textPaint)
    }

    override fun textWidth(text: String, font: SheetFont, sizePt: Float): Float {
        textSetup(font, sizePt)
        return textPaint.measureText(text)
    }

    private val metrics = HashMap<SheetFont, Paint.FontMetrics>()
    private fun metrics(font: SheetFont) = metrics.getOrPut(font) {
        Paint().apply { typeface = fonts[font]; textSize = 100f }.fontMetrics
    }

    override fun ascent(font: SheetFont): Float = -metrics(font).ascent / 100f
    override fun descent(font: SheetFont): Float = -metrics(font).descent / 100f
}
