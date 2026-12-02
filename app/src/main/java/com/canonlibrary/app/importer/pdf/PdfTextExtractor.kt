package com.canonlibrary.app.importer.pdf

import android.content.Context
import com.canonlibrary.app.importer.ImportFailure
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.InputStream
import kotlin.math.abs

/**
 * Reads the text of a PDF together with font, size, weight, slant and position of
 * every run of text, using PdfBox-Android (fully offline). Text is taken in content
 * order, which follows the columns of multi-column layouts.
 */
class PdfTextExtractor(context: Context) {

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun extract(input: InputStream, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): PdfDocumentText {
        val document = try {
            PDDocument.load(input, MemoryUsageSetting.setupMixed(48L * 1024 * 1024))
        } catch (e: InvalidPasswordException) {
            throw ImportFailure("This PDF is protected by a password, so its text cannot be read. Remove the password (for example by printing it to a new PDF) and try again.")
        } catch (e: Exception) {
            throw ImportFailure("This file could not be opened as a PDF. It may be damaged or not a PDF.", listOfNotNull(e.message))
        } catch (e: OutOfMemoryError) {
            throw ImportFailure("This PDF is too large to process on this phone.")
        }
        document.use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            val total = doc.numberOfPages
            if (total == 0) throw ImportFailure("This PDF has no pages.")
            val pages = ArrayList<PdfPage>(total)
            var imageOnly = 0
            val stripper = CollectingStripper()
            for (i in 1..total) {
                val page = doc.getPage(i - 1)
                stripper.startPage = i
                stripper.endPage = i
                try {
                    stripper.getText(doc)
                } catch (e: OutOfMemoryError) {
                    throw ImportFailure("This PDF is too large to process on this phone.")
                } catch (e: Exception) {
                    throw ImportFailure("Page $i of this PDF could not be read.", listOfNotNull(e.message))
                }
                val lines = stripper.takeLines(i)
                if (lines.isEmpty() && hasImages(page)) imageOnly++
                val box = page.cropBox ?: page.mediaBox
                pages += PdfPage(i, box.width, box.height, lines)
                onProgress(i, total)
            }
            val title = doc.documentInformation?.title?.trim()?.takeIf { it.isNotEmpty() }
            return PdfDocumentText(title, pages, imageOnly)
        }
    }

    private fun hasImages(page: PDPage): Boolean = try {
        val res = page.resources
        res?.xObjectNames?.any { res.getXObject(it) is PDImageXObject } == true
    } catch (e: Exception) {
        false
    }

    private class CollectingStripper : PDFTextStripper() {
        private val lines = mutableListOf<PdfLine>()
        private var current = mutableListOf<PdfSpan>()
        private var pendingSpace = false
        private var pageNo = 0

        init {
            sortByPosition = false
            suppressDuplicateOverlappingText = true
        }

        fun takeLines(page: Int): List<PdfLine> {
            flushLine()
            val out = lines.map { it.copy(page = page) }
            lines.clear()
            return out
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (textPositions.isEmpty()) return
            var run = StringBuilder()
            var first: TextPosition? = null
            var last: TextPosition? = null
            fun emit() {
                val f = first ?: return
                val l = last ?: return
                val t = run.toString()
                if (t.isNotEmpty()) {
                    val prefix = if (pendingSpace && current.isNotEmpty()) " " else ""
                    current += span(prefix + t, f, l)
                    pendingSpace = false
                }
                run = StringBuilder()
                first = null
            }
            for (tp in textPositions) {
                val f = first
                if (f != null && (tp.font != f.font || abs(tp.fontSizeInPt - f.fontSizeInPt) > 0.25f ||
                        abs(tp.yDirAdj - f.yDirAdj) > 0.5f)
                ) emit()
                if (first == null) first = tp
                last = tp
                run.append(tp.unicode ?: "")
            }
            emit()
        }

        private fun span(text: String, first: TextPosition, last: TextPosition): PdfSpan {
            val font = first.font
            val name = font?.name ?: ""
            val desc = font?.fontDescriptor
            val lname = name.lowercase()
            val bold = listOf("bold", "black", "heavy", "semibold", "demi").any { it in lname } ||
                (desc?.fontWeight ?: 0f) >= 600f || desc?.isForceBold == true
            val italic = "italic" in lname || "oblique" in lname || desc?.isItalic == true ||
                abs(desc?.italicAngle ?: 0f) > 0.5f
            val size = first.fontSizeInPt.takeIf { it > 0.5f } ?: first.heightDir
            return PdfSpan(
                text = text,
                x0 = first.xDirAdj,
                x1 = last.xDirAdj + last.widthDirAdj,
                baseline = first.yDirAdj,
                size = (Math.round(size * 4) / 4f),
                bold = bold,
                italic = italic,
                font = name.substringAfter('+'),
            )
        }

        override fun writeWordSeparator() {
            pendingSpace = true
        }

        override fun writeLineSeparator() = flushLine()
        override fun writeParagraphStart() = Unit
        override fun writeParagraphEnd() = flushLine()
        override fun writePageStart() = Unit
        override fun writePageEnd() = flushLine()

        private fun flushLine() {
            if (current.isNotEmpty() && current.any { it.text.isNotBlank() }) {
                lines += PdfLine(pageNo, merge(current))
            }
            current = mutableListOf()
            pendingSpace = false
        }

        /** PdfBox reports text word by word; join neighbouring runs that share one style. */
        private fun merge(spans: List<PdfSpan>): List<PdfSpan> {
            val out = ArrayList<PdfSpan>(spans.size)
            for (s in spans) {
                val last = out.lastOrNull()
                if (last != null && last.size == s.size && last.bold == s.bold && last.italic == s.italic &&
                    last.font == s.font && abs(last.baseline - s.baseline) < 0.6f
                ) {
                    out[out.size - 1] = last.copy(text = last.text + s.text, x1 = maxOf(last.x1, s.x1))
                } else {
                    out += s
                }
            }
            return out
        }
    }
}
