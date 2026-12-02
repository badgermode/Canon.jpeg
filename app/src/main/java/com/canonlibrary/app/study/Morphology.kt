package com.canonlibrary.app.study

/**
 * Turns the morphology codes of the Study texts into plain English.
 *
 * Hebrew and Aramaic use the Open Scriptures Hebrew Bible (OSHB) scheme: a language letter
 * ("H" Hebrew, "A" Aramaic), then one segment per morpheme joined by "/", for example
 * "HC/Vqw3ms" (conjunction + verb, qal, wayyiqtol, 3rd person masculine singular).
 *
 * Greek uses the MorphGNT scheme: two letters of part of speech, then eight positions for
 * person, tense, voice, mood, case, number, gender and degree, "-" where they do not apply,
 * for example "V-3AAI-S--" (verb, 3rd person, aorist active indicative, singular).
 *
 * A letter the scheme does not define is left out rather than guessed.
 */
object Morphology {

    /** One morpheme: what it is ("Verb") and its features ("qal, perfect, 3rd person, masculine, singular"). */
    data class Part(val name: String, val features: List<String>) {
        override fun toString() = if (features.isEmpty()) name else "$name, ${features.joinToString(", ")}"
    }

    data class Parsed(val language: String?, val parts: List<Part>) {
        /** "Preposition + Noun, common, feminine, singular, absolute". */
        val text: String get() = parts.joinToString(" + ")
    }

    fun parse(code: String): Parsed = when {
        code.isEmpty() -> Parsed(null, emptyList())
        code[0] == 'H' || code[0] == 'A' -> parseHebrew(code)
        else -> parseGreek(code)
    }

    /** Plain words for [code], or the code itself if nothing could be read from it. */
    fun describe(code: String): String = parse(code).text.ifEmpty { code }

    // ---- Hebrew and Aramaic (OSHB) --------------------------------------------------------------

    private val hebrewStems = mapOf(
        'q' to "qal", 'N' to "niphal", 'p' to "piel", 'P' to "pual", 'h' to "hiphil", 'H' to "hophal",
        't' to "hithpael", 'o' to "polel", 'O' to "polal", 'r' to "hithpolel", 'm' to "poel", 'M' to "poal",
        'k' to "palel", 'K' to "pulal", 'Q' to "qal passive", 'l' to "pilpel", 'L' to "polpal",
        'f' to "hithpalpel", 'D' to "nithpael", 'j' to "pealal", 'i' to "pilel", 'u' to "hothpaal",
        'c' to "tiphil", 'v' to "hishtaphel", 'w' to "nithpalel", 'y' to "nithpoel", 'z' to "hithpoel",
    )

    private val aramaicStems = mapOf(
        'q' to "peal", 'Q' to "peil", 'u' to "hithpeel", 'p' to "pael", 'P' to "ithpaal", 'M' to "hithpaal",
        'a' to "aphel", 'h' to "haphel", 's' to "saphel", 'e' to "shaphel", 'H' to "hophal", 'i' to "ithpeel",
        't' to "hishtaphel", 'v' to "ishtaphel", 'w' to "hithaphel", 'o' to "polel", 'z' to "ithpoel",
        'r' to "hithpolel", 'f' to "hithpalpel", 'b' to "hephal", 'c' to "tiphel", 'm' to "poel",
        'l' to "palpel", 'L' to "ithpalpel", 'O' to "ithpolel", 'G' to "ittaphal",
    )

    private val verbForms = mapOf(
        'p' to "perfect", 'q' to "sequential perfect", 'i' to "imperfect", 'w' to "sequential imperfect",
        'h' to "cohortative", 'j' to "jussive", 'v' to "imperative", 'r' to "participle", 's' to "passive participle",
        'a' to "infinitive absolute", 'c' to "infinitive construct",
    )

    private val persons = mapOf('1' to "1st person", '2' to "2nd person", '3' to "3rd person")
    private val hebrewGenders = mapOf('m' to "masculine", 'f' to "feminine", 'c' to "common", 'b' to "masculine or feminine")
    private val hebrewNumbers = mapOf('s' to "singular", 'p' to "plural", 'd' to "dual")
    private val states = mapOf('a' to "absolute", 'c' to "construct", 'd' to "determined")

    private fun parseHebrew(code: String): Parsed {
        val aramaic = code[0] == 'A'
        val parts = code.substring(1).split('/').filter { it.isNotEmpty() }.map { hebrewPart(it, aramaic) }
        return Parsed(if (aramaic) "Aramaic" else "Hebrew", parts)
    }

