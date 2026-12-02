package com.canonlibrary.app.study

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.util.SearchQuery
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
 * Test J: the Study texts (1.4.0), installed from the real bundled files and checked on real verses:
 * Genesis 1:1, John 1:1, a psalm title (Psalm 3), Aramaic in Daniel (2:4), and John 8:1, which has no
 * Greek counterpart in the SBL text. All the checks share one installation, because it is large.
 */
@RunWith(AndroidJUnit4::class)
class StudyDataTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun studyTextsOnRealVerses() = runBlocking {
        val c = TestEnv.withLibrary(context)
        val started = System.currentTimeMillis()
        c.studyLibrary.installIfNeeded()
        println("Study install took ${System.currentTimeMillis() - started} ms")
        assertEquals(StudyStatus.Ready, c.studyLibrary.status.value)

        val hebrew = c.library.collection(StudyTexts.HEBREW.uid)!!
        val greek = c.library.collection(StudyTexts.GREEK.uid)!!
        assertEquals(SourceType.STUDY, hebrew.sourceType)
        assertEquals("Hebrew Bible", hebrew.name)
        assertEquals("Greek New Testament", greek.name)
        assertEquals(23208, hebrew.verseCount)
        assertEquals(7958, greek.verseCount)
        assertEquals(305516, c.db.studyDao().countWords(hebrew.id))
        assertEquals(137607, c.db.studyDao().countWords(greek.id))
        assertEquals(14204, c.db.studyDao().countLexicon())

        // hidden from the Library, the main reader's pickers and "all texts" search; still openable by uid
        val library = c.orderedCollections.first().map { it.uid }
        assertFalse(StudyTexts.HEBREW.uid in library)
        assertFalse(StudyTexts.GREEK.uid in library)
        assertTrue(c.library.collections().none { it.sourceType == SourceType.STUDY })
        val all = c.library.search(null, SearchQuery.parse("In the beginning was the Word"))
        assertTrue(all.verses.isNotEmpty())
        assertTrue(all.verses.none { StudyTexts.isStudy(it.collectionUid) })

        // Genesis 1:1: seven Hebrew words, the first "in the beginning" (H7225, preposition + noun)
        val gen = c.library.loadChapter(hebrew, "Genesis", 1)!!
        val gen1 = gen.verses.first { it.label == "1" }
        assertEquals("In the beginning God created the heavens and the earth.", gen1.text)
        val genWords = c.study.chapterWords(gen.chapter.id).getValue(gen1.id)
        assertEquals(listOf("H7225", "H1254", "H430", "H853", "H8064", "H853", "H776"), genWords.map { it.word.strong })
        assertEquals("בְּרֵאשִׁית", genWords[0].word.original)
        assertEquals("in-the-beginning", genWords[0].word.gloss)
        assertEquals("rêʼshîyth", genWords[0].transliteration)
        assertEquals("Preposition + Noun, feminine, singular, absolute", Morphology.describe(genWords[0].word.morph))
        assertEquals("Verb, qal, perfect, 3rd person, masculine, singular", Morphology.describe(genWords[1].word.morph))
        assertEquals("r", genWords[3].word.glossKind) // the object marker's "[obj]" is a gloss by rule
        val elohim = c.study.detail(genWords[2].word)
        assertEquals("ʼĕlôhîym", elohim.entry!!.transliteration)
        assertEquals("god" to 2305, elohim.renderings.first())
        assertTrue(elohim.occurrences > 2000)
        assertEquals("Genesis 1:1", Refs.block(elohim.verses.first()))

        // John 1:1: Ἐν ἀρχῇ ἦν ὁ λόγος …, "Word" is G3056
        val john1 = c.library.loadChapter(greek, "John", 1)!!
        val jv1 = john1.verses.first { it.label == "1" }
        val jWords = c.study.chapterWords(john1.chapter.id).getValue(jv1.id)
        assertEquals("Ἐν", jWords[0].word.original)
        assertEquals("G1722", jWords[0].word.strong)
        val logos = jWords.first { it.word.strong == "G3056" }
        assertEquals("λόγος,", logos.word.original) // as printed, with its punctuation
        assertEquals("lógos", logos.transliteration)
        assertEquals("λόγος", logos.word.lemma)
        assertEquals("Noun, nominative, singular, masculine", Morphology.describe(logos.word.morph))
        val en = jWords.first { it.word.original == "ἦν" }
        assertEquals("Verb, 3rd person, imperfect, active, indicative, singular", Morphology.describe(en.word.morph))

        // Psalm 3: the title is an unnumbered block named "Title", with its own Hebrew words
        val ps3 = c.library.loadChapter(hebrew, "Psalms", 3)!!
        val title = ps3.verses.first()
        assertEquals("title", title.label)
        assertNull(title.printedLabel)
        assertEquals("A Psalm of David, when he fled from his son Absalom", title.text)
        assertEquals("Psalms 3 – Title", Refs.block(ps3.book, ps3.chapter, title))
        assertEquals("מִזְמוֹר", c.study.chapterWords(ps3.chapter.id).getValue(title.id).first().word.original)
        assertEquals("1", ps3.verses[1].printedLabel)

