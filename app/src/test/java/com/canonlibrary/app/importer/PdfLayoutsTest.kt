package com.canonlibrary.app.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.importer.pdf.PdfImporter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream

/** The PDF importer on layouts other than the two supplied PDFs, and on files it must refuse. */
@RunWith(AndroidJUnit4::class)
class PdfLayoutsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun init() = PDFBoxResourceLoader.init(context)

    private fun verseText(book: String, ch: Int, v: Int) = "This is verse $v of chapter $ch of $book, written plainly."

    /** Breaks a line at the last space before [n] characters, as a typesetter would. */
    private fun wrap(t: String, n: Int): Pair<String, String> {
        val i = t.lastIndexOf(' ', n)
        return t.substring(0, i) to t.substring(i + 1)
    }

    /** A conventional two-column Bible page layout. */
    private fun twoColumnBible(file: File) {
        val books = listOf("GENESIS" to listOf(5, 5), "EXODUS" to listOf(5, 4))
        PDDocument().use { doc ->
            val regular = PDType1Font.TIMES_ROMAN
            val bold = PDType1Font.TIMES_BOLD
            val italic = PDType1Font.TIMES_ITALIC
            var pageNo = 0
            for ((book, chapters) in books) {
                pageNo++
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    fun text(font: PDFont, size: Float, x: Float, y: Float, s: String, rise: Float = 0f) {
                        cs.beginText(); cs.setFont(font, size); cs.setTextRise(rise); cs.newLineAtOffset(x, y); cs.showText(s); cs.endText()
                    }
                    // running header + page number
                    text(italic, 8f, 50f, 815f, "${book.lowercase().replaceFirstChar { it.uppercase() }} 1")
                    text(regular, 8f, 295f, 25f, pageNo.toString())
                    // book title
                    text(bold, 22f, 230f, 765f, book)
                    // two columns of verses
                    val cols = listOf(50f, 310f)
                    var col = 0
                    var y = 720f
                    fun newLine() {
                        y -= 14f
                        if (y < 120f) { col++; y = 720f }
                    }
                    for ((ci, verses) in chapters.withIndex()) {
                        val ch = ci + 1
                        val x = cols[col]
                        // drop chapter number sharing the first line of the chapter (verse 1 is unnumbered)
                        text(bold, 26f, x, y - 4f, ch.toString())
                        val (a1, b1) = wrap(verseText(book.lowercase(), ch, 1), 40)
                        text(regular, 10f, x + 22f, y, a1)
                        newLine()
                        text(regular, 10f, cols[col], y, b1)
                        newLine()
                        var v = 2
                        while (v <= verses) {
                            val cx = cols[col]
                            if (v == 3 && v + 1 <= verses) {
                                // two short verses on one line
                                text(regular, 6.5f, cx, y, "3", rise = 3.5f)
                                text(regular, 10f, cx + 5f, y, "Short three.")
                                text(regular, 6.5f, cx + 62f, y, "4", rise = 3.5f)
                                text(regular, 10f, cx + 67f, y, "Short four.")
                                newLine()
                                v += 2
                                continue
                            }
                            val t = verseText(book.lowercase(), ch, v)
                            text(regular, 6.5f, cx, y, v.toString(), rise = 3.5f)
                            val (a, b) = wrap(t, 38)
                            text(regular, 10f, cx + 6f, y, a)
                            newLine()
                            text(regular, 10f, cols[col], y, b) // wrapped continuation
                            newLine()
                            v++
                        }
                        newLine()
                    }
                    // footnote at the foot of the page
                    text(regular, 7f, 50f, 70f, "a 1:2 Or, an alternative reading for this word.")
                }
            }
            doc.save(file)
        }
    }

    private fun parse(file: File) = PdfImporter(context).parseFile(file, file.name, "t").parsed

    @Test fun twoColumnBibleWithDropNumbersAndSuperscripts() {
        val f = File.createTempFile("bible", ".pdf")
        twoColumnBible(f)
        val p = parse(f)
        assertTrue(p.warnings.toString(), p.canImport)
        assertEquals(listOf("Genesis", "Exodus"), p.books.map { it.name })
        assertEquals(listOf(1, 2), p.books[0].chapters.map { it.number })
        assertEquals(listOf("1", "2", "3", "4", "5"), p.books[0].chapters[0].verses.map { it.label })
        assertEquals(listOf("1", "2", "3", "4"), p.books[1].chapters[1].verses.map { it.label })
        assertEquals(verseText("genesis", 1, 1), p.books[0].chapters[0].verses[0].text)
        assertEquals(verseText("genesis", 2, 5), p.books[0].chapters[1].verses[4].text)
        assertEquals("Short three.", p.books[1].chapters[0].verses[2].text)
        assertEquals("Short four.", p.books[1].chapters[0].verses[3].text)
        // footnotes and page furniture stay out of the verses
        assertTrue(p.books.flatMap { b -> b.chapters.flatMap { it.verses } }.none { "alternative reading" in it.text || it.text.endsWith(" 1") })
    }

    @Test fun scannedPdfIsRefusedWithAnExplanation() {
        val f = File.createTempFile("scan", ".pdf")
        PDDocument().use { doc ->
            repeat(3) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                val w = 40; val h = 40
                val raw = ByteArray(w * h * 3) { 200.toByte() }
                val deflated = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(raw) } }.toByteArray()
                val img = PDImageXObject(doc, ByteArrayInputStream(deflated), COSName.FLATE_DECODE, w, h, 8, PDDeviceRGB.INSTANCE)
                PDPageContentStream(doc, page).use { it.drawImage(img, 50f, 50f, 495f, 742f) }
            }
            doc.save(f)
        }
        try {
            parse(f); fail("a scanned PDF must not import")
        } catch (e: ImportFailure) {
            assertTrue(e.message, e.message!!.contains("scanned"))
            assertTrue(e.details.any { "OCR" in it })
        }
    }

    @Test fun notAPdfIsRefused() {
        val f = File.createTempFile("junk", ".pdf").apply { writeText("this is not a pdf at all") }
        try {
            parse(f); fail()
        } catch (e: ImportFailure) {
            assertTrue(e.message!!.contains("could not be opened"))
        }
    }

    @Test fun proseWithoutVerseNumbersIsRefused() {
        val f = File.createTempFile("prose", ".pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                var y = 780f
                repeat(30) { i ->
                    cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 11f); cs.newLineAtOffset(50f, y)
                    cs.showText("An ordinary paragraph of prose, line ${i + 1}, with no verse numbers in it.")
                    cs.endText(); y -= 16f
                }
            }
            doc.save(f)
        }
        try {
            parse(f); fail()
        } catch (e: ImportFailure) {
            assertTrue(e.message!!.contains("verse numbers"))
        }
    }
}