    private fun hebrewPart(seg: String, aramaic: Boolean): Part {
        val rest = seg.drop(1)
        fun at(i: Int) = rest.getOrNull(i)
        fun gns(from: Int) = listOfNotNull(
            at(from)?.let(hebrewGenders::get), at(from + 1)?.let(hebrewNumbers::get), at(from + 2)?.let(states::get),
        )
        fun pgn(from: Int) = listOfNotNull(
            at(from)?.let(persons::get), at(from + 1)?.let(hebrewGenders::get), at(from + 2)?.let(hebrewNumbers::get),
        )
        return when (seg[0]) {
            'N' -> when (at(0)) {
                'p' -> Part("Proper name", listOfNotNull(when (at(1)) { 'm' -> "of a man"; 'f' -> "of a woman"; 'l' -> "of a place"; 't' -> "title"; else -> null }))
                'g' -> Part("Noun", listOf("gentilic") + gns(1))
                'c' -> Part("Noun", gns(1))
                else -> Part("Noun", gns(1))
            }
            'A' -> {
                val type = when (at(0)) { 'c' -> "Number"; 'o' -> "Ordinal number"; 'g' -> "Adjective"; else -> "Adjective" }
                Part(type, listOfNotNull("gentilic".takeIf { at(0) == 'g' }) + gns(1))
            }
            'V' -> {
                val stem = at(0)?.let { (if (aramaic) aramaicStems else hebrewStems)[it] }
                val form = at(1)
                val features = buildList {
                    stem?.let(::add)
                    form?.let(verbForms::get)?.let(::add)
                    if (form == 'r' || form == 's') addAll(gns(2)) else addAll(pgn(2))
                }
                Part("Verb", features)
            }
            'P' -> {
                val type = when (at(0)) {
                    'd' -> "Demonstrative pronoun"; 'f' -> "Indefinite pronoun"; 'i' -> "Interrogative pronoun"
                    'p' -> "Personal pronoun"; 'r' -> "Relative pronoun"; else -> "Pronoun"
                }
                Part(type, pgn(1))
            }
            'S' -> when (at(0)) {
                'p' -> Part("Pronominal suffix", pgn(1))
                'd' -> Part("Directional ending", emptyList())
                'h' -> Part("Paragogic he", emptyList())
                'n' -> Part("Paragogic nun", emptyList())
                else -> Part("Suffix", emptyList())
            }
            'T' -> Part(
                when (at(0)) {
                    'a' -> "Particle of affirmation"; 'd' -> "Definite article"; 'e' -> "Particle of exhortation"
                    'i' -> "Interrogative particle"; 'j' -> "Interjection"; 'm' -> "Demonstrative particle"
                    'n' -> "Negative particle"; 'o' -> "Direct object marker"; 'r' -> "Relative particle"
                    else -> "Particle"
                },
                emptyList(),
            )
            'R' -> Part("Preposition", listOfNotNull("with the definite article".takeIf { at(0) == 'd' }))
            'C' -> Part("Conjunction", emptyList())
            'D' -> Part("Adverb", emptyList())
            else -> Part(seg, emptyList())
        }
    }

    // ---- Greek (MorphGNT) ------------------------------------------------------------------------

    private val greekPos = mapOf(
        "A-" to "Adjective", "C-" to "Conjunction", "D-" to "Adverb", "I-" to "Interjection", "N-" to "Noun",
        "P-" to "Preposition", "RA" to "Article", "RD" to "Demonstrative pronoun", "RI" to "Interrogative or indefinite pronoun",
        "RP" to "Personal pronoun", "RR" to "Relative pronoun", "V-" to "Verb", "X-" to "Particle",
    )
    private val tenses = mapOf('P' to "present", 'I' to "imperfect", 'F' to "future", 'A' to "aorist", 'X' to "perfect", 'Y' to "pluperfect")
    private val voices = mapOf('A' to "active", 'M' to "middle", 'P' to "passive")
    private val moods = mapOf('I' to "indicative", 'D' to "imperative", 'S' to "subjunctive", 'O' to "optative", 'N' to "infinitive", 'P' to "participle")
    private val cases = mapOf('N' to "nominative", 'G' to "genitive", 'D' to "dative", 'A' to "accusative", 'V' to "vocative")
    private val greekNumbers = mapOf('S' to "singular", 'P' to "plural")
    private val greekGenders = mapOf('M' to "masculine", 'F' to "feminine", 'N' to "neuter")
    private val degrees = mapOf('C' to "comparative", 'S' to "superlative")

    private fun parseGreek(code: String): Parsed {
        val pos = greekPos[code.take(2)] ?: return Parsed("Greek", listOf(Part(code, emptyList())))
        val p = code.drop(2)
        fun at(i: Int) = p.getOrNull(i)
        val features = listOfNotNull(
            at(0)?.let(persons::get),
            at(1)?.let(tenses::get),
            at(2)?.let(voices::get),
            at(3)?.let(moods::get),
            at(4)?.let(cases::get),
            at(5)?.let(greekNumbers::get),
            at(6)?.let(greekGenders::get),
            at(7)?.let(degrees::get),
        )
        return Parsed("Greek", listOf(Part(pos, features)))
    }
}
