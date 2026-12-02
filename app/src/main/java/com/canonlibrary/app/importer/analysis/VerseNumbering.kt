package com.canonlibrary.app.importer.analysis

import com.canonlibrary.app.importer.doc.InlineMark
import com.canonlibrary.app.importer.doc.MarkKind

/**
 * Decides which numbers in a section's text are verse numbers.
 *
 * Every number that could open a verse is a candidate, weighed by where it stands (at
 * the start of a paragraph, after a full stop or a colon, before a capital, glued to
 * the previous word …) and how it is printed (raised or bold, "1." or "1"). The
 * candidates are then fitted to the sequence 1, 2, 3 … by dynamic programming: a
 * number that matches its slot costs nothing; a gap, a duplicate or a misprint costs
 * something; leaving out a strong candidate costs more than leaving out a weak one.
 * The cheapest reading wins. So "… without Him. 2. They wove …" is a verse number,
 * while "an error 4 anything" or "in the year 1885" stay in the text; and printed
 * irregularities (a number missing, printed twice, "l2" for 12) are reported rather
 * than silently "fixed".
 */
object VerseNumbering {

    data class Candidate(
        /** Where the number starts in the text. */
        val start: Int,
        /** Where the verse text begins (after the number and its spaces). */
        val textStart: Int,
        val value: Int,
        /** The number as it should be shown ("12" for an OCR "l2"). */
        val printed: String,
        val strength: Float,
        /** Written with a full stop ("1.") rather than bare ("1"). */
        val withPeriod: Boolean,
        /** Read from letters that look like digits ("l2"). */
        val ocr: Boolean,
        /** Printed raised or bold. */
        val marked: Boolean,
        /** The token exactly as printed. */
        val raw: String = printed,
    )

    data class Chosen(val candidate: Candidate, val slot: Int)

    data class Fit(
        val chosen: List<Chosen>,
        val candidates: List<Candidate>,
        val textLength: Int,
    ) {
        val exact get() = chosen.count { it.candidate.value == it.slot }
        val misprints get() = chosen.filter { it.candidate.value != it.slot }
        val ocrFixes get() = chosen.filter { it.candidate.ocr }
        val gaps: List<Int> get() {
            val out = ArrayList<Int>()
            var prev = 0
            for (c in chosen) { for (s in prev + 1 until c.slot) out += s; prev = c.slot }
            return out
        }
        /** Strong candidates that were not taken as verse numbers (they stay in the text). */
        val leftInText get() = candidates.filter { c -> c.strength >= 2f && chosen.none { it.candidate === c } }
        val firstStart get() = chosen.firstOrNull()?.candidate?.start ?: textLength
        /** A convincing verse numbering: several numbers, mostly in sequence, covering the text. */
        val numbered get() = chosen.size >= 2 && exact >= chosen.size * 0.7 && firstStart <= textLength * 0.4
    }

    private val TOKEN = Regex("(?<![\\w\\d.,:;/\\-–])([0-9lIO]{1,3})(\\.)?(?=[ \\t\\u00A0]+(?:\\.\\.\\.|…|[\"“‘'(\\[]?\\p{L}))")
    private val STOP_BEFORE = setOf(
        "chapter", "chap", "ch", "verse", "verses", "v", "vv", "psalm", "psalms", "ps", "page", "p", "pp", "no", "number",
        "book", "part", "section", "ode", "odes", "line", "lines", "year", "years", "§", "fol", "folio", "col", "vol", "volume",
        "art", "article", "question", "q", "canon", "can", "letter", "epistle", "homily", "sermon", "hymn", "saying", "logion",
    )
    private val QUANTITY_AFTER = setOf(
        "years", "year", "days", "day", "months", "hours", "men", "women", "talents", "cubits", "shekels", "denarii", "times",
        "miles", "stadia", "furlongs", "pounds", "measures", "loaves", "fishes", "baskets", "thousand", "hundred",
        "o'clock", "percent", "per",
    )

