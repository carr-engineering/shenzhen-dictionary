package com.szdict.app.integration

import com.szdict.app.feature.entry.PracticeSheetPrinter
import com.szdict.app.feature.entry.practice.PracticeSheet
import com.szdict.app.feature.entry.practice.PracticeSheetRenderer
import com.szdict.app.feature.entry.practice.SheetCanvas
import com.szdict.app.feature.entry.practice.SheetFont
import com.szdict.app.feature.entry.practice.SheetPaper
import com.szdict.app.feature.entry.practice.SheetPath
import com.szdict.app.platform.runOnMain
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.useContents
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.CGContextAddCurveToPoint
import platform.CoreGraphics.CGContextAddLineToPoint
import platform.CoreGraphics.CGContextBeginPath
import platform.CoreGraphics.CGContextClosePath
import platform.CoreGraphics.CGContextEOFillPath
import platform.CoreGraphics.CGContextFillPath
import platform.CoreGraphics.CGContextMoveToPoint
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetLineCap
import platform.CoreGraphics.CGContextSetLineDash
import platform.CoreGraphics.CGContextSetLineJoin
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetRGBStrokeColor
import platform.CoreGraphics.CGContextStrokePath
import platform.CoreGraphics.CGFloatVar
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreText.CTFontManagerRegisterFontsForURL
import platform.CoreText.kCTFontManagerScopeProcess
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSBundle
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIDevice
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsPDFRenderer
import platform.UIKit.UIGraphicsPDFRendererContext
import platform.UIKit.UIGraphicsPDFRendererFormat
import platform.UIKit.UIGraphicsSetPDFContextURLForRect
import platform.UIKit.UIPrintInfo
import platform.UIKit.UIPrintInfoOutputType
import platform.UIKit.UIPrintInteractionController
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIViewController
import platform.UIKit.drawAtPoint
import platform.UIKit.sizeWithAttributes
import platform.Foundation.NSData

/**
 * MED-092 on iOS: the sheet is drawn here with UIGraphicsPDFRenderer, in memory, and handed to the
 * print sheet (which also shares or saves it). No network and nothing written to disk.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosPracticeSheet : PracticeSheetPrinter {
    override fun print(sheet: PracticeSheet, paper: SheetPaper) {
        runOnMain {
            val data = renderPdf(sheet, paper)
            val controller = UIPrintInteractionController.sharedPrintController
            controller.printInfo = UIPrintInfo.printInfo().apply {
                outputType = UIPrintInfoOutputType.UIPrintInfoOutputGeneral
                jobName = "${sheet.word} practice sheet"
            }
            controller.printingItem = data
            val top = topController()
            val view = top?.view
            if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad && view != null) {
                val rect = view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, 1.0, 1.0) }
                controller.presentFromRect(rect, inView = view, animated = true, completionHandler = null)
            } else {
                controller.presentAnimated(true, completionHandler = null)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun topController(): UIViewController? {
        var controller = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (controller?.presentedViewController != null) controller = controller.presentedViewController
        return controller
    }
}

private const val MM = 72.0 / 25.4
private const val PT = 25.4 / 72.0

@OptIn(ExperimentalForeignApi::class)
internal fun renderPdf(sheet: PracticeSheet, paper: SheetPaper): NSData {
    SheetFonts.register()
    val format = UIGraphicsPDFRendererFormat.defaultFormat() as UIGraphicsPDFRendererFormat
    format.documentInfo = mapOf<Any?, Any?>("Title" to sheet.title, "Author" to "Shenzhen Dictionary")
    val renderer = UIGraphicsPDFRenderer(bounds = CGRectMake(0.0, 0.0, paper.width * MM, paper.height * MM), format = format)
    return renderer.PDFDataWithActions { context ->
        if (context != null) PracticeSheetRenderer.render(sheet, paper, IosSheetCanvas(context))
    }
}

/** The app's bundled Source Sans 3, registered with Core Text for this process once. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private object SheetFonts {
    private var done = false

    fun register() {
        if (done) return
        done = true
        for (file in listOf("source_sans_3_regular", "source_sans_3_semibold", "source_sans_3_bold")) {
            val path = NSBundle.mainBundle.pathForResource(file, "otf", "compose-resources/composeResources/com.szdict.app.resources/font") ?: continue
            val url = NSURL.fileURLWithPath(path)
            val ref = CFBridgingRetain(url)
            @Suppress("UNCHECKED_CAST")
            CTFontManagerRegisterFontsForURL(ref as CFURLRef?, kCTFontManagerScopeProcess, null)
            CFBridgingRelease(ref)
        }
    }

    fun font(font: SheetFont, size: Double): UIFont {
        val name = when (font) {
            SheetFont.REGULAR -> "SourceSans3-Regular"
            SheetFont.SEMIBOLD -> "SourceSans3-Semibold"
            SheetFont.BOLD -> "SourceSans3-Bold"
        }
        return UIFont.fontWithName(name, size) ?: when (font) {
            SheetFont.REGULAR -> UIFont.systemFontOfSize(size)
            else -> UIFont.boldSystemFontOfSize(size)
        }
    }
}

/** The sheet's canvas on a PDF renderer page: points scaled to millimetres (UIKit is y down already). */
@OptIn(ExperimentalForeignApi::class)
private class IosSheetCanvas(val context: UIGraphicsPDFRendererContext) : SheetCanvas {
    private val cg: CGContextRef? get() = context.CGContext