        // Daniel 2:4: the astrologers answer in Aramaic, and the words after "Aramaic" are parsed as Aramaic
        val dan2 = c.library.loadChapter(hebrew, "Daniel", 2)!!
        val d4 = c.study.chapterWords(dan2.chapter.id).getValue(dan2.verses.first { it.label == "4" }.id)
        val aramaicAt = d4.indexOfFirst { it.word.gloss == "Aramaic" }
        assertTrue(d4.take(aramaicAt + 1).all { it.word.morph.startsWith("H") })
        val king = d4[aramaicAt + 1]
        assertTrue(king.word.morph.startsWith("A"))
        assertEquals("Aramaic", Morphology.parse(king.word.morph).language)
        assertEquals("Noun, masculine, singular, determined + Definite article", Morphology.describe(king.word.morph))

        // John 8:1 is in the BSB but has no Greek counterpart in the SBL text: no words
        val john8 = c.library.loadChapter(greek, "John", 8)!!
        val j81 = john8.verses.first { it.label == "1" }
        assertTrue(j81.text.isNotBlank())
        assertNull(c.study.chapterWords(john8.chapter.id)[j81.id])

        // the verses the BSB leaves out of its text are kept, empty, so the numbering stays whole; the SBL
        // text has no Greek for Matthew 17:21, but has Romans 16:24
        val m17 = c.library.loadChapter(greek, "Matthew", 17)!!
        val m21 = m17.verses.first { it.label == "21" }
        assertEquals("", m21.text)
        assertEquals(listOf("20", "21", "22"), m17.verses.map { it.label }.filter { it in setOf("20", "21", "22") })
        assertNull(c.study.chapterWords(m17.chapter.id)[m21.id])
        val r16 = c.library.loadChapter(greek, "Romans", 16)!!
        val r24 = r16.verses.first { it.label == "24" }
        assertEquals("", r24.text)
        assertEquals("χάρις", c.study.chapterWords(r16.chapter.id).getValue(r24.id)[1].word.original)

        // search: Strong's number, original word (accents ignored), transliteration, English
        val byStrong = c.study.search(StudyTexts.GREEK, greek.id, "G3056")
        assertEquals(StudySearchKind.STRONG, byStrong.kind)
        assertEquals("λόγος", byStrong.words.single().lemma)
        assertTrue(byStrong.total > 300)
        assertTrue(byStrong.hits.any { Refs.block(it.verse) == "John 1:1" })
        assertTrue(byStrong.hits.first { Refs.block(it.verse) == "John 1:1" }.matched.size == 3)
        assertEquals(byStrong.total, c.study.search(StudyTexts.GREEK, greek.id, "g03056").total)

        val byGreek = c.study.search(StudyTexts.GREEK, greek.id, "λογος")
        assertEquals(StudySearchKind.ORIGINAL, byGreek.kind)
        assertTrue(byGreek.hits.any { Refs.block(it.verse) == "John 1:1" })
        assertTrue(byGreek.words.any { it.key == "G3056" })

        val byHebrew = c.study.search(StudyTexts.HEBREW, hebrew.id, "בראשית")
        assertEquals("Genesis 1:1", Refs.block(byHebrew.hits.first().verse))
        assertEquals("בְּרֵאשִׁית", byHebrew.hits.first().matched.single().original)

        val byTranslit = c.study.search(StudyTexts.GREEK, greek.id, "logos")
        assertEquals(StudySearchKind.ENGLISH, byTranslit.kind)
        assertTrue(byTranslit.words.any { it.key == "G3056" })
        val elohimByTranslit = c.study.search(StudyTexts.HEBREW, hebrew.id, "elohiym")
        assertTrue(elohimByTranslit.words.any { it.key == "H430" })

        val english = c.study.search(StudyTexts.GREEK, greek.id, "the Word was God")
        assertTrue(english.hits.any { Refs.block(it.verse) == "John 1:1" })
        assertTrue(english.hits.all { it.verse.collectionUid == StudyTexts.GREEK.uid })

        // annotations work on study blocks, are not orphaned, and survive a reinstallation
        val ref = Refs.ref(greek, john1.book, john1.chapter, jv1)
        c.annotations.toggleBookmark(ref)
        c.annotations.setHighlight(Refs.ref(hebrew, ps3.book, ps3.chapter, title), HighlightColor.AMBER)
        assertFalse(c.annotations.bookmarks().first().single().orphaned)
        assertEquals("John 1:1", Refs.annotation(c.annotations.bookmarks().first().single().ref))
        assertEquals("Psalms 3 – Title", Refs.annotation(c.annotations.highlights().first().single().ref))

        // an installation cut short (no revision recorded) is done again at the next start
        c.settings.setStudyRevision(StudyTexts.GREEK.uid, null)
        c.studyLibrary.installIfNeeded()
        val greek2 = c.library.collection(StudyTexts.GREEK.uid)!!
        assertEquals(137607, c.db.studyDao().countWords(greek2.id))
        assertEquals(305516, c.db.studyDao().countWords(hebrew.id))
        val again = c.annotations.chapterAnnotations(greek2.uid, "John", 1).first()
        assertTrue("1" in again.bookmarks)
        assertFalse(c.annotations.bookmarks().first().single().orphaned)

        // the main reader's text and position are untouched by Study
        assertFalse(StudyTexts.isStudy(c.settings.currentCollectionUid.first()))
    }
}
