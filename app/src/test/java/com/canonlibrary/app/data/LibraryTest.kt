package com.canonlibrary.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.util.SearchQuery
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The built-in library, installed exactly as on first launch, checked against the source PDFs' own numbers. */
@RunWith(AndroidJUnit4::class)
class LibraryTest {

    private lateinit var c: AppContainer

    @Before fun install() {
        c = TestEnv.withLibrary(ApplicationProvider.getApplicationContext())
    }

    private fun col(uid: String) = runBlocking { c.library.collection(uid)!! }

    @Test fun builtInCollectionsAreInstalledWithExactCounts() = runBlocking {
        val cols = c.library.collections().associateBy { it.uid }
        assertEquals(setOf(EVANGELION, LETTERS, PSALTER), cols.keys)
        val ev = cols.getValue(EVANGELION)
        assertEquals("Evangelion", ev.name)
        assertEquals(1, ev.bookCount); assertEquals(16, ev.chapterCount); assertEquals(558, ev.verseCount)
        val lt = cols.getValue(LETTERS)
        assertEquals("Letters", lt.name)
        assertEquals(10, lt.bookCount); assertEquals(72, lt.chapterCount); assertEquals(963, lt.verseCount)
        // together exactly the 1,521 verses the edition states
        assertEquals(1521, ev.verseCount + lt.verseCount)
        val ps = cols.getValue(PSALTER)
        assertEquals(2, ps.bookCount); assertEquals(53, ps.chapterCount); assertEquals(766, ps.verseCount)
        // database rows agree with the stored counts
        assertEquals(558, c.db.libraryDao().countVerses(ev.id))
        assertEquals(963, c.db.libraryDao().countVerses(lt.id))
        assertEquals(766, c.db.libraryDao().countVerses(ps.id))
        // the Evangelion is selected by default; no Greek collection is installed
        assertEquals(EVANGELION, c.settings.currentCollectionUid.first())
        assertTrue(cols.values.none { it.language == "grc" || it.name.contains("Greek") })
    }

    @Test fun bookOrderFollowsTheEdition() = runBlocking {
        assertEquals(listOf("Evangelion"), c.library.books(col(EVANGELION).id).map { it.name })
        assertEquals(
            listOf("Galatians", "1 Corinthians", "2 Corinthians", "Romans", "1 Thessalonians",
                "2 Thessalonians", "Laodiceans (Ephesians)", "Colossians", "Philippians", "Philemon"),
            c.library.books(col(LETTERS).id).map { it.name },
        )
        val psalter = c.library.books(col(PSALTER).id)
        assertEquals(listOf("Core Psalms", "Secondly Psalms"), psalter.map { it.name })
        assertEquals("Psalm", psalter[0].chapterLabel)
        assertEquals(listOf(3, 4, 5, 6, 11), c.library.chapters(psalter[0].id).take(5).map { it.number })
    }

    @Test fun spotCheckedVersesMatchThePdf() = runBlocking {
        val ev = col(EVANGELION)
        val v = c.library.findVerse(ev.id, "Evangelion", 1, "1")!!
        assertEquals("It was the fifteenth year of Tiberius Caesar’s reign, in the days of Pilate.", v.verse.text)
        assertEquals("[Lk. 3:1] (A)", v.verse.marker)
        assertEquals("Christ’s Revelation of Authority", v.verse.heading)
        assertEquals("Doctrine: Our Scripture: Evangelion, Apostolikon, Canon", v.verse.tags)

        val last = c.library.findVerse(col(LETTERS).id, "Philemon", 1, "25")!!
        assertEquals("The grace of the Lord Jesus Christ be with your spirit.", last.verse.text)

        val ps = col(PSALTER)
        assertEquals("The LORD is my shepherd;\nI shall lack nothing.", c.library.findVerse(ps.id, "Core Psalms", 23, "1")!!.verse.text)
        assertEquals("Help when enemies multiply", c.library.loadChapter(ps, "Core Psalms", 3)!!.chapter.title)
    }

