package com.canonlibrary.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {
    @Test fun caseAccentsAndPunctuationAreIgnored() {
        assertEquals("dont", TextNormalizer.normalize("Don’t"))
        assertEquals(TextNormalizer.normalize("don't"), TextNormalizer.normalize("Don’t"))
        assertEquals("you are the son of god", TextNormalizer.normalize("“You are the Son of God!”"))
        assertEquals("cafe naive", TextNormalizer.normalize("Café  Naïve"))
        assertEquals("lord how long", TextNormalizer.normalize("LORD—how long?"))
        // narrow no-break and thin spaces (". . .", "Him.’ ”") are spaces like any other
        assertEquals("forgive sins then he said", TextNormalizer.normalize("forgive sins.\u202f.\u202f.\u202f” Then He said"))
        assertEquals("him", TextNormalizer.normalize("Him.’\u2009”"))
    }

    @Test fun polytonicGreekMatchesPlainGreek() {
        assertEquals("του θεου", TextNormalizer.normalize("τοῦ Θεοῦ"))
        assertEquals("ιησουσ", TextNormalizer.normalize("Ἰησοῦς")) // final sigma folded
        assertTrue(TextNormalizer.normalize("ἐξεπλήσσοντο ἐπὶ τῇ διδαχῇ αὐτοῦ").contains("διδαχη αυτου"))
    }

    @Test fun queryParsingKeepsPhrasesAndWords() {
        val q = SearchQuery.parse("\"good father\" rescue, Law")
        assertEquals(listOf("good father", "rescue", "law"), q.terms)
        assertTrue(SearchQuery.parse("   ").isEmpty)
    }

    @Test fun matchRangesPointIntoOriginalText() {
        val text = "Jesus said, “Be quiet, and come out of him!” Then the demon threw the man down."
        val ranges = findMatchRanges(text, SearchQuery.parse("quiet DEMON"))
        assertEquals(listOf("quiet", "demon"), ranges.map { text.substring(it.first, it.last + 1) })
    }

    @Test fun matchRangesWorkWithAccentedOriginal() {
        val text = "καὶ ἐξεπλήσσοντο ἐπὶ τῇ διδαχῇ αὐτοῦ"
        val ranges = findMatchRanges(text, SearchQuery.parse("διδαχη"))
        assertEquals("διδαχῇ", text.substring(ranges.single().first, ranges.single().last + 1))
    }
}
