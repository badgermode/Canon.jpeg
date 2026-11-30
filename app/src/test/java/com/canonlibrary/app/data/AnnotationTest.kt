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
        val r = ref("true-testament-v7.6-en", "Romans", 8, "3")
        assertTrue(c.annotations.toggleBookmark(r))
        assertEquals(setOf("3"), c.annotations.chapterAnnotations(r.collectionUid, "Romans", 8).first().bookmarks)
        assertEquals(1, c.annotations.bookmarks().first().size)
        assertFalse(c.annotations.toggleBookmark(r))
        assertTrue(c.annotations.bookmarks().first().isEmpty())
    }

    @Test fun highlightCanBeChangedAndRemoved() = runBlocking {
        val r = ref("true-testament-v7.6-en", "Galatians", 2, "1")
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
        val r = ref("true-testament-v7.6-grc", "Evangelion", 1, "1")
        c.annotations.toggleBookmark(r)
        c.annotations.saveNote(null, r, "On the Greek.")
        c.annotations.setHighlight(r, HighlightColor.AMBER)
        val gr = c.library.collection("true-testament-v7.6-grc")!!
        c.library.deleteCollection(gr.id)

        assertNull(c.library.collection(gr.uid))
        val bm = c.annotations.bookmarks().first().single()
        assertTrue(bm.orphaned)
        assertEquals(r.verseText, bm.ref.verseText) // snapshot survives
        assertTrue(c.annotations.notes().first().single().orphaned)
        val groups = c.annotations.orphanGroups().first()
        assertEquals(1, groups.size)
        assertEquals(3, groups.single().count)

        // Move them onto the English collection: they attach to the same reference there.
        val en = c.library.collection("true-testament-v7.6-en")!!
        c.annotations.moveAnnotations(gr.uid, en)
        assertTrue(c.annotations.orphanGroups().first().isEmpty())
        val ann = c.annotations.chapterAnnotations(en.uid, "Evangelion", 1).first()
        assertEquals(setOf("1"), ann.bookmarks)
        assertEquals(HighlightColor.AMBER, ann.highlights["1"])
        assertEquals(1, ann.notes["1"]!!.size)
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
        val json = """{ "collection": { "id": "true-testament-v7.6-en", "name": "True Testament" }, "books": [
            { "name": "Evangelion", "chapters": [ { "number": 1, "verses": [ { "number": 1, "text": "A different wording." } ] } ] } ] }"""
        val saved = c.writer.write(JsonImporter.parse(json), SourceType.JSON, "tt.json", preferredUid = "true-testament-v7.6-en")
        // a separate collection with its own id and a distinguishable name
        assertEquals("true-testament-v7.6-en~2", saved.uid)
        assertEquals("True Testament (2)", saved.name)
        assertEquals(1521, c.library.collection("true-testament-v7.6-en")!!.verseCount)
        assertEquals(4, c.library.collections().size)
    }
}
