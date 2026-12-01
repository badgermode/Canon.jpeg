package com.canonlibrary.app.audit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.pdf.PdfImporter
import com.canonlibrary.app.importer.pdf.PdfTextExtractor
import org.junit.Test
import org.junit.runner.RunWith

/** Temporary audit: what does the 1.2.0 importer make of the Odes of Solomon PDF? */
@RunWith(AndroidJUnit4::class)
class OdesAuditTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun auditOdes() {
        val f = TestEnv.resource("pdf/Odes_of_Solomon.pdf")
        val text = f.inputStream().buffered().use { PdfTextExtractor(context).extract(it) { _, _ -> } }
        println("AUDIT pages=${text.pages.size} title=${text.title} imageOnly=${text.imageOnlyPages}")
        for (p in text.pages.take(2)) for (l in p.lines.take(14)) {
            println("AUDIT p${p.index} x0=${"%.1f".format(l.x0)} x1=${"%.1f".format(l.x1)} base=${"%.1f".format(l.baseline)} size=${l.mainSize} bold=${l.allBold} | ${l.spans.joinToString("|") { s -> "${s.text}{${s.size},${if (s.bold) "B" else ""}${if (s.italic) "I" else ""}}" }.take(150)}")
        }
        try {
            val r = PdfImporter(context).parseFile(f, "Odes_of_Solomon.pdf", "audit")
            val p = r.parsed
            println("AUDIT result: books=${p.books.size} chapters=${p.chapterCount} verses=${p.verseCount} canImport=${p.canImport}")
            for (b in p.books) {
                println("AUDIT book ${b.name} label=${b.chapterLabel} chapters=${b.chapters.map { "${it.number}(${it.verses.size})" }}")
                for (c in b.chapters.take(3)) for (v in c.verses.take(4)) println("AUDIT   ${c.number}:${v.label} ${v.text.take(90)}")
            }
            p.warnings.forEach { println("AUDIT warning: $it") }
        } catch (e: ImportFailure) {
            println("AUDIT FAILURE: ${e.message} ${e.details}")
        }
    }
}
