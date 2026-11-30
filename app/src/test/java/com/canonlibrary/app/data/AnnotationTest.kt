package com.canonlibrary.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.JsonImporter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnnotationTest {
    private lateinit var c: AppContainer

    @Before fun setUp() {
        c = TestEnv.withLibrary(ApplicationProvider.getApplicationContext())
    }

    private suspend fun ref(uid: String, book: String, chapter: Int, label: String): VerseRefColumns {
        val col = c.library.collection(uid)!!
        val v = c.library.findVerse(col.id, book, chapter, label)!!
        return VerseRefColumns(col.uid, col.name, v.bookName, v.bookOrdinal, v.chapterNumber, v.verse.label, v.verse.seq, v.verse.text)
    }

    @Test fun bookmarkToggles() = runBlocking {
        val r = ref(LibraryTest.LETTERS, "Romans", 8, "3")
        assertTrue(c.annotations.toggleBookmark(r))
        assertEquals(setOf("3"), c.annotations.chapterAnnotations(r.collectionUid, "Romans", 8).first().bookmarks)
        assertEquals(1, c.annotations.bookmarks().first().size)
        assertFalse(c.annotations.toggleBookmark(r))
        assertTrue(c.annotations.bookmarks().first().isEmpty())
    }

    @Test fun highlightCanBeChangedAndRemoved() = runBlocking {
        val r = ref(LibraryTest.LETTERS, "Galatians", 2, "1")
        c.annotations.setHighlight(r, HighlightColor.OLIVE)
        assertEquals(HighlightColor.OLIVE, c.annotations.chapterAnnotations(r.collectionUid, "Galatians", 2).first().highlights["1"])
        c.annotations.setHighlight(r, HighlightColor.BLUE)
        val hs = c.annotations.highlights().first()
        assertEquals(1, hs.size)
        assertEquals("blue", hs.single().value.color)
        c.annotations.setHighlight(r, null)
        assertTrue(c.annotations.highlights().first().isEmpty())
    }

    @Test fun severalNotesPerVerseCanBeEditedAndDeleted() = runBlocking {
        val r = ref("marcionite-psalter-1", "Core Psalms", 23, "4")
        val a = c.annotations.saveNote(null, r, "First thought.\n\nA second paragraph.")
        val b = c.annotations.saveNote(null, r, "Another note on the same verse.")
        var notes = c.annotations.chapterAnnotations(r.collectionUid, "Core Psalms", 23).first().notes["4"]!!
        assertEquals(2, notes.size)
        c.annotations.saveNote(a, r, "Edited.")
        assertEquals("Edited.", c.annotations.note(a)!!.body)
        c.annotations.deleteNote(b)
        notes = c.annotations.chapterAnnotations(r.collectionUid, "Core Psalms", 23).first().notes["4"]!!
        assertEquals(listOf(a), notes.map { it.uid })
        assertNull(c.annotations.note(b))
    }

    @Test fun removingACollectionKeepsItsAnnotationsAsOrphans() = runBlocking {
        val r = ref(LibraryTest.LETTERS, "Romans", 8, "3")
        c.annotations.toggleBookmark(r)
        c.annotations.saveNote(null, r, "On Romans.")
        c.annotations.setHighlight(r, HighlightColor.AMBER)
        val letters = c.library.collection(LibraryTest.LETTERS)!!
        c.library.deleteCollection(letters.id)

        assertNull(c.library.collection(letters.uid))
        val bm = c.annotations.bookmarks().first().single()
        assertTrue(bm.orphaned)
        assertEquals(r.verseText, bm.ref.verseText) // snapshot survives
        assertTrue(c.annotations.notes().first().single().orphaned)
        val groups = c.annotations.orphanGroups().first()
        assertEquals(1, groups.size)
        assertEquals(3, groups.single().count)

        // Move them onto another text that has the same verse: they attach to it there.
        val json = """{ "collection": { "name": "Another Romans" }, "books": [
            { "name": "Romans", "chapters": [ { "number": 8, "verses": [ { "number": 3, "text": "For what the law could not do…" } ] } ] } ] }"""
        val other = c.writer.write(JsonImporter.parse(json), SourceType.JSON, "romans.json", preferredUid = null)
        c.annotations.moveAnnotations(letters.uid, other)
        assertTrue(c.annotations.orphanGroups().first().isEmpty())
        val ann = c.annotations.chapterAnnotations(other.uid, "Romans", 8).first()
        assertEquals(setOf("3"), ann.bookmarks)
        assertEquals(HighlightColor.AMBER, ann.highlights["3"])
        assertEquals(1, ann.notes["3"]!!.size)
    }

    @Test fun reinstallingABuiltInTextReattachesAnnotations() = runBlocking {
        val r = ref("marcionite-psalter-1", "Secondly Psalms", 22, "1")
        c.annotations.toggleBookmark(r)
        c.library.deleteCollection(c.library.collection(r.collectionUid)!!.id)
        assertTrue(c.annotations.bookmarks().first().single().orphaned)
        val bundled = c.bundled.available().first { it.id == r.collectionUid }
        c.bundled.install(bundled.asset)
        assertFalse(c.annotations.bookmarks().first().single().orphaned)
        assertEquals(setOf("1"), c.annotations.chapterAnnotations(r.collectionUid, "Secondly Psalms", 22).first().bookmarks)
    }

    @Test fun importingAnotherVersionNeverOverwritesExisting() = runBlocking {
        val json = """{ "collection": { "id": "${LibraryTest.EVANGELION}", "name": "Evangelion" }, "books": [
            { "name": "Evangelion", "chapters": [ { "number": 1, "verses": [ { "number": 1, "text": "A different wording." } ] } ] } ] }"""
        val saved = c.writer.write(JsonImporter.parse(json), SourceType.JSON, "ev.json", preferredUid = LibraryTest.EVANGELION)
        // a separate collection with its own id and a distinguishable name
        assertEquals("${LibraryTest.EVANGELION}~2", saved.uid)
        assertEquals("Evangelion (2)", saved.name)
        assertEquals(558, c.library.collection(LibraryTest.EVANGELION)!!.verseCount)
        assertEquals(4, c.library.collections().size)
    }
}
