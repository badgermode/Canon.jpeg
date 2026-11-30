package com.canonlibrary.app.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.importer.pdf.PdfImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs the in-app PDF importer (PdfBox-Android + the generic structure parser) on
 * the two supplied PDFs and compares its output, reference by reference and word
 * by word, with the verified development-time extraction that ships in the app.
 */
@RunWith(AndroidJUnit4::class)
class PdfImportTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun reference(asset: String): ParsedCollection =
        JsonImporter.parse(context.assets.open("library/$asset").bufferedReader().use { it.readText() })

    private fun flat(p: ParsedCollection): Map<String, String> = buildMap {
        for (b in p.books) for (c in b.chapters) for (v in c.verses) {
            put("${b.name} ${c.number}:${v.label}", v.text.replace(Regex("\\s+"), " ").trim())
        }
    }

    data class Report(val expected: Int, val found: Int, val missing: List<String>, val extra: List<String>, val textDiffs: List<String>) {
        val sameRefs get() = missing.isEmpty() && extra.isEmpty()
        override fun toString() = buildString {
            appendLine("expected=$expected found=$found missing=${missing.size} extra=${extra.size} textDiffs=${textDiffs.size}")
            missing.take(15).forEach { appendLine("  MISSING $it") }
            extra.take(15).forEach { appendLine("  EXTRA   $it") }
            textDiffs.take(15).forEach { appendLine("  DIFF    $it") }
        }
    }

    private fun compare(expected: ParsedCollection, actual: ParsedCollection): Report {
        val e = flat(expected)
        val a = flat(actual)
        val diffs = e.keys.intersect(a.keys).filter { e[it] != a[it] }.map { k ->
            "$k\n      want: ${e[k]!!.take(160)}\n      got:  ${a[k]!!.take(160)}"
        }
        return Report(e.size, a.size, (e.keys - a.keys).toList(), (a.keys - e.keys).toList(), diffs)
    }

    private fun import(file: String): ParsedCollection {
        val f: File = TestEnv.resource("pdf/$file")
        val started = System.currentTimeMillis()
        val r = PdfImporter(context).parseFile(f, file, "test")
        println("Parsed $file in ${System.currentTimeMillis() - started} ms; warnings:")
        r.parsed.warnings.forEach { println("  - $it") }
        return r.parsed
    }

    @Test fun psalterPdfImportsFaithfully() {
        val parsed = import("Marcionite_Psalter-1.pdf")
        val report = compare(reference("marcionite-psalter.json"), parsed)
        println("PSALTER: $report")
        assertTrue(parsed.warnings.toString(), parsed.canImport)
        assertEquals("The Marcionite Psalter", parsed.meta.name)
        assertEquals(listOf("Core Psalms", "Secondly Psalms"), parsed.books.map { it.name })
        assertTrue(report.toString(), report.sameRefs)
        assertTrue(report.toString(), report.textDiffs.isEmpty())
    }

    @Test fun trueTestamentPdfImportsFaithfully() {
        val parsed = import("true-testament-v7.6-print-with-greek.pdf")
        // The app ships the True Testament as two collections; a PDF import keeps it as one.
        val ref = reference("true-testament-evangelion.json").let { ev ->
            ev.copy(books = ev.books + reference("true-testament-letters.json").books)
        }
        val report = compare(ref, parsed)
        println("TRUE TESTAMENT: $report")
        assertTrue(parsed.warnings.toString(), parsed.canImport)
        assertEquals(ref.books.map { it.name }, parsed.books.map { it.name })
        assertTrue(report.toString(), report.sameRefs)
        assertTrue(report.toString(), report.textDiffs.isEmpty())
        // the Orthodox reference / attestation stays out of the verse text
        val ev11 = parsed.books[0].chapters[0].verses[0]
        assertEquals("[Lk. 3:1] (A)", ev11.marker)
    }
}
