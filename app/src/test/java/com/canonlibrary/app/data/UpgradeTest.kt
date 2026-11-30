package com.canonlibrary.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.LibraryTest.Companion.BSB
import com.canonlibrary.app.data.LibraryTest.Companion.EVANGELION
import com.canonlibrary.app.data.LibraryTest.Companion.LETTERS
import com.canonlibrary.app.data.LibraryTest.Companion.PSALTER
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.importer.JsonImporter
import com.canonlibrary.app.importer.ParsedChapter
import com.canonlibrary.app.importer.ParsedBook
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.ParsedMeta
import com.canonlibrary.app.importer.ParsedVerse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Updating from 1.0.0 (one "True Testament" collection plus a Greek one) to 1.1
 * ("Evangelion" and "Letters", no Greek) must keep every annotation and the
 * reading position, and must not touch texts the user imported.
 */
@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun asset(name: String) = JsonImporter.parse(context.assets.open("library/$name").bufferedReader().use { it.readText() })

    @Test fun upgradeFrom100MovesAnnotationsAndPosition() = runBlocking {
        val c = TestEnv.container(context)
        // ---- the state a 1.0.0 installation leaves behind ----------------------------
        val ev = asset("true-testament-evangelion.json")
        val lt = asset("true-testament-letters.json")
        val oldTt = c.writer.write(
            ParsedCollection(ParsedMeta(id = OLD_EN, name = "True Testament"), ev.books + lt.books),
            SourceType.BUNDLED, "true-testament-v7.6-print-with-greek.pdf", OLD_EN,
        )
        val greekBooks = listOf(
            ParsedBook("Evangelion", chapters = listOf(ParsedChapter(1, verses = listOf(ParsedVerse("1", "Ἐν τῷ πεντεκαιδεκάτῳ ἔτει…"))))),
            ParsedBook("Romans", chapters = listOf(ParsedChapter(8, verses = listOf(ParsedVerse("3", "τὸ γὰρ ἀδύνατον τοῦ νόμου…"))))),
        )
        val oldGr = c.writer.write(ParsedCollection(ParsedMeta(id = OLD_GR, name = "True Testament (Greek)"), greekBooks), SourceType.BUNDLED, null, OLD_GR)
        c.writer.write(asset("marcionite-psalter.json"), SourceType.BUNDLED, null, PSALTER)
        val mine = c.writer.write(
            ParsedCollection(ParsedMeta(name = "My own text"), listOf(ParsedBook("Romans", chapters = listOf(ParsedChapter(8, verses = listOf(ParsedVerse("3", "Mine.")))))) ),
            SourceType.JSON, "mine.json", "my-own-text",
        )
        listOf(OLD_EN, OLD_GR, PSALTER).forEach { c.settings.markBundledOffered(it) }

        suspend fun ref(uid: String, name: String, book: String, ch: Int, v: String): VerseRefColumns {
            val col = c.library.collection(uid)!!
            val verse = c.library.findVerse(col.id, book, ch, v)!!
            return VerseRefColumns(uid, name, book, verse.bookOrdinal, ch, v, verse.verse.seq, verse.verse.text)
        }
        c.annotations.toggleBookmark(ref(OLD_EN, oldTt.name, "Evangelion", 1, "1"))
        c.annotations.saveNote(null, ref(OLD_EN, oldTt.name, "Romans", 8, "3"), "A note on Romans.")
        c.annotations.setHighlight(ref(OLD_EN, oldTt.name, "Galatians", 3, "12"), HighlightColor.BLUE)
        c.annotations.saveNote(null, ref(OLD_GR, oldGr.name, "Evangelion", 1, "1"), "A note made on the Greek.")
        c.annotations.toggleBookmark(ref(OLD_GR, oldGr.name, "Romans", 8, "3"))
        c.annotations.toggleBookmark(ref("my-own-text", mine.name, "Romans", 8, "3"))
        c.settings.setPosition(ReadingPosition(OLD_EN, "Romans", 8, "3"))

        // ---- first start of 1.1 ---------------------------------------------------------
        c.start().join()
        assertNull(c.startupError.value)

        val uids = c.library.collections().map { it.uid }.toSet()
        assertEquals(setOf(EVANGELION, LETTERS, PSALTER, BSB, "my-own-text"), uids)
        assertTrue(c.annotations.orphanGroups().first().isEmpty())

        val evAnn = c.annotations.chapterAnnotations(EVANGELION, "Evangelion", 1).first()
        assertEquals(setOf("1"), evAnn.bookmarks)
        assertEquals(listOf("A note made on the Greek."), evAnn.notes["1"]!!.map { it.body })
        val romans = c.annotations.chapterAnnotations(LETTERS, "Romans", 8).first()
        assertEquals(listOf("A note on Romans."), romans.notes["3"]!!.map { it.body })
        assertEquals(setOf("3"), romans.bookmarks)
        assertEquals(HighlightColor.BLUE, c.annotations.chapterAnnotations(LETTERS, "Galatians", 3).first().highlights["12"])
        // annotations now carry the new collection names
        assertTrue(c.annotations.notes().first().all { it.ref.collectionName in setOf("Evangelion", "Letters") })
        // the user's own import is untouched
        assertEquals(setOf("3"), c.annotations.chapterAnnotations("my-own-text", "Romans", 8).first().bookmarks)

        // the reading position follows Romans into Letters
        assertEquals(ReadingPosition(LETTERS, "Romans", 8, "3"), c.settings.position.first())
        assertEquals(LETTERS, c.settings.currentCollectionUid.first())

        // ---- later starts change nothing --------------------------------------------------
        c.start().join()
        assertEquals(uids, c.library.collections().map { it.uid }.toSet())
        assertEquals(6, c.annotations.bookmarks().first().size + c.annotations.notes().first().size + c.annotations.highlights().first().size)
    }

    private companion object {
        const val OLD_EN = "true-testament-v7.6-en"
        const val OLD_GR = "true-testament-v7.6-grc"
    }
}