    @Test fun editionNumberingIsPreservedAsPrinted() = runBlocking {
        val lt = col(LETTERS)
        // Galatians 3 has no verse 11 in this edition
        assertNull(c.library.findVerse(lt.id, "Galatians", 3, "11"))
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "12", "13", "14"),
            c.library.loadChapter(lt, "Galatians", 3)!!.verses.map { it.label })
        // 2 Corinthians 4 opens with verse "0a"
        assertEquals("0a", c.library.loadChapter(lt, "2 Corinthians", 4)!!.verses.first().label)
        // lettered sub-verses sit between their neighbours
        val ev2 = c.library.loadChapter(col(EVANGELION), "Evangelion", 2)!!.verses.map { it.label }
        assertEquals(listOf("24", "25", "25a", "25b", "26"), ev2.subList(ev2.indexOf("24"), ev2.indexOf("24") + 5))
        // a chapter with no authentic verses exists, with its printed summary
        val empty = c.library.loadChapter(lt, "2 Corinthians", 6)!!
        assertTrue(empty.verses.isEmpty())
        assertTrue(empty.chapter.summary!!.startsWith("0 authentic verses"))
    }

    @Test fun noDuplicateOrEmptyVerses() = runBlocking {
        for (col in c.library.collections()) {
            for (book in c.library.books(col.id)) for (ch in c.library.chapters(book.id)) {
                val labels = c.library.verseLabels(ch.id)
                assertEquals("duplicate label in ${book.name} ${ch.number}", labels.size, labels.toSet().size)
            }
            for (seq in 0 until col.verseCount) {
                val v = c.library.verseBySeq(col.id, seq)
                assertNotNull("missing seq $seq in ${col.name}", v)
                assertTrue("empty verse ${col.name} $seq", v!!.verse.text.isNotBlank())
            }
        }
    }

    @Test fun chapterNavigationWithinEachCollection() = runBlocking {
        val ev = col(EVANGELION)
        assertNull(c.library.loadChapter(ev, "Evangelion", 1)!!.previous)
        assertEquals("Evangelion 15", c.library.loadChapter(ev, "Evangelion", 16)!!.previous!!.title)
        assertNull(c.library.loadChapter(ev, "Evangelion", 16)!!.next) // the Evangelion stands on its own
        val lt = col(LETTERS)
        assertNull(c.library.loadChapter(lt, "Galatians", 1)!!.previous)
        assertEquals("1 Corinthians 1", c.library.loadChapter(lt, "Galatians", 6)!!.next!!.title)
        assertNull(c.library.loadChapter(lt, "Philemon", 1)!!.next)
        val ps = col(PSALTER)
        val p139 = c.library.loadChapter(ps, "Core Psalms", 139)!!
        assertEquals("Psalm 7", p139.next!!.title)
        assertEquals("Secondly Psalms", p139.next!!.bookName)
    }

    @Test fun switchingCollectionKeepsOrFallsBackSensibly() = runBlocking {
        val lt = col(LETTERS)
        assertEquals(ReadingPosition(lt.uid, "Romans", 8, "3"), c.library.resolve(lt, "Romans", 8, "3"))
        // A book the target lacks falls back to its first chapter.
        assertEquals(ReadingPosition(lt.uid, "Galatians", 1, null), c.library.resolve(lt, "Evangelion", 3, "4"))
        val ps = col(PSALTER)
        assertEquals(ReadingPosition(ps.uid, "Core Psalms", 3, null), c.library.resolve(ps, "Romans", 8, "3"))
    }

    @Test fun randomVerseIsUniformAcrossTheCollection() = runBlocking {
        val lt = col(LETTERS)
        val books = c.library.books(lt.id).associate { it.name to it.verseCount }
        val total = books.values.sum()
        val counts = HashMap<String, Int>()
        val n = 30_000
        repeat(n) {
            val v = c.library.randomVerse(lt.id)!!
            counts.merge(v.bookName, 1, Int::plus)
        }
        // every letter is reached, and each letter's share is close to its share of verses
        for ((name, verses) in books) {
            val expected = n * verses / total.toDouble()
            val got = counts[name] ?: 0
            val sd = Math.sqrt(expected * (1 - verses / total.toDouble()))
            assertTrue("$name: got $got, expected ≈${expected.toInt()}", Math.abs(got - expected) < 5 * sd + 5)
        }
    }

    @Test fun searchIsAccentAndPunctuationInsensitive() = runBlocking {
        val ev = col(EVANGELION)
        val r = c.library.search(ev.id, SearchQuery.parse("dont need a doctor"))
        assertTrue(r.verses.any { it.bookName == "Evangelion" && it.chapterNumber == 2 && it.verse.label == "26" })
        val phrase = c.library.search(ev.id, SearchQuery.parse("\"son of god\""))
        assertTrue(phrase.total > 0)
        assertTrue(phrase.verses.all { "son of god" in it.verse.searchText })
        // results come back in canonical order
        assertEquals(phrase.verses.map { it.verse.seq }.sorted(), phrase.verses.map { it.verse.seq })
        // searching one collection never returns another's verses
        val lt = col(LETTERS)
        assertTrue(c.library.search(lt.id, SearchQuery.parse("doctor")).verses.none { it.bookName == "Evangelion" })
        assertEquals(0, c.library.search(ev.id, SearchQuery.parse("xyzzyq")).total)
    }

    companion object {
        const val EVANGELION = "true-testament-v7.6-evangelion"
        const val LETTERS = "true-testament-v7.6-letters"
        const val PSALTER = "marcionite-psalter-1"
    }
}
