package com.canonlibrary.app.importer.analysis

/**
 * Recognises structural headings: a structural noun with a number ("Chapter 1",
 * "CHAPTER I", "Chapter One", "Ode 1.", "Psalm 23", "Homily 1", "Book II", "Part One",
 * "Section 3", "Saying 12", "Logion 7" …), optionally followed by a title
 * ("Chapter 4: The Fall"), and bare numerals used as headings ("I.", "XII", "3.").
 * The noun is kept as the section kind; the number in any style is read as an integer.
 */
object HeadingPatterns {

    data class Match(
        /** Normalised kind: "chapter", "ode", "psalm" …; null for a bare numeral. */
        val kind: String?,
        val number: Int,
        val style: Style,
        /** Text after the number, if any ("Chapter 4: The Fall" → "The Fall"). */
        val title: String?,
    )

    enum class Style { ARABIC, ROMAN, WORD }

    private val NOUNS = linkedMapOf(
        "chapter" to "chapter", "chap" to "chapter", "ch" to "chapter", "capitulum" to "chapter",
        "ode" to "ode", "psalm" to "psalm", "ps" to "psalm", "psalmus" to "psalm",
        "homily" to "homily", "sermon" to "sermon", "discourse" to "discourse", "oration" to "oration",
        "lecture" to "lecture", "treatise" to "treatise", "tractate" to "tractate",
        "book" to "book", "part" to "part", "section" to "section", "sect" to "section", "volume" to "volume", "vol" to "volume",
        "letter" to "letter", "epistle" to "epistle", "hymn" to "hymn", "song" to "song", "canto" to "canto",
        "sura" to "sura", "surah" to "sura", "saying" to "saying", "logion" to "logion",
        "fragment" to "fragment", "mandate" to "mandate", "commandment" to "commandment", "similitude" to "similitude",
        "parable" to "parable", "vision" to "vision", "question" to "question", "article" to "article",
        "stanza" to "stanza", "poem" to "poem", "prayer" to "prayer", "meditation" to "meditation", "lesson" to "lesson",
        "canon" to "canon", "rule" to "rule", "act" to "act", "scene" to "scene", "day" to "day", "division" to "division",
        "appendix" to "appendix", "tablet" to "tablet", "elegy" to "elegy", "ecloque" to "eclogue", "eclogue" to "eclogue",
    )

    private val WORDS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8,
        "ninth" to 9, "tenth" to 10, "eleventh" to 11, "twelfth" to 12, "thirteenth" to 13, "fourteenth" to 14,
        "fifteenth" to 15, "sixteenth" to 16, "seventeenth" to 17, "eighteenth" to 18, "nineteenth" to 19, "twentieth" to 20,
    )

    private val nounAlt = NOUNS.keys.sortedByDescending { it.length }.joinToString("|")
    private val wordAlt = WORDS.keys.sortedByDescending { it.length }.joinToString("|")
    private const val ROMAN = "[ivxlcdm]{1,8}"

    private val WITH_NOUN = Regex(
        "^(?:the\\s+)?($nounAlt)\\.?\\s+(\\d{1,4}|$ROMAN|(?:$wordAlt)(?:[-\\s](?:$wordAlt))?)\\b\\.?(?:\\s*[:.\\-–—]\\s*(.+?))?\\.?$",
        RegexOption.IGNORE_CASE,
    )
    private val NOUN_AFTER = Regex("^(?:the\\s+)?($wordAlt)\\s+($nounAlt)\\.?(?:\\s*[:.\\-–—]\\s*(.+?))?\\.?$", RegexOption.IGNORE_CASE)
    private val BARE = Regex("^(\\d{1,3}|$ROMAN)\\.?(?:\\s*[:.\\-–—]\\s*(.{1,80}?))?\\.?$", RegexOption.IGNORE_CASE)

    fun match(raw: String, allowBare: Boolean = true): Match? {
        val text = raw.trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty() || text.length > 120) return null
        WITH_NOUN.matchEntire(text)?.let { m ->
            val kind = NOUNS[m.groupValues[1].lowercase()] ?: return@let
            val (n, style) = number(m.groupValues[2]) ?: return@let
            val title = m.groupValues.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
            // "Psalm 23 is …" or "Book 2 of the series" are sentences, not headings
            if (title != null && title.split(' ').size > 12) return null
            return Match(kind, n, style, title)
        }
        NOUN_AFTER.matchEntire(text)?.let { m ->
            val n = WORDS[m.groupValues[1].lowercase()] ?: return@let
            val kind = NOUNS[m.groupValues[2].lowercase()] ?: return@let
            return Match(kind, n, Style.WORD, m.groupValues.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() })
        }
        if (allowBare) BARE.matchEntire(text)?.let { m ->
            val token = m.groupValues[1]
            val (n, style) = number(token) ?: return null
            // a lone "I" is a word, not a numeral, unless written "I."
            if (style == Style.ROMAN && token.length == 1 && !text.contains('.')) return null
            return Match(null, n, style, m.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() })
        }
        return null
    }

    fun number(token: String): Pair<Int, Style>? {
        val t = token.trim().lowercase()
        t.toIntOrNull()?.let { return it to Style.ARABIC }
        if (Regex("^$ROMAN$").matches(t)) roman(t)?.let { return it to Style.ROMAN }
        val parts = t.split('-', ' ').filter { it.isNotEmpty() }
        if (parts.isNotEmpty() && parts.all { it in WORDS }) {
            val v = parts.sumOf { WORDS.getValue(it) }
            return v to Style.WORD
        }
        return null
    }

    fun roman(s: String): Int? {
        val map = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        var total = 0
        var prev = 0
        for (c in s.lowercase().reversed()) {
            val v = map[c] ?: return null
            if (v < prev) total -= v else { total += v; prev = v }
        }
        // reject non-canonical forms such as "IIII" or "VX" that are probably words
        return if (toRoman(total).equals(s, ignoreCase = true)) total else null
    }

    private fun toRoman(n: Int): String {
        if (n <= 0 || n > 4999) return ""
        val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val syms = arrayOf("m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i")
        var x = n
        val sb = StringBuilder()
        for (i in vals.indices) while (x >= vals[i]) { sb.append(syms[i]); x -= vals[i] }
        return sb.toString()
    }

    /** "chapter" → "Chapter"; used for section kinds that came from a heading noun. */
    fun noun(kind: String) = kind.replaceFirstChar { it.uppercase() }
}
