package com.canonlibrary.app.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The example files in docs/ must always import cleanly (keeps the documentation honest). */
class ExampleFilesTest {
    private fun doc(name: String) = listOf(File("../docs/$name"), File("docs/$name")).first { it.exists() }

    @Test fun nestedExampleImports() {
        val p = JsonImporter.parse(doc("example-import.json").readText())
        assertTrue(p.warnings.toString(), p.canImport)
        assertTrue(p.warnings.none { it.severity == Severity.WARNING })
        assertEquals("Example Selections", p.meta.name)
        assertEquals(listOf("Genesis", "Psalms"), p.books.map { it.name })
        assertEquals("Psalm", p.books[1].chapterLabel)
        assertEquals(5 + 6, p.verseCount)
        assertEquals(1, p.books[0].chapters[0].commentary.size)
    }

    @Test fun flatExampleImports() {
        val p = JsonImporter.parse(doc("example-flat.json").readText())
        assertTrue(p.warnings.toString(), p.canImport)
        assertEquals(listOf("John"), p.books.map { it.name })
        assertEquals(5, p.verseCount)
    }
}
