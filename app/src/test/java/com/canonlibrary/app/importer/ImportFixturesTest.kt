package com.canonlibrary.app.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.analysis.Confidence
import com.canonlibrary.app.importer.analysis.ImportDraft
import com.canonlibrary.app.importer.analysis.Numbering
import com.canonlibrary.app.importer.doc.DocFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The 1.3 import tests on real documents (see docs/IMPORT_ASSESSMENT.md, tests A–G):
 *
 *  A  Bible PDF: three pages of the Berean Standard Bible (2 John, 3 John, Jude)
 *  B  plain-text Bibles: one verse per line with its reference; chapters with inline verse numbers
 *  C  the Odes of Solomon PDF supplied by the user, checked against an independent extraction
 *  E  EPUB with heading levels (works, chapters, section headings, superscript verse numbers)
 *  F  plain text without any headings (the BSB preface)
 *  G  poetry with stanzas and irregular numbering (the supplied Marcionite Psalter, as plain text)
 *
 * The Bible and Psalter texts are compared verse by verse with the verified texts bundled in the app.
 */
@RunWith(AndroidJUnit4::class)
class ImportFixturesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun read(path: String): DocumentImporter.Result {
        val f = TestEnv.resource(path)
        return DocumentImporter(context).readFile(f, f.name)
    }

    private fun asset(name: String): ParsedCollection =
        JsonImporter.parse(context.assets.open("library/$name").bufferedReader().readText())

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()

    /** Verse texts of [works] in [draft] against the same works of the verified [reference]; returns the mismatches. */
    private fun compare(draft: ImportDraft, reference: ParsedCollection, works: List<String>): List<String> {
        val bad = ArrayList<String>()
        for (name in works) {
            val w = draft.works.firstOrNull { it.name == name } ?: run { bad += "missing work $name"; continue }
            val ref = reference.books.first { it.name == name }
            assertEquals("$name: sections", ref.chapters.size, w.sections.size)
            ref.chapters.zip(w.sections).forEach { (rc, s) ->
                val numbered = s.blocks.filter { it.printed != null }
                assertEquals("$name ${rc.number}: verse numbers", rc.verses.map { it.label }, numbered.map { it.printed })
                rc.verses.zip(numbered).forEach { (rv, b) ->
                    if (norm(rv.text) != norm(b.text)) bad += "$name ${rc.number}:${rv.label}\n   expected: ${norm(rv.text)}\n   imported: ${norm(b.text)}"
                }
            }
        }
        return bad
    }

    // ---- A: Bible PDF ------------------------------------------------------------------------------

    @Test fun a_biblePdf() {
        val r = read("pdf/bsb-2john-3john-jude.pdf")
        val d = r.draft
        assertEquals(DocFormat.PDF, r.format)
        assertEquals(listOf("2 John", "3 John", "Jude"), d.works.map { it.name })
        assertEquals(listOf(13, 14, 25), d.works.map { w -> w.sections.single().blocks.count { it.printed != null } })
        val bad = compare(d, asset("bsb-new-testament.json"), listOf("2 John", "3 John", "Jude"))
        bad.forEach { println("A mismatch: $it") }
        assertTrue("${bad.size} verses differ from the verified text", bad.isEmpty())
        val parsed = d.toParsed(r.id)
        assertTrue(parsed.errors.toString(), parsed.canImport)
        // plain chapters keep conventional references
        val book = parsed.books.first { it.name == "Jude" }
        assertNull(book.chapters.single().label)
    }

    // ---- B: plain-text Bibles ----------------------------------------------------------------------

    @Test fun b_textBibleWithReferences() {
        val r = read("import/bsb-titus-philemon-references.txt")
        val d = r.draft
        assertEquals("Berean Standard Bible: Titus and Philemon", d.name)
        assertEquals(listOf("Titus", "Philemon"), d.works.map { it.name })
        val bad = compare(d, asset("bsb-new-testament.json"), listOf("Titus", "Philemon"))
        bad.forEach { println("B1 mismatch: $it") }
        assertTrue(bad.isEmpty())
    }

    @Test fun b_textBibleWithChapterHeadings() {
        val r = read("import/bsb-titus-chapters.txt")
        val d = r.draft
        assertEquals(Confidence.HIGH, d.report.confidence)
        assertEquals(listOf("Titus"), d.works.map { it.name })
        val w = d.works.single()
        assertEquals(Numbering.VERSES, w.numbering)
        // the section headings printed between verses are kept as headings, not as verse text
        val v1 = w.sections[0].blocks.first()
        assertEquals("1", v1.printed)
        assertEquals("Paul’s Greeting to Titus (2 Corinthians 8:16–24)", v1.heading)
        assertEquals("Appointing Elders on Crete (1 Timothy 3:1–7; 1 Peter 5:1–4)", w.sections[0].blocks.first { it.printed == "5" }.heading)
        assertTrue(w.sections.all { s -> s.blocks.all { it.printed != null } })
        val bad = compare(d, asset("bsb-new-testament.json"), listOf("Titus"))
        bad.forEach { println("B2 mismatch: $it") }
        assertTrue(bad.isEmpty())
    }

    // ---- C: the Odes of Solomon ----------------------------------------------------------------------

    private val odes by lazy { read("pdf/Odes_of_Solomon.pdf") }

    @Test fun c_odesStructure() {
        val d = odes.draft
        assertEquals("The Odes of Solomon", d.name)
        assertEquals("translated by J. Rendel Harris", d.edition)
        val w = d.works.single()
        assertEquals("The Odes of Solomon", w.name)
        // every ode, once, in order, with its own printed number
        assertEquals((1..42).toList(), w.sections.map { it.number })
        assertTrue(w.sections.all { it.kind == "ode" && it.label == "Ode ${it.number}." })
        assertEquals(Numbering.VERSES, w.numbering)
        assertTrue(w.versesDetected)
        // the document's own numbers, with its irregularities kept as printed
        fun nums(n: Int) = w.sections[n - 1].blocks.mapNotNull { it.printed }
        assertEquals("1", nums(1).first())
        assertFalse("Ode 5 prints no verse 10", "10" in nums(5))
        assertFalse("Ode 7 prints no verse 6", "6" in nums(7))
        assertTrue("Ode 8 has verses 12 and 13 (printed l2, l3)", nums(8).containsAll(listOf("12", "13")))
        assertFalse("Ode 15 prints no verse 3", "3" in nums(15))
        // nothing is numbered that the document did not number
        val ode2 = w.sections[1]
        assertTrue(ode2.blocks.any { it.printed == null && it.text.contains("missing", ignoreCase = true) })
        assertEquals(503, d.numberedCount)
        assertEquals(505, d.blockCount)
        // no section is missing, duplicated or empty
        assertEquals(42, w.sections.map { it.number }.toSet().size)
        assertTrue(w.sections.all { it.blocks.isNotEmpty() })
    }

    /** Every word of the PDF (as read by poppler, a different program) is in the import, in the same order. */
    @Test fun c_odesCompleteAgainstIndependentExtraction() {
        val d = odes.draft
        val pages = TestEnv.resource("pdf/Odes_of_Solomon.poppler.txt").readText().split('\u000C')
        // the running head repeats the title on every page after the first; page numbers read "-2-" … "- 10 -"
        val reference = pages.flatMapIndexed { i, page -> page.lines().filterIndexed { j, l -> !(i > 0 && j == 0 && l.trim() == "THE ODES OF SOLOMON.") } }
            .filterNot { it.trim().matches(Regex("^-\\s*\\d+\\s*-$")) }
        val refText = reference.joinToString("\n").replace(Regex("(\\p{L})-\\n(\\p{L})"), "$1$2") // words broken over lines
        val imported = buildString {
            append(d.name).append('\n').append(d.edition).append('\n')
            for (s in d.works.single().sections) {
                append(s.label).append('\n')
                for (b in s.blocks) {
                    b.heading?.let { append(it).append('\n') }
                    b.printed?.let { append(it).append(' ') }
                    append(b.text).append('\n')
                }
            }
        }
        fun tokens(t: String) = t.split(Regex("\\s+")).map { w -> w.lowercase().filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        val ref = tokens(refText)
        val imp = tokens(imported)
        val refCounts = ref.groupingBy { it }.eachCount()
        val impCounts = imp.groupingBy { it }.eachCount()
        val missing = refCounts.entries.sumOf { (w, n) -> maxOf(0, n - (impCounts[w] ?: 0)) }
        val extra = impCounts.entries.sumOf { (w, n) -> maxOf(0, n - (refCounts[w] ?: 0)) }
        println("C coverage: reference ${ref.size} words, imported ${imp.size}, missing $missing, extra $extra")
        println("C missing: " + refCounts.entries.filter { (w, n) -> n > (impCounts[w] ?: 0) }.joinToString { (w, n) -> "$w×${n - (impCounts[w] ?: 0)}" })
        println("C extra: " + impCounts.entries.filter { (w, n) -> n > (refCounts[w] ?: 0) }.joinToString { (w, n) -> "$w×${n - (refCounts[w] ?: 0)}" })
        // the only differences: Ode 8 prints its verse numbers 12 and 13 as "l2" and "l3", read as numbers
        val missingWords = refCounts.filter { (w, n) -> n > (impCounts[w] ?: 0) }.keys
        val extraWords = impCounts.filter { (w, n) -> n > (refCounts[w] ?: 0) }.keys
        assertEquals("words of the PDF missing from the import", setOf("l2", "l3"), missingWords)
        assertEquals("words in the import that are not in the PDF", setOf("12", "13"), extraWords)
        assertEquals(2, missing)
        assertEquals(2, extra)
        // per ode, for the report
        val refOdes = refText.split(Regex("\n(?=Ode \\d+\\.)")).filter { it.startsWith("Ode ") }
        for ((i, o) in refOdes.withIndex()) {
            val sec = d.works.single().sections.getOrNull(i) ?: continue
            val a = tokens(o).groupingBy { it }.eachCount()
            val b = tokens(buildString { append(sec.label).append(' '); sec.blocks.forEach { bl -> bl.printed?.let { append(it).append(' ') }; append(bl.text).append(' ') } }).groupingBy { it }.eachCount()
            val miss = a.entries.filter { (w, n) -> n > (b[w] ?: 0) }.map { (w, n) -> "$w×${n - (b[w] ?: 0)}" }
            val more = b.entries.filter { (w, n) -> n > (a[w] ?: 0) }.map { (w, n) -> "$w×${n - (a[w] ?: 0)}" }
            if (miss.isNotEmpty() || more.isNotEmpty()) println("C ode ${i + 1}: missing $miss extra $more")
        }
        // order: the longest common subsequence covers nearly everything
        val lcs = lcs(ref, imp)
        println("C order: LCS $lcs of ${ref.size}")
        assertEquals("words out of order", ref.size - 2, lcs) // only the two typos differ
    }

    private fun lcs(a: List<String>, b: List<String>): Int {
        var prev = IntArray(b.size + 1)
        var cur = IntArray(b.size + 1)
        for (i in 1..a.size) {
            for (j in 1..b.size) cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            val t = prev; prev = cur; cur = t
        }
        return prev[b.size]
    }

    @Test fun c_odesInTheLibrary() = runBlocking {
        val c = TestEnv.container(context)
        val r = odes
        val saved = c.writer.write(r.draft.toParsed(r.id), SourceType.PDF, "Odes_of_Solomon.pdf", r.id)
        assertEquals(42, saved.chapterCount)
        val book = c.library.books(saved.id).single()
        val chapters = c.library.chapters(book.id)
        assertEquals((1..42).toList(), chapters.map { it.number })
        assertTrue(chapters.all { it.kind == "ode" && it.numbered })
        // navigation between odes
        val ode1 = c.library.loadChapter(saved, book.name, 1)!!
        assertEquals("Ode 1", Refs.section(ode1.book, ode1.chapter))
        assertEquals("Ode 2", ode1.next?.title)
        val ode5 = c.library.loadChapter(saved, book.name, 5)!!
        assertEquals("Ode 4", ode5.previous?.title)
        // a verse is annotated with a structural reference
        val v = ode5.verses.first { it.printedLabel == "3" }
        assertEquals("The Odes of Solomon – Ode 5:3", Refs.block(ode5.book, ode5.chapter, v))
        val ref = Refs.ref(saved, ode5.book, ode5.chapter, v)
        c.annotations.toggleBookmark(ref)
        val stored = c.annotations.bookmarks().first().single().ref
        assertEquals("The Odes of Solomon – Ode 5:3", Refs.annotation(stored))
    }

    /** The user can choose paragraphs instead of the printed numbers; nothing is then numbered. */
    @Test fun c_odesAsParagraphs() = runBlocking {
        val r = odes
        val paragraphs = r.draft.setNumbering(0, Numbering.PARAGRAPHS)
        val w = paragraphs.works.single()
        assertEquals(Numbering.PARAGRAPHS, w.numbering)
        assertEquals(0, paragraphs.numberedCount)
        assertEquals(42, w.sections.size)
        val c = TestEnv.container(context)
        val saved = c.writer.write(paragraphs.toParsed(r.id), SourceType.PDF, "Odes_of_Solomon.pdf", r.id)
        val ode1 = c.library.loadChapter(saved, "The Odes of Solomon", 1)!!
        assertTrue(ode1.verses.all { it.printedLabel == null })
        val first = ode1.verses.first()
        assertEquals("The Odes of Solomon – Ode 1 – Paragraph 1", Refs.block(ode1.book, ode1.chapter, first))
        val ref = Refs.ref(saved, ode1.book, ode1.chapter, first)
        assertEquals("The Odes of Solomon – Ode 1 – Paragraph 1", Refs.annotation(ref))
    }

    // ---- E: EPUB with heading levels -------------------------------------------------------------------

    @Test fun e_epubWithHeadingLevels() {
        val r = read("import/bsb-titus-philemon.epub")
        val d = r.draft
        assertEquals(DocFormat.EPUB, r.format)
        assertEquals("Titus and Philemon", d.name)
        assertEquals(Confidence.HIGH, d.report.confidence)
        assertEquals(listOf("Titus", "Philemon"), d.works.map { it.name })
        assertEquals(listOf(3, 1), d.works.map { it.sections.size })
        val titus = d.works[0]
        assertEquals("Paul’s Greeting to Titus (2 Corinthians 8:16–24)", titus.sections[0].blocks[0].heading)
        val bad = compare(d, asset("bsb-new-testament.json"), listOf("Titus", "Philemon"))
        bad.forEach { println("E mismatch: $it") }
        assertTrue(bad.isEmpty())
    }

    // ---- F: unstructured text ---------------------------------------------------------------------------

    @Test fun f_textWithoutHeadings() = runBlocking {
        val r = read("import/bsb-preface.txt")
        val d = r.draft
        val w = d.works.single()
        val s = w.sections.single()
        assertEquals(SectionKind.TEXT, s.kind)
        assertNull(s.label)
        assertEquals(Numbering.PARAGRAPHS, w.numbering)
        assertEquals(0, d.numberedCount)
        // two quotations (kept with their line breaks) and five paragraphs, in order
        assertEquals(7, s.blocks.size)
        assertEquals(listOf("stanza", "paragraph", "paragraph", "paragraph", "paragraph", "stanza", "paragraph"), s.blocks.map { it.kind })
        assertTrue(s.blocks[0].text.startsWith("Now the Bereans were more noble-minded than the Thessalonians,\nfor they received"))
        // the whole text, word for word
        val source = TestEnv.resource("import/bsb-preface.txt").readText()
        assertEquals(norm(source), norm(s.blocks.joinToString(" ") { it.text }))
        // references to unnumbered text name the paragraph's position, never a verse number
        val c = TestEnv.container(context)
        val saved = c.writer.write(d.toParsed(r.id), "txt", "bsb-preface.txt", r.id)
        val content = c.library.loadChapter(saved, w.name, c.library.chapters(c.library.books(saved.id).single().id).single().number)!!
        assertEquals("${w.name} – Paragraph 3", Refs.block(content.book, content.chapter, content.verses[2]))
    }

    // ---- G: poetry with stanzas and irregular numbering ------------------------------------------------------

    @Test fun g_poetryWithIrregularNumbering() {
        val r = read("import/marcionite-psalter.txt")
        val d = r.draft
        assertEquals("The Marcionite Psalter", d.name)
        assertEquals(listOf("Core Psalms", "Secondly Psalms"), d.works.map { it.name })
        val reference = asset("marcionite-psalter.json")
        // the psalm numbers exactly as the collection has them (3, 4, 5, 6, 11, 12 …), never renumbered
        reference.books.zip(d.works).forEach { (rb, w) ->
            assertEquals(rb.chapters.map { it.number }, w.sections.map { it.number })
            assertTrue(w.sections.all { it.kind == "psalm" })
            rb.chapters.zip(w.sections).forEach { (rc, s) -> assertEquals("Psalm ${rc.number} title", rc.title, s.title) }
        }
        val bad = compare(d, reference, listOf("Core Psalms", "Secondly Psalms"))
        bad.take(40).forEach { println("G mismatch: $it") }
        println("G: ${bad.size} verses differ")
        assertTrue("${bad.size} verses differ from the verified text", bad.isEmpty())
        // the poem's lines are kept
        val psalm23 = d.works[0].sections.first { it.number == 23 }
        assertTrue(psalm23.blocks.first { it.printed == "1" }.text.contains('\n'))
        // 766 verses, as in the verified edition
        assertEquals(766, d.numberedCount)
    }
}