    override fun beginPage() {
        context.beginPage()
        CGContextSaveGState(cg)
        CGContextScaleCTM(cg, MM, MM)
    }

    override fun endPage() {
        CGContextRestoreGState(cg)
    }

    private fun add(p: SheetPath) {
        val c = cg
        CGContextBeginPath(c)
        p.replay(
            { x, y -> CGContextMoveToPoint(c, x.toDouble(), y.toDouble()) },
            { x, y -> CGContextAddLineToPoint(c, x.toDouble(), y.toDouble()) },
            { a, b, d, e, x, y -> CGContextAddCurveToPoint(c, a.toDouble(), b.toDouble(), d.toDouble(), e.toDouble(), x.toDouble(), y.toDouble()) },
            { CGContextClosePath(c) },
        )
    }

    private fun channels(color: Long) = doubleArrayOf(
        (color ushr 16 and 0xFF) / 255.0, (color ushr 8 and 0xFF) / 255.0, (color and 0xFF) / 255.0, (color ushr 24 and 0xFF) / 255.0,
    )

    override fun fill(path: SheetPath, color: Long, alpha: Float, evenOdd: Boolean) {
        val c = channels(color)
        CGContextSetRGBFillColor(cg, c[0], c[1], c[2], c[3] * alpha)
        add(path)
        if (evenOdd) CGContextEOFillPath(cg) else CGContextFillPath(cg)
    }

    override fun stroke(path: SheetPath, color: Long, width: Float, dash: FloatArray?, round: Boolean) {
        val c = channels(color)
        CGContextSaveGState(cg)
        CGContextSetRGBStrokeColor(cg, c[0], c[1], c[2], c[3])
        CGContextSetLineWidth(cg, width.toDouble())
        CGContextSetLineCap(cg, if (round) CGLineCap.kCGLineCapRound else CGLineCap.kCGLineCapButt)
        CGContextSetLineJoin(cg, if (round) CGLineJoin.kCGLineJoinRound else CGLineJoin.kCGLineJoinMiter)
        if (dash != null) memScoped {
            val values = allocArray<CGFloatVar>(dash.size)
            dash.forEachIndexed { i, v -> values[i] = v.toDouble() }
            CGContextSetLineDash(cg, 0.0, values, dash.size.toULong())
        }
        add(path)
        CGContextStrokePath(cg)
        CGContextRestoreGState(cg)
    }

    private fun attributes(font: SheetFont, sizePt: Float, color: Long): Map<Any?, Any?> {
        val c = channels(color)
        return mapOf(
            NSFontAttributeName to SheetFonts.font(font, sizePt * PT),
            NSForegroundColorAttributeName to UIColor(red = c[0], green = c[1], blue = c[2], alpha = c[3]),
        )
    }

    override fun text(x: Float, baseline: Float, text: String, font: SheetFont, sizePt: Float, color: Long) {
        val ui = SheetFonts.font(font, sizePt * PT)
        NSString.create(string = text).drawAtPoint(CGPointMake(x.toDouble(), baseline - ui.ascender), withAttributes = attributes(font, sizePt, color))
    }

    override fun textWidth(text: String, font: SheetFont, sizePt: Float): Float =
        NSString.create(string = text).sizeWithAttributes(attributes(font, sizePt, 0xFF000000L)).useContents { width }.toFloat()

    override fun ascent(font: SheetFont): Float = (SheetFonts.font(font, 100.0).ascender / 100.0).toFloat()
    override fun descent(font: SheetFont): Float = (SheetFonts.font(font, 100.0).descender / 100.0).toFloat()

    override fun link(url: String, x: Float, y: Float, w: Float, h: Float) {
        val target = NSURL.URLWithString(url) ?: return
        UIGraphicsSetPDFContextURLForRect(target, CGRectMake(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()))
    }
}
