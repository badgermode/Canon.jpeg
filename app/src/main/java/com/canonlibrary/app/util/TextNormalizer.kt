package com.canonlibrary.app.util

import java.text.Normalizer
import java.util.Locale

/**
 * Normalises text for searching: case-insensitive, accent-insensitive (works for
 * Latin and polytonic Greek alike), and tolerant of typographic punctuation, so
 * typing "dont" or "don't" finds "don’t", and "θεου" finds "Θεοῦ".
 */
object TextNormalizer {

    fun normalize(text: String): String = normalizeWithMap(text).first

    /**
     * Returns the normalised text plus, for every character of it, the index of
     * the original character it came from. Used to highlight matches in the
     * original (un-normalised) verse text.
     */
    fun normalizeWithMap(text: String): Pair<String, IntArray> {
        val out = StringBuilder(text.length)
        val map = ArrayList<Int>(text.length)
        var lastWasSpace = true
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val mapped = mapCodePoint(cp)
            for (ch in mapped) {
                if (ch == ' ') {
                    if (lastWasSpace) continue
                    lastWasSpace = true
                } else {
                    lastWasSpace = false
                }
                out.append(ch)
                map.add(i)
            }
            i += charCount
        }
        // trim trailing space
        while (out.isNotEmpty() && out[out.length - 1] == ' ') {
            out.setLength(out.length - 1)
            map.removeAt(map.size - 1)
        }
        return out.toString() to map.toIntArray()
    }

    /** Bump when normalisation changes, so stored search text is rebuilt on the next start. */
    const val VERSION = 3

    private fun mapCodePoint(cp: Int): String {
        // every kind of space, including no-break and narrow no-break spaces (". . .")
        if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) return " "
        when (cp) {
            // apostrophes vanish, so "dont", "don't" and "don’t" all match
            0x27, 0x2018, 0x2019, 0x201B, 0x02BC, 0x2032, 0x0060, 0x00B4 -> return ""
            0x03C2 -> return "σ" // final sigma
            0x00DF -> return "ss"
            0x00E6 -> return "ae"
            0x00C6 -> return "ae"
            0x0153 -> return "oe"
            0x0152 -> return "oe"
        }
        // other punctuation separates words: "LORD—how" matches the phrase "lord how"
        val type = Character.getType(cp)
        if (type == Character.DASH_PUNCTUATION.toInt() || type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() || type == Character.OTHER_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() || type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.CONNECTOR_PUNCTUATION.toInt() || cp == 0x2212
        ) return " "
        val decomposed = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        var j = 0
        while (j < decomposed.length) {
            val c = decomposed.codePointAt(j)
            when (Character.getType(c)) {
                Character.NON_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt() -> Unit
                else -> sb.append(String(Character.toChars(c)).lowercase(Locale.ROOT))
            }
            j += Character.charCount(c)
        }
        val s = sb.toString()
        return if (s == "ς") "σ" else s
    }
}

/** A user search: plain words must all appear (any order); "quoted phrases" must appear as written. */
data class SearchQuery(val terms: List<String>) {
    val isEmpty get() = terms.isEmpty()

    companion object {
        fun parse(input: String): SearchQuery {
            val terms = mutableListOf<String>()
            val phrase = Regex("\"([^\"]+)\"|“([^”]+)”")
            var rest = input
            phrase.findAll(input).forEach { m ->
                val p = m.groupValues[1].ifEmpty { m.groupValues[2] }
                TextNormalizer.normalize(p).takeIf { it.isNotBlank() }?.let(terms::add)
            }
            rest = phrase.replace(rest, " ")
            TextNormalizer.normalize(rest).split(' ')
                .filter { it.isNotBlank() }
                .forEach(terms::add)
            return SearchQuery(terms.distinct())
        }
    }
}

/** Finds the ranges of [query] terms inside [original], for highlighting search results. */
fun findMatchRanges(original: String, query: SearchQuery): List<IntRange> {
    if (query.isEmpty) return emptyList()
    val (norm, map) = TextNormalizer.normalizeWithMap(original)
    val ranges = mutableListOf<IntRange>()
    for (term in query.terms) {
        var from = 0
        while (true) {
            val idx = norm.indexOf(term, from)
            if (idx < 0) break
            val start = map[idx]
            val endNorm = idx + term.length - 1
            var end = map[endNorm]
            // extend to cover the whole original code point (e.g. surrogate pairs, decomposed chars)
            while (end + 1 < original.length && (endNorm + 1 >= map.size || map[endNorm + 1] > end) &&
                Character.getType(original[end + 1]) == Character.NON_SPACING_MARK.toInt()
            ) end++
            if (Character.isHighSurrogate(original[end]) && end + 1 < original.length) end++
            ranges += start..end
            from = idx + term.length
        }
    }
    return mergeRanges(ranges)
}

private fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
    if (ranges.isEmpty()) return ranges
    val sorted = ranges.sortedBy { it.first }
    val out = mutableListOf(sorted.first())
    for (r in sorted.drop(1)) {
        val last = out.last()
        if (r.first <= last.last + 1) out[out.size - 1] = last.first..maxOf(last.last, r.last)
        else out += r
    }
    return out
}
