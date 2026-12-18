package com.brumeh.pockethinge.panel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.brumeh.pockethinge.companion.FileKind
import com.brumeh.pockethinge.companion.FileRef

/** Reads one of the user's files for the panel; nothing is copied or kept. */
object FileRender {
    data object Gone
    class Lines(val lines: List<String>)
    /** A drawn image or PDF page; [pages] is the PDF's page count (1 for an image). */
    class Picture(val bitmap: Bitmap, val pages: Int)

    /** Text files up to this size are shown; bigger ones are cut there. */
    private const val MAX_TEXT = 2_000_000

    fun load(ctx: Context, f: FileRef, page: Int, width: Int): Any? {
        val uri = Uri.parse(f.uri)
        val r = ctx.contentResolver
        return when (f.kind) {
            FileKind.TEXT -> r.openInputStream(uri)?.use { Lines(String(it.readNBytes(MAX_TEXT)).lines()) }
            FileKind.IMAGE -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val sample = sampleFor(bounds.outWidth, width)
                r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                    ?.let { Picture(it, 1) }
            }
            FileKind.PDF -> r.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { pdf ->
                    pdf.openPage(page.coerceIn(0, pdf.pageCount - 1)).use { p ->
                        val bmp = Bitmap.createBitmap(width, width * p.height / p.width, Bitmap.Config.ARGB_8888)
                        // PDF pages are transparent where nothing is drawn.
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Picture(bmp, pdf.pageCount)
                    }
                }
            }
            FileKind.OTHER -> null
        }
    }

    /** The power-of-two step that keeps an image at least [target] wide, to spare memory. */
    fun sampleFor(imageWidth: Int, target: Int): Int {
        var s = 1
        while (target > 0 && imageWidth / (s * 2) >= target) s *= 2
        return s
    }
}
