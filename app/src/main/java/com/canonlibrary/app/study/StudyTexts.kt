package com.canonlibrary.app.study

import com.canonlibrary.app.util.TextNormalizer

/** The two Study texts shipped in app/src/main/assets/study (built by tools/study-data). */
object StudyTexts {
    data class Text(
        val uid: String,
        val asset: String,
        val words: String,
        /** First letter of its Strong's keys: "H" Hebrew Bible, "G" Greek New Testament. */
        val strongPrefix: String,
        /** Hebrew rows read right to left. */
        val rightToLeft: Boolean,
        val shortName: String,
    )

    val HEBREW = Text("study-hebrew-bible", "study-hebrew-bible.json", "words-hebrew-bible.tsv", "H", true, "Hebrew Bible")
    val GREEK = Text("study-greek-nt", "study-greek-nt.json", "words-greek-nt.tsv", "G", false, "Greek New Testament")
    val ALL = listOf(HEBREW, GREEK)

    const val DIR = "study"
    const val LEXICON = "lexicon.tsv"

    fun isStudy(uid: String?): Boolean = ALL.any { it.uid == uid }
    fun of(uid: String?): Text? = ALL.firstOrNull { it.uid == uid }

    /** The text a Strong's key belongs to ("H430" → Hebrew Bible). */
    fun forStrong(key: String): Text? = ALL.firstOrNull { key.startsWith(it.strongPrefix) }
}

/** Normalisation used to search the original words, lemmas and transliterations. */
object StudyKeys {
    private val finals = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')

    /**
     * Case, accents, breathings, Hebrew vowel points and apostrophe-like letters (ʼ ʽ) are ignored and
     * Hebrew final letters are folded, so "logos" matches "lógos", "ab" matches "ʼâb", and "מלכ" matches "מֶלֶךְ".
     */
    fun of(text: String): String {
        val n = TextNormalizer.normalize(text)
        val sb = StringBuilder(n.length)
        for (ch in n) {
            if (Character.getType(ch) == Character.MODIFIER_LETTER.toInt()) continue
            sb.append(finals[ch] ?: ch)
        }
        return sb.toString().trim()
    }

    private val strongPattern = Regex("^([HhGg])0*(\\d{1,5})[a-zA-Z]?$")

    /** "G3056", "g03056" or "H430" as a Strong's key ("G3056", "H430"); null if [text] is not one. */
    fun strong(text: String): String? {
        val m = strongPattern.matchEntire(text.trim()) ?: return null
        return m.groupValues[1].uppercase() + m.groupValues[2]
    }

    fun isHebrew(text: String) = text.any { it in '֐'..'׿' }
    fun isGreek(text: String) = text.any { it in 'Ͱ'..'Ͽ' || it in 'ἀ'..'῿' }
}
