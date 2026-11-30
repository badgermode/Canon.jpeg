package com.canonlibrary.app.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JsonImporterTest {
    private val nested = """
        {
          "format": "canon-collection", "formatVersion": 1,
          "collection": { "id": "demo-1", "name": "Demo Bible", "abbreviation": "DB", "language": "en" },
          "books": [
            { "name": "Genesis", "abbreviation": "Gen", "chapters": [
              { "number": 1, "verses": [
                { "number": 1, "text": "In the beginning…", "heading": "Creation" },
                { "number": "2", "text": "And the earth was without form." },
                { "number": "2a", "text": "An inserted verse.", "marker": "[x]", "tags": ["Doctrine: Test"] }
              ], "commentary": [ { "from": "1", "to": "2", "text": "A note." } ] },
              { "number": 2, "verses": [ { "number": 1, "text": "Thus the heavens…" } ] }
            ] },
            { "name": "Psalms", "chapterLabel": "Psalm", "chapters": [
              { "number": 23, "title": "The shepherd", "verses": [ { "number": 1, "text": "The LORD is my shepherd;\nI shall lack nothing." } ] }
            ] }
          ]
        }
    """.trimIndent()

    @Test fun readsNestedFormat() {
        val p = JsonImporter.parse(nested)
        assertTrue(p.warnings.toString(), p.canImport)
        assertEquals("Demo Bible", p.meta.name)
        assertEquals("demo-1", p.meta.id)
        assertEquals(2, p.books.size)
        assertEquals(5, p.verseCount)
        val gen1 = p.books[0].chapters[0]
        assertEquals(listOf("1", "2", "2a"), gen1.verses.map { it.label })
        assertEquals(2, gen1.verses[2].number)
        assertEquals("Creation", gen1.verses[0].heading)
        assertEquals(listOf("Doctrine: Test"), gen1.verses[2].tags)
        assertEquals(1, gen1.commentary.size)
        assertEquals("Psalm", p.books[1].chapterLabel)
        assertEquals(23, p.books[1].chapters[0].number)
        assertTrue(p.books[1].chapters[0].verses[0].text.contains('\n'))
    }

    @Test fun readsFlatFormat() {
        val flat = """
            { "collection": { "name": "Flat" }, "verses": [
              { "book": "John", "chapter": 1, "verse": 1, "text": "In the beginning was the Word" },
              { "book": "John", "chapter": 1, "verse": 2, "text": "The same was in the beginning" },
              { "book": "John", "chapter": 2, "verse": 1, "text": "And the third day" },
              { "book": "Acts", "chapter": 1, "verse": 1, "text": "The former treatise" }
            ] }
        """.trimIndent()
        val p = JsonImporter.parse(flat)
        assertTrue(p.canImport)
        assertEquals(listOf("John", "Acts"), p.books.map { it.name })
        assertEquals(listOf(1, 2), p.books[0].chapters.map { it.number })
        assertEquals(4, p.verseCount)
    }

    @Test fun duplicateVersesAndEmptyTextBlockImport() {
        val bad = """
            { "collection": { "name": "Bad" }, "books": [ { "name": "A", "chapters": [ { "number": 1, "verses": [
              { "number": 1, "text": "One" }, { "number": 1, "text": "One again" }, { "number": 2, "text": "  " }
            ] } ] } ] }
        """.trimIndent()
        val p = JsonImporter.parse(bad)
        assertFalse(p.canImport)
        assertTrue(p.errors.any { "appears more than once" in it.message })
        assertTrue(p.errors.any { "no text" in it.message })
    }

    @Test fun duplicateBookNamesBlockImport() {
        val bad = """{ "collection": { "name": "X" }, "books": [
            { "name": "A", "chapters": [ { "number": 1, "verses": [ { "number": 1, "text": "a" } ] } ] },
            { "name": "a", "chapters": [ { "number": 1, "verses": [ { "number": 1, "text": "b" } ] } ] } ] }"""
        assertFalse(JsonImporter.parse(bad).canImport)
    }

    @Test fun gapsAndUnusualStartsAreOnlyWarnings() {
        val ok = """{ "collection": { "name": "Gaps" }, "books": [ { "name": "Gal", "chapters": [
            { "number": 3, "verses": [ { "number": "9", "text": "a" }, { "number": "10", "text": "b" }, { "number": "12", "text": "c" } ] },
            { "number": 4, "verses": [ { "number": "0a", "text": "z" }, { "number": "1", "text": "y" } ] },
            { "number": 6, "verses": [] } ] } ] }"""
        val p = JsonImporter.parse(ok)
        assertTrue(p.warnings.toString(), p.canImport)
        assertTrue(p.warnings.any { it.severity == Severity.WARNING && "skips from 10 to 12" in it.message })
    }

    @Test fun notJsonGivesClearFailure() {
        try {
            JsonImporter.parse("this is not json")
            fail("expected failure")
        } catch (e: ImportFailure) {
            assertTrue(e.message!!.contains("not valid JSON"))
        }
    }

    @Test fun missingNameUsesFallbackOrFails() {
        val noName = """{ "books": [ { "name": "A", "chapters": [ { "number": 1, "verses": [ { "number": 1, "text": "a" } ] } ] } ] }"""
        assertEquals("fallback", JsonImporter.parse(noName, fallbackName = "fallback").meta.name)
        try { JsonImporter.parse(noName); fail() } catch (e: ImportFailure) { assertNull(null) }
    }

    @Test fun labelOrdering() {
        assertTrue(CollectionValidator.compareLabels("2", "2a") < 0)
        assertTrue(CollectionValidator.compareLabels("2b", "3") < 0)
        assertTrue(CollectionValidator.compareLabels("0a", "1") < 0)
        assertTrue(CollectionValidator.compareLabels("10", "9") > 0)
    }

    @Test fun collectionHeaderIsReadFromTheStartOfAFile() {
        val head = """{ "format": "canon-collection", "collection": { "id": "x-1", "name": "A {braced} \"name\"",
            "description": "ends with a backslash \\" }, "books": [ { "name": "Gen"""
        val meta = JsonImporter.collectionHeader(head)!!
        assertEquals("x-1", meta.id)
        assertEquals("A {braced} \"name\"", meta.name)
        assertEquals("ends with a backslash \\", meta.description)
        // cut off before the object ends, or no collection object: null (the caller parses the whole file)
        assertNull(JsonImporter.collectionHeader("""{ "collection": { "id": "x", "name": "Cut"""))
        assertNull(JsonImporter.collectionHeader("""{ "books": [] }"""))
    }
}
