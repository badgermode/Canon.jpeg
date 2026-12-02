package com.canonlibrary.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.LibraryTest.Companion.BSB
import com.canonlibrary.app.data.LibraryTest.Companion.EVANGELION
import com.canonlibrary.app.data.LibraryTest.Companion.LETTERS
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.JsonImporter
import com.canonlibrary.app.importer.ParsedCollection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Version 1.3.1 ships revision 2 of the True Testament texts, without the "Doctrine:" lines that
 * point into a part of the book the app leaves out. A phone that already has the texts gets the
 * corrected text on its next start, in place: its bookmarks, notes, highlights, reading position,
 * the name it gave the text and its library order are all kept, and nothing else is touched.
 */
@RunWith(AndroidJUnit4::class)
class BundledRefreshTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun asset(name: String): ParsedCollection =
        JsonImporter.parse(context.assets.open("library/$name").bufferedReader().use { it.readText() })

    /** The True Testament as 1.0–1.3.0 installed it: a "Doctrine:" line under some verses. */
    private fun withDoctrineLines(p: ParsedCollection): ParsedCollection = p.copy(
        meta = p.meta.copy(revision = null),
        books = p.books.map { b ->
            b.copy(chapters = b.chapters.map { ch ->
                ch.copy(verses = ch.verses.mapIndexed { i, v -> if (i % 3 == 0) v.copy(tags = listOf("Doctrine: Sent, Not Born")) else v })
            })
        },
    )

    /** What 1.3.0 leaves behind: every built-in text installed and offered, no revisions recorded. */
    private fun installAs130(c: AppContainer) = runBlocking {
        for (name in listOf("bsb-new-testament.json", "marcionite-psalter.json", "true-testament-evangelion.json", "true-testament-letters.json")) {
            val parsed = asset(name).let { if (name.startsWith("true-testament")) withDoctrineLines(it) else it.copy(meta = it.meta.copy(revision = null)) }
            c.writer.write(parsed, SourceType.BUNDLED, parsed.meta.source, parsed.meta.id)
            c.settings.markBundledOffered(parsed.meta.id!!)
        }
    }

    private suspend fun taggedVerses(c: AppContainer, uid: String): Int {
        val col = c.library.collection(uid)!!
        var n = 0
        for (b in c.library.books(col.id)) for (ch in c.library.chapters(b.id)) n += c.db.libraryDao().getVerses(ch.id).count { it.tags != null }
        return n
    }

    @Test fun anInstalledCopyIsCorrectedInPlaceKeepingEverythingPersonal() = runBlocking {
        val c = TestEnv.container(context)
        installAs130(c)
        val ev = c.library.collection(EVANGELION)!!
        val lt = c.library.collection(LETTERS)!!
        assertTrue(taggedVerses(c, EVANGELION) > 0)

        // the user's own things: a new name, Evangelion moved to the end, annotations, a reading position
        c.db.libraryDao().renameCollection(ev.id, "My Evangelion")
        val order = c.library.collections().map { it.id }.let { ids -> ids.filter { it != ev.id } + ev.id }
        c.library.reorderCollections(order)
        val v1 = c.library.findVerse(ev.id, "Evangelion", 1, "1")!!
        assertEquals("Doctrine: Sent, Not Born", v1.verse.tags)
        c.annotations.toggleBookmark(Refs.ref(ev.uid, ev.name, v1))
        c.annotations.saveNote(null, Refs.ref(ev.uid, ev.name, c.library.findVerse(ev.id, "Evangelion", 1, "2")!!), "Kept through the update")
        c.annotations.setHighlight(Refs.ref(lt.uid, lt.name, c.library.findVerse(lt.id, "Galatians", 1, "1")!!), HighlightColor.AMBER)
        c.settings.setPosition(ReadingPosition(EVANGELION, "Evangelion", 3, "5"))
        val bsb = c.library.collection(BSB)!!
        val bsbVerseId = c.library.findVerse(bsb.id, "Jude", 1, "3")!!.verse.id

        // the first start of 1.3.1
        c.start().join()

        assertEquals(0, taggedVerses(c, EVANGELION))
        assertEquals(0, taggedVerses(c, LETTERS))
        val after = c.library.collection(EVANGELION)!!
        assertEquals(ev.id, after.id)
        assertEquals("My Evangelion", after.name)
        assertEquals(558, after.verseCount)
        assertEquals(963, c.library.collection(LETTERS)!!.verseCount)
        assertEquals(order, c.library.collections().map { it.id })
        // the text itself is the shipped one, word for word
        assertEquals(v1.verse.text, c.library.findVerse(ev.id, "Evangelion", 1, "1")!!.verse.text)
        // annotations and the reading position are where they were
        val chapter1 = c.annotations.chapterAnnotations(EVANGELION, "Evangelion", 1).first()
        assertTrue("1" in chapter1.bookmarks)
        assertEquals("Kept through the update", chapter1.notes["2"]?.single()?.body)
        assertEquals(HighlightColor.AMBER, c.annotations.chapterAnnotations(LETTERS, "Galatians", 1).first().highlights["1"])
        assertEquals(ReadingPosition(EVANGELION, "Evangelion", 3, "5"), c.settings.position.first())
        assertEquals(0, c.annotations.orphanGroups().first().size)
        // the other built-in texts were not rewritten
        assertEquals(bsbVerseId, c.library.findVerse(bsb.id, "Jude", 1, "3")!!.verse.id)
        val revisions = c.settings.bundledRevisions()
        assertEquals(2, revisions[EVANGELION])
        assertEquals(2, revisions[LETTERS])
        assertNull(revisions[BSB])
        // later starts find nothing more to do
        assertEquals(emptyList<String>(), c.bundled.refreshChanged())
    }

    @Test fun aCopyTheUserImportedIsNeverChanged() = runBlocking {
        val c = TestEnv.container(context)
        installAs130(c)
        val own = withDoctrineLines(asset("true-testament-evangelion.json"))
        val mine = c.writer.write(own, SourceType.JSON, "evangelion.json", own.meta.id)
        c.start().join()
        assertEquals("Doctrine: Sent, Not Born", c.library.findVerse(mine.id, "Evangelion", 1, "1")!!.verse.tags)
        assertEquals(0, taggedVerses(c, EVANGELION))
    }

    @Test fun aNewInstallRecordsTheRevisionAndNeedsNoUpdate() = runBlocking {
        val c = TestEnv.withLibrary(context)
        assertEquals(2, c.settings.bundledRevisions()[EVANGELION])
        assertEquals(1, c.settings.bundledRevisions()[BSB])
        assertEquals(emptyList<String>(), c.bundled.refreshChanged())
        assertEquals(0, taggedVerses(c, EVANGELION))
    }
}