    /**
     * Candidate verse numbers in [text]. [paragraphStarts] are offsets where paragraphs
     * begin; [marks] are raised or bold numbers reported by the extractor.
     */
    fun candidates(text: String, paragraphStarts: Set<Int>, marks: List<InlineMark>): List<Candidate> {
        val out = LinkedHashMap<Int, Candidate>()
        val strongMarks = marks.filter { it.kind == MarkKind.SUPERSCRIPT || it.kind == MarkKind.STRONG_NUMBER }
        for (m in TOKEN.findAll(text)) {
            val token = m.groupValues[1]
            if (token.none { it.isDigit() }) continue
            val ocr = token.any { !it.isDigit() }
            val value = token.replace('l', '1').replace('I', '1').replace('O', '0').toIntOrNull() ?: continue
            if (value == 0 || value > 400) continue
            if (ocr && token.length < 2) continue
            val start = m.range.first
            var textStart = m.range.last + 1
            while (textStart < text.length && (text[textStart] == ' ' || text[textStart] == '\t' || text[textStart] == ' ')) textStart++
            val before = text.substring(maxOf(0, start - 24), start)
            // "chapter 5", "Psalm 23", "ch. 5", "p. 12", "in the year 30": references and quantities, not verses
            // (a full word followed by a full stop ends a sentence: "… days and years. 7 For who …")
            Regex("([\\p{L}§]+)(\\.?)\\s*$").find(before)?.let { m ->
                val w = m.groupValues[1].lowercase()
                if (w in STOP_BEFORE && (m.groupValues[2].isEmpty() || w.length <= 4)) return@let true else null
            }?.let { continue }
            val after = text.substring(textStart, minOf(text.length, textStart + 24))
            val nextWord = Regex("^[\"“‘'(\\[]?([\\p{L}']+)").find(after)?.groupValues?.get(1) ?: ""
            val prevChar = before.substringAfterLast('\u2029').trimEnd().lastOrNull()
            val paragraphStart = maxOf(text.lastIndexOf('\u2029', start - 1) + 1, paragraphStarts.filter { it <= start }.maxOrNull() ?: 0)
            val atParagraphStart = text.substring(paragraphStart, start).isBlank()
            var strength = when {
                atParagraphStart -> 3.0f
                prevChar == null -> 3.0f
                prevChar in ".?!" -> 2.2f
                prevChar in ":;" -> 2.0f
                prevChar in ",)]’”\"'…" -> 1.4f
                prevChar.isLetter() -> 0.6f
                else -> 1.0f
            }
            if (nextWord.firstOrNull()?.isUpperCase() == true) strength += 0.4f else if (nextWord.firstOrNull()?.isLowerCase() == true) strength -= 0.2f
            if (nextWord.lowercase() in QUANTITY_AFTER) strength *= 0.3f
            val marked = strongMarks.any { mk -> mk.start <= start && mk.end >= start + 1 }
            if (marked) strength += 3f
            out[start] = Candidate(start, textStart, value, value.toString(), strength, m.groupValues[2] == ".", ocr, marked, raw = token)
        }
        // raised or bold numbers glued to the text ("earth.2And")
        for (mk in strongMarks) {
            if (out.keys.any { it in mk.start until mk.end.coerceAtLeast(mk.start + 1) }) continue
            val raw = text.substring(mk.start.coerceIn(0, text.length), mk.end.coerceIn(0, text.length))
            val digits = raw.trim().trimEnd('.', ':').trim('[', ']', '(', ')')
            val value = digits.takeWhile { it.isDigit() }.toIntOrNull() ?: continue
            if (value == 0) continue
            var textStart = mk.end.coerceAtMost(text.length)
            while (textStart < text.length && text[textStart].isWhitespace() && text[textStart] != '\u2029') textStart++
            out[mk.start] = Candidate(mk.start, textStart, value, digits, 4.5f, raw.trim().endsWith("."), false, true)
        }
        return out.values.sortedBy { it.start }
    }

    private const val GAP = 0.9f
    private const val MISPRINT = 1.8f
    private const val STYLE = 0.35f
    private const val OCR = 0.25f
    private const val WINDOW = 60

    /** The cheapest reading of [cands] as a verse sequence. */
    fun fit(cands: List<Candidate>, textLength: Int): Fit {
        if (cands.isEmpty()) return Fit(emptyList(), cands, textLength)
        val strong = cands.filter { it.strength >= 1.4f }
        val periodStyle = strong.count { it.withPeriod } > strong.size / 2
        fun mismatch(c: Candidate) = !c.marked && c.withPeriod != periodStyle
        val skip = FloatArray(cands.size) { i -> val c = cands[i]; c.strength * 0.5f * (if (mismatch(c)) 0.7f else 1f) }
        val prefix = FloatArray(cands.size + 1)
        for (i in cands.indices) prefix[i + 1] = prefix[i] + skip[i]
        fun skipped(from: Int, to: Int) = prefix[to] - prefix[from] // candidates from..to-1

        // state: (candidate j, slot s) -> best cost and back pointer
        data class St(val cost: Float, val prevJ: Int, val prevS: Int)
        val best = Array(cands.size) { HashMap<Int, St>() }
        for (j in cands.indices) {
            val c = cands[j]
            for (s in maxOf(1, c.value - 2)..(c.value + 2)) {
                val emit = (if (c.value == s) 0f else MISPRINT) + (if (mismatch(c)) STYLE else 0f) + (if (c.ocr) OCR else 0f)
                if (c.value != s && c.ocr) continue
                // start here
                var bestSt = St(skipped(0, j) + (s - 1) * 0.6f + emit, -1, -1)
                for (i in maxOf(0, j - WINDOW) until j) {
                    for ((ps, st) in best[i]) {
                        if (ps >= s) continue
                        val cost = st.cost + skipped(i + 1, j) + (s - ps - 1) * GAP + emit
                        if (cost < bestSt.cost) bestSt = St(cost, i, ps)
                    }
                }
                best[j][s] = bestSt
            }
        }
        var endCost = skipped(0, cands.size)
        var endJ = -1
        var endS = -1
        for (j in cands.indices) for ((s, st) in best[j]) {
            val cost = st.cost + skipped(j + 1, cands.size)
            if (cost < endCost) { endCost = cost; endJ = j; endS = s }
        }
        val chosen = ArrayList<Chosen>()
        var j = endJ
        var s = endS
        while (j >= 0) {
            chosen += Chosen(cands[j], s)
            val st = best[j][s]!!
            j = st.prevJ; s = st.prevS
        }
        chosen.reverse()
        return Fit(chosen, cands, textLength)
    }
}
