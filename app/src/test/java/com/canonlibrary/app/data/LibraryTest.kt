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
        assertEquals(setOf("true-testament-v7.6-en", "true-testament-v7.6-grc", "marcionite-psalter-1"), cols.keys)
        val en = cols.getValue("true-testament-v7.6-en")
        assertEquals(11, en.bookCount); assertEquals(88, en.chapterCount); assertEquals(1521, en.verseCount)
        val gr = cols.getValue("true-testament-v7.6-grc")
        assertEquals(11, gr.bookCount); assertEquals(88, gr.chapterCount); assertEquals(1521, gr.verseCount)
        val ps = cols.getValue("marcionite-psalter-1")
        assertEquals(2, ps.bookCount); assertEquals(53, ps.chapterCount); assertEquals(766, ps.verseCount)
        // database rows agree with the stored counts
        assertEquals(1521, c.db.libraryDao().countVerses(en.id))
        assertEquals(766, c.db.libraryDao().countVerses(ps.id))
        // the English True Testament is selected by default
        assertEquals("true-testament-v7.6-en", c.settings.currentCollectionUid.first())
    }

    @Test fun bookOrderFollowsTheEdition() = runBlocking {
        val books = c.library.books(col("true-testament-v7.6-en").id).map { it.name }
        assertEquals(
            listOf("Evangelion", "Galatians", "1 Corinthians", "2 Corinthians", "Romans", "1 Thessalonians",
                "2 Thessalonians", "Laodiceans (Ephesians)", "Colossians", "Philippians", "Philemon"),
            books,
        )
        val psalter = c.library.books(col("marcionite-psalter-1").id)
        assertEquals(listOf("Core Psalms", "Secondly Psalms"), psalter.map { it.name })
        assertEquals("Psalm", psalter[0].chapterLabel)
        assertEquals(listOf(3, 4, 5, 6, 11), c.library.chapters(psalter[0].id).take(5).map { it.number })
    }

    @Test fun spotCheckedVersesMatchThePdf() = runBlocking {
        val en = col("true-testament-v7.6-en")
        val v = c.library.findVerse(en.id, "Evangelion", 1, "1")!!
        assertEquals("It was the fifteenth year of Tiberius Caesar’s reign, in the days of Pilate.", v.verse.text)
        assertEquals("[Lk. 3:1] (A)", v.verse.marker)
        assertEquals("Christ’s Revelation of Authority", v.verse.heading)
        assertEquals("Doctrine: Our Scripture: Evangelion, Apostolikon, Canon", v.verse.tags)

        val last = c.library.findVerse(en.id, "Philemon", 1, "25")!!
        assertEquals("The grace of the Lord Jesus Christ be with your spirit.", last.verse.text)

        val gr = col("true-testament-v7.6-grc")
        assertEquals("Ἐν τῷ πεντεκαιδεκάτῳ ἔτει Τιβερίου Καίσαρος, ἐπὶ τῶν χρόνων Πειλάτου,",
            c.library.findVerse(gr.id, "Evangelion", 1, "1")!!.verse.text)

        val ps = col("marcionite-psalter-1")
        assertEquals("The LORD is my shepherd;\nI shall lack nothing.", c.library.findVerse(ps.id, "Core Psalms", 23, "1")!!.verse.text)
        assertEquals("Help when enemies multiply", c.library.loadChapter(ps, "Core Psalms", 3)!!.chapter.title)
    }

    @Test fun editionNumberingIsPreservedAsPrinted() = runBlocking {
        val en = col("true-testament-v7.6-en")
        // Galatians 3 has no verse 11 in this edition
        assertNull(c.library.findVerse(en.id, "Galatians", 3, "11"))
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "12", "13", "14"),
            c.library.loadChapter(en, "Galatians", 3)!!.verses.map { it.label })
        // 2 Corinthians 4 opens with verse "0a"
        assertEquals("0a", c.library.loadChapter(en, "2 Corinthians", 4)!!.verses.first().label)
        // lettered sub-verses sit between their neighbours
        assertEquals(listOf("24", "25", "25a", "25b", "26"),
            c.library.loadChapter(en, "Evangelion", 2)!!.verses.map { it.label }.filter { it.startsWith("2") && it.length <= 3 }.dropWhile { it != "24" }.take(5))
        // a chapter with no authentic verses exists, with its printed summary
        val empty = c.library.loadChapter(en, "2 Corinthians", 6)!!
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

    @Test fun chapterNavigationCrossesBookBoundaries() = runBlocking {
        val en = col("true-testament-v7.6-en")
        val ev16 = c.library.loadChapter(en, "Evangelion", 16)!!
        assertEquals("Galatians 1", ev16.next!!.title)
        assertEquals("Evangelion 15", ev16.previous!!.title)
        assertNull(c.library.loadChapter(en, "Evangelion", 1)!!.previous)
        assertNull(c.library.loadChapter(en, "Philemon", 1)!!.next)
        val ps = col("marcionite-psalter-1")
        val p139 = c.library.loadChapter(ps, "Core Psalms", 139)!!
        assertEquals("Psalm 7", p139.next!!.title)
        assertEquals("Secondly Psalms", p139.next!!.bookName)
    }

    @Test fun switchingCollectionKeepsThePosition() = runBlocking {
        val gr = col("true-testament-v7.6-grc")
        assertEquals(ReadingPosition(gr.uid, "Romans", 8, "3"), c.library.resolve(gr, "Romans", 8, "3"))
        // A book the target lacks falls back to its first chapter.
        val ps = col("marcionite-psalter-1")
        assertEquals(ReadingPosition(ps.uid, "Core Psalms", 3, null), c.library.resolve(ps, "Romans", 8, "3"))
    }

    @Test fun randomVerseIsUniformAcrossTheCollection() = runBlocking {
        val en = col("true-testament-v7.6-en")
        val books = c.library.books(en.id).associate { it.name to it.verseCount }
        val counts = HashMap<String, Int>()
        val n = 30_000
        repeat(n) {
            val v = c.library.randomVerse(en.id)!!
            counts.merge(v.bookName, 1, Int::plus)
        }
        // every book is reached, and each book's share is close to its share of verses
        for ((name, verses) in books) {
            val expected = n * verses / 1521.0
            val got = counts[name] ?: 0
            val sd = Math.sqrt(expected * (1 - verses / 1521.0))
            assertTrue("$name: got $got, expected ≈${expected.toInt()}", Math.abs(got - expected) < 5 * sd + 5)
        }
    }

    @Test fun searchIsAccentAndPunctuationInsensitive() = runBlocking {
        val en = col("true-testament-v7.6-en")
        val r = c.library.search(en.id, SearchQuery.parse("dont need a doctor"))
        assertTrue(r.verses.any { it.bookName == "Evangelion" && it.chapterNumber == 2 && it.verse.label == "26" })
        val phrase = c.library.search(en.id, SearchQuery.parse("\"son of god\""))
        assertTrue(phrase.total > 0)
        assertTrue(phrase.verses.all { "son of god" in it.verse.searchText })
        // results come back in canonical order
        assertEquals(phrase.verses.map { it.verse.seq }.sorted(), phrase.verses.map { it.verse.seq })

        val gr = col("true-testament-v7.6-grc")
        val greek = c.library.search(gr.id, SearchQuery.parse("διδαχη αυτου"))
        assertTrue(greek.verses.any { it.bookName == "Evangelion" && it.chapterNumber == 1 && it.verse.label == "3" })

        assertEquals(0, c.library.search(en.id, SearchQuery.parse("xyzzyq")).total)
    }
}
