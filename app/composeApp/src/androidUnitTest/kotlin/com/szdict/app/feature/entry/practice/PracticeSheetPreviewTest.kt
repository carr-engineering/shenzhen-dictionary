package com.szdict.app.feature.entry.practice

import com.szdict.app.feature.entry.byShownParts
import engineering.carr.hanzianimator.codec.StrokePack
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Draws sample practice sheets to PNG through java.awt, with the app's fonts and stroke pack,
 * for looking at the shared layout (MED-090…092) without a device. Runs only when
 * build/sheet-preview/strokes.hzp (the APK's assets/strokes/strokes.hzp) is there; writes beside it.
 */
class PracticeSheetPreviewTest {
    private val dir = File("build/sheet-preview")

    @Test
    fun drawSamples() {
        val packFile = File(dir, "strokes.hzp")
        if (!packFile.exists()) return
        val pack = StrokePack(packFile.readBytes())
        fun orders(word: String) = codePointStrings(word).mapNotNull { ch -> pack.read(ch)?.let { ch to it.byShownParts() } }.toMap()
        val samples = listOf(
            Triple("事业", listOf("shì" to 4, "yè" to 4), listOf("matter; thing; item; work; affair", "line of business; industry; occupation; job")),
            Triple("组织", listOf("zǔ" to 3, "zhī" to 1), listOf("to form; to make up; group", "to weave; to knit; fabric")),
            Triple("一路平安", listOf("yī" to 1, "lù" to 4, "píng" to 2, "ān" to 1), listOf("one; single", "road; path", "flat; level; peaceful", "calm; safe; peace")),
        )
        for ((word, syllables, glosses) in samples) {
            val o = orders(word)
            val chars = codePointStrings(word).distinct().mapIndexedNotNull { i, ch ->
                o[ch]?.let { SheetChar(ch, it, syllables[i].first, syllables[i].second, glosses[i]) }
            }
            val sheet = PracticeSheet(
                mandarin = true, word = word, syllables = syllables,
                senses = listOf("undertaking", "project", "activity", "(charitable, political or revolutionary) cause", "career", "occupation"),
                level = 5, pos = listOf("noun", "verb"), url = "https://szdict.com/zh-hans/word/$word/x",
                chars = chars, glyphs = o,
            )
            for (paper in SheetPaper.entries) {
                val canvas = AwtCanvas(paper, File("../composeApp/src/commonMain/composeResources/font"))
                PracticeSheetRenderer.render(sheet, paper, canvas)
                canvas.pages.forEachIndexed { n, image -> ImageIO.write(image, "png", File(dir, "$word-${paper.name.lowercase()}-${n + 1}.png")) }
                assertTrue(canvas.pages.isNotEmpty())
            }
        }
    }

    @Test
    fun qrCodeIsTheStandardSize() {
        assertTrue(QrCode.encode("https://szdict.com/zh-hans/word/%E4%BA%8B%E4%B8%9A/shi4-ye4").size in setOf(29, 33, 37, 41))
        if (!dir.exists()) return
        File(dir, "qr.txt").writeText(qrText("https://szdict.com/zh-hans/word/%E4%BA%8B%E4%B8%9A/shi4-ye4"))
        // Longer links reach the versions with version information (7 and up) and several blocks.
        listOf(20, 90, 130, 200, 400).forEach { n -> File(dir, "qr-$n.txt").writeText(qrText("https://szdict.com/" + "x".repeat(n - 19))) }
    }

    private fun qrText(url: String): String {
        val code = QrCode.encode(url)
        return (0 until code.size).joinToString("\n") { y -> (0 until code.size).joinToString("") { x -> if (code.isDark(x, y)) "#" else "." } }
    }
}

/** A SheetCanvas on java.awt images, 8 px per millimetre. */
private class AwtCanvas(val paper: SheetPaper, fontDir: File) : SheetCanvas {
    val pages = mutableListOf<BufferedImage>()
    private val scale = 8.0
    private var g: java.awt.Graphics2D? = null
    private val fonts = mapOf(
        SheetFont.REGULAR to "source_sans_3_regular", SheetFont.SEMIBOLD to "source_sans_3_semibold", SheetFont.BOLD to "source_sans_3_bold",
    ).mapValues { (_, name) -> runCatching { Font.createFont(Font.TRUETYPE_FONT, File(fontDir, "$name.otf")) }.getOrElse { Font("SansSerif", Font.PLAIN, 1) } }

    override fun beginPage() {
        val image = BufferedImage((paper.width * scale).toInt(), (paper.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        pages += image
        g = image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            scale(scale, scale)
        }
    }

    override fun endPage() { g?.dispose(); g = null }

    private fun path(p: SheetPath, evenOdd: Boolean = false) = Path2D.Float(if (evenOdd) Path2D.WIND_EVEN_ODD else Path2D.WIND_NON_ZERO).apply {
        p.replay({ x, y -> moveTo(x, y) }, { x, y -> lineTo(x, y) }, { a, b, c, d, x, y -> curveTo(a, b, c, d, x, y) }, { closePath() })
    }

    private fun color(c: Long, alpha: Float = 1f) = Color((c shr 16 and 0xFF).toInt(), (c shr 8 and 0xFF).toInt(), (c and 0xFF).toInt(), ((c ushr 24 and 0xFF) * alpha).toInt())

    override fun fill(path: SheetPath, color: Long, alpha: Float, evenOdd: Boolean) {
        g!!.color = color(color, alpha)
        g!!.fill(path(path, evenOdd))
    }

    override fun stroke(path: SheetPath, color: Long, width: Float, dash: FloatArray?, round: Boolean) {
        g!!.color = color(color)
        g!!.stroke = BasicStroke(width, if (round) BasicStroke.CAP_ROUND else BasicStroke.CAP_BUTT, if (round) BasicStroke.JOIN_ROUND else BasicStroke.JOIN_MITER, 10f, dash, 0f)
        g!!.draw(path(path))
    }

    private fun font(font: SheetFont, sizePt: Float) = fonts.getValue(font).deriveFont(sizePt * 25.4f / 72f)

    override fun text(x: Float, baseline: Float, text: String, font: SheetFont, sizePt: Float, color: Long) {
        g!!.color = color(color)
        g!!.font = font(font, sizePt)
        g!!.drawString(text, x, baseline)
    }

    private val measure = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    override fun textWidth(text: String, font: SheetFont, sizePt: Float): Float =
        font(font, sizePt).getStringBounds(text, measure.fontRenderContext).width.toFloat()

    override fun ascent(font: SheetFont) = fonts.getValue(font).deriveFont(100f).getLineMetrics("Hg", measure.fontRenderContext).ascent / 100f
    override fun descent(font: SheetFont) = -fonts.getValue(font).deriveFont(100f).getLineMetrics("Hg", measure.fontRenderContext).descent / 100f
}
