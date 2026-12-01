package com.canonlibrary.app.importer.pdf

import com.canonlibrary.app.importer.doc.Dehyphenator
import com.canonlibrary.app.importer.CollectionValidator
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.ImportIssue
import com.canonlibrary.app.importer.ParsedBook
import com.canonlibrary.app.importer.ParsedChapter
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.ParsedMeta
import com.canonlibrary.app.importer.ParsedVerse
import com.canonlibrary.app.importer.Severity
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Turns the positioned text of a PDF into books, chapters and verses.
 *
 * PDFs of scripture are laid out in many different ways, so nothing about a
 * particular book or canon is assumed. The parser relies on typography:
 *
 *  - Running headers/footers and page numbers are recognised because they repeat
 *    in the page margins, and are dropped.
 *  - The main text size is the size of the lines that carry verse numbers.
 *    Clearly smaller text is apparatus or footnotes; text in another script than
 *    the main one (e.g. Greek printed under English) is parallel text. Neither is
 *    allowed into verse text.
 *  - Verse numbers are recognised as labels ("1:1", "TT 1:1"), superscript
 *    numbers, small or bold numbers, or (as a last resort) plain numbers at the
 *    start of a line, and must form a sensible sequence.
 *  - Chapters come from headings ("Chapter 3", "Psalm 23", "Genesis 3",
 *    "Romans - Chapter 3"), from labels, from large drop numbers, or — with a
 *    warning — from verse numbering starting again at 1.
 *  - Books come from large headings followed by a first chapter.
 *
 * Everything uncertain is reported as a warning for the user to review before
 * anything is imported.
 */
class PdfStructureParser {

    /** What the last [parse] found: how many strong verse markers (labels, superscript, small or bold numbers). */
    data class Stats(val strongMarkers: Int, val plainOnly: Boolean)

    var stats: Stats? = null
        private set

    private enum class Kind { LABELED, SUPERSCRIPT, SMALL_LEADING, BOLD, PLAIN_LEADING, DROP_CHAPTER }

    private data class Marker(
        val kind: Kind,
        val spanIndex: Int,
        val chapter: Int?,
        val label: String?,
        val textSpan: Int,
        val textChar: Int,
        /** For labelled verses, the word before "c:v" ("TT" in "TT 1:1"), or "". */
        val prefix: String = "",
    )

    private sealed interface El { val line: PdfLine; val page: PdfPage }
    private class HeadingEl(override val line: PdfLine, override val page: PdfPage, val text: String) : El
    private class TextEl(override val line: PdfLine, override val page: PdfPage, val markers: List<Marker>) : El
    private class SmallEl(override val line: PdfLine, override val page: PdfPage, val gapBefore: Float) : El

    private class VerseB(val label: String, val heading: String?, val firstX: Float) {
        val text = StringBuilder()
        val marker = StringBuilder()
        val tags = mutableListOf<String>()
        var lastLine: PdfLine? = null
    }

    private class ChapterB(val number: Int) {
        val verses = mutableListOf<VerseB>()
        var title: String? = null
        var intro: String? = null
        val pre = mutableListOf<PdfLine>()
    }

    private class BookB(val name: String) {
        val chapters = mutableListOf<ChapterB>()
        var chapterLabel: String? = null
    }

    companion object {
        private val LABEL_RE = Regex("^\\s*(?:([A-Z][A-Za-z]{0,5}\\.?)\\s+)?(\\d{1,3}):(\\d{1,3}[a-z]?)\\s+(?![—–-]\\s)(?=\\S)")
        private val NUM_RE = Regex("^\\s*(\\d{1,3}[a-z]?)\\s*$")
        private val PLAIN_RE = Regex("^\\s*(\\d{1,3})\\s+(?=[A-Z“\"‘'(\\[])")
        private val H_BOOK_CHAPTER = Regex("^(.*\\S)\\s*[-–—:]\\s*chapter\\s+(\\d{1,3})\\.?$", RegexOption.IGNORE_CASE)
        private val H_CHAPTER = Regex("^(chapter|psalm|psalms|ps\\.?|canto|sura|surah)\\s+(\\d{1,3}|[ivxlcdm]+)\\.?$", RegexOption.IGNORE_CASE)
        private val H_NAME_NUMBER = Regex("^(.*\\D)\\s+(\\d{1,3})$")
        private val H_NUMBER = Regex("^(\\d{1,3})$")
        private val PAREN_REF = Regex("^\\([^()]{2,80}\\)$")
        private val ROMAN = Regex("^[ivxlcdm]+$", RegexOption.IGNORE_CASE)
        private val SMALL_WORDS = setOf("of", "the", "and", "to", "in", "on", "a", "an", "according", "for", "by")
    }

    fun parse(doc: PdfDocumentText, fileName: String): ParsedCollection {
        val pages = doc.pages
        val charCount = pages.sumOf { p -> p.lines.sumOf { l -> l.text.count { !it.isWhitespace() } } }
        if (pages.isNotEmpty() && doc.imageOnlyPages >= maxOf(1, (pages.size * 0.5).roundToInt()) && charCount < pages.size * 200) {
            throw ImportFailure(
                "This PDF appears to contain scanned page images rather than text. Gospel reads only PDFs with selectable text.",
                listOf(
                    "${doc.imageOnlyPages} of ${pages.size} pages are images with no text layer.",
                    "Convert it with an OCR tool to a PDF with selectable text, or prepare the text as a JSON file (see the README) and import that instead.",
                ),
            )
        }
        if (charCount < 50) throw ImportFailure("No readable text was found in this PDF.")

        val issues = mutableListOf<ImportIssue>()
        val furniture = findFurniture(pages)
        val docScript = dominantScript(pages)
        var parallelLines = 0
        val kept = ArrayList<Pair<PdfPage, PdfLine>>()
        val gapBefore = HashMap<PdfLine, Float>()
        for (p in pages) {
            var prev: PdfLine? = null
            for (l in PageOrder.titlesFirst(p.lines)) {
                gapBefore[l] = prev?.let { l.baseline - it.baseline } ?: Float.MAX_VALUE
                prev = l
                if (l in furniture) continue
                val s = lineScript(l)
                if (s != null && docScript != null && s != docScript) { parallelLines++; continue }
                kept += p to l
            }
        }

        // ---- main text size: the size of lines that carry verse numbers -------------------
        val candidateSizes = HashMap<Float, Int>()
        for ((_, l) in kept) {
            val m = detect(l, l.mainSize)
            if (m.any { it.kind != Kind.PLAIN_LEADING && it.kind != Kind.DROP_CHAPTER }) {
                candidateSizes.merge(round05(l.mainSize), 1, Int::plus)
            }
        }
        val body = candidateSizes.maxByOrNull { it.value }?.key ?: charWeightedSize(kept.map { it.second })

        // ---- classify lines ---------------------------------------------------------------
        val dehyphenator = Dehyphenator(kept.map { it.second.text })
        val elements = ArrayList<El>(kept.size)
        for ((p, l) in kept) {
            val markers = detect(l, body)
            val last = elements.lastOrNull()
            when {
                // a reference in brackets on the line below a heading belongs to it: "A Greeting from the Elder" / "(3 John 1:1–4)"
                last is HeadingEl && last.page === p && PAREN_REF.matches(clean(l.text)) && markers.isEmpty() ->
                    elements[elements.lastIndex] = HeadingEl(last.line, last.page, last.text + " " + clean(l.text))
                isHeading(l, p, body, markers) -> elements += HeadingEl(l, p, clean(l.text))
                textSize(l) / body <= 0.86f -> elements += SmallEl(l, p, gapBefore[l] ?: Float.MAX_VALUE)
                else -> elements += TextEl(l, p, markers)
            }
        }

        // ---- decide which conventions this document uses ---------------------------------------
        val allMarkers = elements.filterIsInstance<TextEl>().flatMap { it.markers }
        val prefixCounts = allMarkers.filter { it.kind == Kind.LABELED }.groupingBy { it.prefix }.eachCount()
        val labelled = prefixCounts.values.sum()
        val dominantPrefix = prefixCounts.maxByOrNull { it.value }?.takeIf { labelled >= 10 && it.value >= labelled * 0.75 }?.key
        var foreignLabels = 0
        val kindCounts = allMarkers.groupingBy { it.kind }.eachCount()
        val strongMarkers = (kindCounts[Kind.LABELED] ?: 0) + (kindCounts[Kind.SUPERSCRIPT] ?: 0) +
            (kindCounts[Kind.SMALL_LEADING] ?: 0) + (kindCounts[Kind.BOLD] ?: 0)
        val usePlain = strongMarkers < 10 && (kindCounts[Kind.PLAIN_LEADING] ?: 0) >= 10
        stats = Stats(strongMarkers, usePlain)
        val headingStyle = elements.filterIsInstance<HeadingEl>().count {
            H_BOOK_CHAPTER.matches(it.text) || H_CHAPTER.matches(it.text)
        }
        val explicitChapters = headingStyle >= 2
        val useDrop = !explicitChapters && (kindCounts[Kind.DROP_CHAPTER] ?: 0) >= 2
        val useNumberHeadings = !explicitChapters && !useDrop
        if (strongMarkers == 0 && !usePlain) {
            throw ImportFailure(
                "Gospel could not find verse numbers in this PDF, so it cannot split the text into verses reliably.",
                listOf(
                    "Verse numbers are recognised as \"chapter:verse\" labels, superscript numbers, or small or bold numbers before each verse.",
                    "If this PDF numbers verses differently, prepare the text as a JSON file (see the README) and import that instead.",
                ),
            )
        }

        // ---- assemble ---------------------------------------------------------------------
        val books = mutableListOf<BookB>()
        var book: BookB? = null
        var chapter: ChapterB? = null
        var verse: VerseB? = null
        var pendingBook: String? = null
        var pendingBookSize = 0f
        var bookHeadingSize = -1f
        val pendingHeading = mutableListOf<String>()
        var inFootnote = false
        var footnoteLines = 0
        var skippedLines = 0
        var inferredChapters = 0
        val defaultName = doc.title ?: fileName.substringBeforeLast('.')
        val pageRight = pages.associate { p -> p.index to (p.lines.filter { abs(it.mainSize - body) < 0.6f }.maxOfOrNull { it.x1 } ?: p.width) }

        fun closeVerse() {
            verse = null
        }

        fun startBook(name: String) {
            val existing = book
            if (existing != null && existing.name.equals(name, ignoreCase = true)) return
            closeVerse()
            var finalName = name
            if (books.any { it.name.equals(name, ignoreCase = true) }) {
                var k = 2
                while (books.any { it.name.equals("$name ($k)", ignoreCase = true) }) k++
                finalName = "$name ($k)"
                issues += ImportIssue(Severity.WARNING, "A second book called \"$name\" was found; it was named \"$finalName\".")
            }
            val b = BookB(finalName)
            books += b
            book = b
            chapter = null
        }

        fun ensureBook(): BookB = book ?: run {
            startBook(pendingBook ?: defaultName)
            if (pendingBook != null) bookHeadingSize = pendingBookSize
            pendingBook = null
            book!!
        }

        /** Starts the pending large heading as a book if it plausibly is one. */
        fun maybeStartPendingBook(firstChapter: Boolean) {
            val pb = pendingBook ?: return
            if (firstChapter || book == null || abs(pendingBookSize - bookHeadingSize) < 0.6f) {
                startBook(pb)
                bookHeadingSize = pendingBookSize
            } else {
                pendingHeading.add(0, pb)
            }
            pendingBook = null
        }

        fun startChapter(number: Int, labelWord: String?) {
            closeVerse()
            val b = ensureBook()
            if (labelWord != null && !labelWord.equals("chapter", ignoreCase = true)) {
                b.chapterLabel = labelWord.replaceFirstChar { it.uppercase() }.removeSuffix(".").let { if (it.equals("ps", true) || it.equals("psalms", true)) "Psalm" else it }
            }
            val dup = b.chapters.firstOrNull { it.number == number }
            if (dup != null) {
                issues += ImportIssue(Severity.WARNING, "Chapter $number of ${b.name} begins a second time; its text continues the first one.")
                chapter = dup
                return
            }
            val c = ChapterB(number)
            b.chapters += c
            chapter = c
            pendingHeading.clear()
        }

        fun appendText(v: VerseB, line: PdfLine, spans: List<PdfSpan>, firstSpanChar: Int) {
            val textParts = StringBuilder()
            spans.forEachIndexed { i, s ->
                val t = if (i == 0) s.text.substring(minOf(firstSpanChar, s.text.length)) else s.text
                if (s.size <= body * 0.86f && t.isNotBlank()) {
                    if (v.marker.isNotEmpty()) v.marker.append(' ')
                    v.marker.append(t.trim())
                } else {
                    textParts.append(t)
                }
            }
            val piece = textParts.toString().trim()
            if (piece.isEmpty()) { v.lastLine = line; return }
            val prev = v.lastLine
            if (v.text.isNotEmpty()) {
                val right = pageRight[line.page] ?: line.x1
                val poeticBreak = prev != null && line.x0 > v.firstX + 3f && prev.x1 < right - body * 2.5f
                while (v.text.isNotEmpty() && v.text.last() == ' ') v.text.setLength(v.text.length - 1)
                val sofar = v.text.toString()
                if (!poeticBreak && Dehyphenator.endsWithBreak(sofar) && piece.firstOrNull()?.isLetter() == true) {
                    // a word broken over two lines ("com- / manded"): joined, keeping the hyphen only in hyphenated words
                    if (!dehyphenator.keepHyphen(sofar, piece)) v.text.setLength(v.text.length - 1)
                } else {
                    v.text.append(if (poeticBreak) "\n" else " ")
                }
            }
            v.text.append(piece)
            v.lastLine = line
        }

        fun preVerseToChapter(c: ChapterB, firstLabel: String): VerseB? {
            if (c.pre.isEmpty()) return null
            val lines = c.pre.toList()
            c.pre.clear()
            if (firstLabel == "2") {
                // The first verse often carries no number of its own (the chapter number stands in for it).
                val v = VerseB("1", pendingHeading.joinToString(" ").ifBlank { null }, lines.first().x0)
                for (l in lines) appendText(v, l, l.spans, 0)
                issues += ImportIssue(Severity.INFO, "Unnumbered text before verse 2 was taken as verse 1.", "${book?.name} ${c.number}")
                return v
            }
            val first = lines.first()
            val titleCandidate = clean(first.text)
            val firstCentered = isCentered(first, pages.first { it.index == first.page })
            var rest = lines
            if (firstCentered && titleCandidate.length in 2..80 && first.mainSize >= body * 0.95f &&
                first.spans.all { it.italic || it.bold } && !isLetterSpaced(titleCandidate)
            ) {
                c.title = titleCandidate
                rest = lines.drop(1)
            }
            val intro = joinIntro(rest)
            if (intro.isNotEmpty() && intro.length <= 4000) c.intro = intro
            else if (intro.isNotEmpty()) skippedLines += rest.size
            return null
        }

        fun startVerse(label: String, chapterFromLabel: Int?, el: TextEl, startSpan: Int, startChar: Int) {
            var c = chapter
            // New book?  A pending large heading becomes a book when a first chapter starts under it.
            if (pendingBook != null) {
                val firstOfNewBook = (chapterFromLabel == 1 || (chapterFromLabel == null && c == null)) && ParsedVerse.numberOf(label) <= 1
                val before = book
                maybeStartPendingBook(firstOfNewBook)
                if (book !== before) c = null
            }
            if (chapterFromLabel != null && (c == null || c.number != chapterFromLabel)) {
                if (c != null && explicitChapters) {
                    issues += ImportIssue(Severity.WARNING, "Verse $chapterFromLabel:$label appears under chapter ${c.number}; a new chapter $chapterFromLabel was started.", book?.name)
                }
                startChapter(chapterFromLabel, null); c = chapter
            }
            if (c == null) {
                startChapter(1, null); c = chapter
                if (!explicitChapters) issues += ImportIssue(Severity.INFO, "No chapter heading before the first verses of ${book?.name}; they were placed in chapter 1.")
            } else if (chapterFromLabel == null && c.verses.isNotEmpty() && ParsedVerse.numberOf(label) == 1 &&
                CollectionValidator.compareLabels(c.verses.last().label, label) >= 0
            ) {
                // Numbering restarted without a chapter heading.
                if (explicitChapters) {
                    issues += ImportIssue(Severity.WARNING, "Verse 1 appears again inside ${book?.name} ${c.number} without a chapter heading.", book?.name)
                }
                startChapter(c.number + 1, null); c = chapter
                inferredChapters++
            }
            val chap = c!!
            preVerseToChapter(chap, label)?.let { chap.verses += it }
            val v = VerseB(label, pendingHeading.joinToString(" ").ifBlank { null }, el.line.spans.getOrNull(startSpan)?.x0 ?: el.line.x0)
            pendingHeading.clear()
            chap.verses += v
            verse = v
            appendText(v, el.line, el.line.spans.drop(startSpan), startChar)
        }

        for (el in elements) {
            when (el) {
                is HeadingEl -> {
                    closeVerse()
                    inFootnote = false
                    val t = el.text
                    val bc = H_BOOK_CHAPTER.find(t)
                    val hc = H_CHAPTER.find(t)
                    val nn = H_NAME_NUMBER.find(t)
                    val num = H_NUMBER.find(t)
                    val size = el.line.mainSize
                    when {
                        bc != null -> {
                            startBook(titleCase(bc.groupValues[1]))
                            pendingBook = null
                            startChapter(bc.groupValues[2].toInt(), null)
                        }
                        hc != null -> {
                            val n = parseNumber(hc.groupValues[2])
                            if (n != null) {
                                maybeStartPendingBook(n == 1)
                                startChapter(n, hc.groupValues[1])
                            }
                        }
                        nn != null && (book?.name?.equals(titleCase(nn.groupValues[1]), true) == true ||
                            pendingBook?.equals(titleCase(nn.groupValues[1]), true) == true) && size > body * 1.05f -> {
                            val name = titleCase(nn.groupValues[1])
                            if (book?.name?.equals(name, true) != true) startBook(name)
                            pendingBook = null
                            startChapter(nn.groupValues[2].toInt(), null)
                        }
                        num != null && useNumberHeadings && size >= body * 1.3f -> {
                            val n = num.groupValues[1].toInt()
                            maybeStartPendingBook(n == 1)
                            startChapter(n, null)
                        }
                        size >= body * 1.3f && t.count { it.isLetter() } >= 2 -> {
                            pendingBook = titleCase(unspace(t))
                            pendingBookSize = size
                            pendingHeading.clear()
                        }
                        else -> if (chapter != null) pendingHeading += t
                    }
                }
                is SmallEl -> {
                    val v = verse
                    val c = chapter
                    when {
                        v != null && !inFootnote && el.gapBefore < body * 2.2f -> {
                            val t = clean(el.line.text)
                            if (v.marker.isEmpty() && v.tags.isEmpty() && el.line.spans.all { it.italic }) v.marker.append(t) else v.tags += t
                        }
                        v == null && c != null && c.verses.isEmpty() && !inFootnote -> c.pre += el.line
                        else -> { inFootnote = true; footnoteLines++ }
                    }
                }
                is TextEl -> {
                    inFootnote = false
                    val active = el.markers.filter { m ->
                        when (m.kind) {
                            Kind.PLAIN_LEADING -> usePlain
                            Kind.DROP_CHAPTER -> useDrop
                            // e.g. "Romans 2:3 TT" in an index, where real verses are labelled "TT 2:3"
                            Kind.LABELED -> (dominantPrefix == null || m.prefix == dominantPrefix).also { if (!it) foreignLabels++ }
                            else -> true
                        }
                    }
                    if (active.isEmpty()) {
                        val v = verse
                        val c = chapter
                        when {
                            v != null && isContinuation(el, v, body) -> appendText(v, el.line, el.line.spans, 0)
                            v == null && c != null && c.verses.isEmpty() -> c.pre += el.line
                            else -> { closeVerse(); skippedLines++ }
                        }
                        continue
                    }
                    // Text before the first marker continues the previous verse.
                    val first = active.first()
                    if (first.spanIndex > 0) {
                        verse?.let { v -> appendText(v, el.line, el.line.spans.take(first.spanIndex), 0) }
                    }
                    active.forEachIndexed { i, m ->
                        val nextSpan = active.getOrNull(i + 1)?.spanIndex ?: el.line.spans.size
                        val segment = TextEl(PdfLine(el.line.page, el.line.spans.take(nextSpan)), el.page, emptyList())
                        when (m.kind) {
                            Kind.DROP_CHAPTER -> {
                                maybeStartPendingBook(m.chapter == 1)
                                startChapter(m.chapter!!, null)
                                startVerse("1", null, segment, m.textSpan, m.textChar)
                            }
                            else -> startVerse(m.label!!, m.chapter, segment, m.textSpan, m.textChar)
                        }
                    }
                }
            }
        }

        // ---- build result -------------------------------------------------------------------
        val parsedBooks = books.mapNotNull { b ->
            val chapters = b.chapters.map { c ->
                if (c.verses.isEmpty() && c.pre.isNotEmpty()) preVerseToChapter(c, "1")
                ParsedChapter(
                    number = c.number,
                    title = c.title,
                    intro = c.intro,
                    verses = c.verses.mapNotNull { v ->
                        val text = v.text.toString().lines().joinToString("\n") { clean(it) }.trim()
                        if (text.isEmpty()) {
                            issues += ImportIssue(Severity.ERROR, "Verse has no text.", "${b.name} ${c.number}:${v.label}")
                        }
                        ParsedVerse(
                            label = v.label,
                            text = text,
                            heading = v.heading,
                            marker = clean(v.marker.toString()).ifBlank { null },
                            tags = v.tags.filter { it.isNotBlank() },
                        )
                    },
                )
            }.filter { it.verses.isNotEmpty() || it.title != null || it.intro != null }
            if (chapters.none { it.verses.isNotEmpty() }) null
            else ParsedBook(name = b.name, abbreviation = abbreviate(b.name), chapterLabel = b.chapterLabel, chapters = chapters)
        }
        if (parsedBooks.sumOf { b -> b.chapters.sumOf { it.verses.size } } < 3) {
            throw ImportFailure(
                "Too little verse structure was found in this PDF to import it reliably.",
                listOf("If the PDF is a Bible text, its verse numbering may not be recognisable; prepare the text as a JSON file instead (see the README)."),
            )
        }
        if (foreignLabels > 0) issues += ImportIssue(Severity.INFO, "$foreignLabels references in another style (for example in an index) were not taken as verses.")
        if (footnoteLines > 0) issues += ImportIssue(Severity.INFO, "$footnoteLines lines of footnotes were left out of the verse text.")
        if (parallelLines > 0) issues += ImportIssue(Severity.INFO, "$parallelLines lines in another script (parallel text) were left out.")
        if (skippedLines > 0) issues += ImportIssue(Severity.INFO, "$skippedLines lines outside the verses (introductions, essays, indexes) were not imported.")
        if (inferredChapters > 0) issues += ImportIssue(Severity.WARNING, "$inferredChapters chapter breaks were inferred because verse numbering restarted at 1 without a chapter heading. Check the chapter numbers.")
        val name = collectionName(doc, pages, body) ?: defaultName
        val meta = ParsedMeta(name = name, abbreviation = abbreviate(name, collection = true), source = fileName)
        return CollectionValidator.validate(ParsedCollection(meta, parsedBooks, issues))
    }

    // ---- verse-number detection ---------------------------------------------------------------
    private fun detect(line: PdfLine, ref: Float): List<Marker> {
        val out = mutableListOf<Marker>()
        val spans = line.spans
        val main = line.mainSize
        if (textSize(line) < ref * 0.88f) return out
        val text = line.text
        LABEL_RE.find(text)?.let { m ->
            val (si, ci) = locate(spans, m.range.last + 1)
            out += Marker(Kind.LABELED, 0, m.groupValues[2].toInt(), m.groupValues[3], si, ci, prefix = m.groupValues[1])
            return out
        }
        val base = line.baseline
        spans.forEachIndexed { i, s ->
            val nm = NUM_RE.matchEntire(s.text) ?: return@forEachIndexed
            val label = nm.groupValues[1]
            val next = spans.getOrNull(i + 1) ?: return@forEachIndexed
            val raised = s.baseline < base - 0.15f * main
            when {
                i == 0 && s.size >= ref * 1.6f && label.all { it.isDigit() } -> out += Marker(Kind.DROP_CHAPTER, i, label.toInt(), null, i + 1, 0)
                s.size <= ref * 0.82f && raised -> out += Marker(Kind.SUPERSCRIPT, i, null, label, i + 1, 0)
                i == 0 && s.size <= ref * 0.86f && next.size >= ref * 0.9f -> out += Marker(Kind.SMALL_LEADING, i, null, label, i + 1, 0)
                s.bold && !next.bold && s.size >= ref * 0.86f && s.size < ref * 1.3f -> out += Marker(Kind.BOLD, i, null, label, i + 1, 0)
            }
        }
        if (out.isEmpty()) {
            PLAIN_RE.find(spans[0].text)?.let { m ->
                out += Marker(Kind.PLAIN_LEADING, 0, null, m.groupValues[1], 0, m.range.last + 1)
            }
        }
        return out
    }

    /** Size of the largest run that carries real text (two or more letters/digits). */
    private fun textSize(l: PdfLine): Float =
        l.spans.filter { s -> s.text.count { it.isLetterOrDigit() } >= 2 }.maxOfOrNull { it.size } ?: l.mainSize

    private fun locate(spans: List<PdfSpan>, charIndex: Int): Pair<Int, Int> {
        var remaining = charIndex
        spans.forEachIndexed { i, s ->
            if (remaining < s.text.length) return i to remaining
            remaining -= s.text.length
        }
        return spans.size to 0
    }

    private fun isHeading(l: PdfLine, p: PdfPage, body: Float, markers: List<Marker>): Boolean {
        if (markers.any { it.kind == Kind.LABELED || it.kind == Kind.SMALL_LEADING || it.kind == Kind.SUPERSCRIPT }) return false
        val text = clean(l.text)
        val letters = text.count { it.isLetter() }
        if (letters < 2 && !H_NUMBER.matches(text)) return false
        if (text.length > 110) return false
        val r = l.mainSize / body
        // a section heading in bold followed by a reference in brackets: "Walking in the Truth (John 8:30–47)"
        val spans = l.spans.filter { it.text.isNotBlank() }
        val boldLead = spans.takeWhile { it.bold }
        if (boldLead.isNotEmpty() && boldLead.size < spans.size && r >= 0.88f && boldLead.sumOf { s -> s.text.count { it.isLetter() } } >= 3 &&
            PAREN_REF.matches(clean(spans.drop(boldLead.size).joinToString("") { it.text }))
        ) return true
        // a short line wholly in bold at text size, without closing punctuation: a section heading in a column
        if (l.allBold && r in 0.88f..1.25f && markers.isEmpty() && text.length <= 70 && text.last() !in ".,;:\u201D\u2019\"" &&
            text.count { it.isLetter() } >= 6
        ) return true
        if (r >= 1.3f) return markers.none { it.kind == Kind.DROP_CHAPTER }
        if (r >= 1.1f && l.allBold) return true
        return l.allBold && r >= 0.88f && text.length <= 90 && isCentered(l, p)
    }

    private fun isCentered(l: PdfLine, p: PdfPage): Boolean {
        val center = (l.x0 + l.x1) / 2f
        return abs(center - p.width / 2f) < p.width * 0.08f && (l.x1 - l.x0) < p.width * 0.8f && l.x0 > p.width * 0.12f
    }

    private fun isContinuation(el: TextEl, v: VerseB, body: Float): Boolean {
        val prev = v.lastLine ?: return true
        if (isCentered(el.line, el.page) && el.line.x0 > v.firstX + el.page.width * 0.15f) return false
        if (prev.page == el.line.page && el.line.baseline - prev.baseline > body * 3.2f) return false
        return true
    }

    // ---- page furniture -------------------------------------------------------------------------
    private fun findFurniture(pages: List<PdfPage>): Set<PdfLine> {
        val out = HashSet<PdfLine>()
        if (pages.isEmpty()) return out
        val keyPages = HashMap<String, MutableSet<Int>>()
        val marginLines = mutableListOf<Pair<String, PdfLine>>()
        val bodyGuess = charWeightedSize(pages.flatMap { it.lines })
        for (p in pages) for (l in p.lines) {
            val inMargin = l.baseline < p.height * 0.09f || l.baseline > p.height * 0.91f
            if (!inMargin) continue
            val t = clean(l.text)
            if (t.matches(Regex("^\\d{1,4}$")) || ROMAN.matches(t) && t.length <= 6) { out += l; continue }
            if (l.mainSize > bodyGuess * 1.1f || H_CHAPTER.matches(t) || H_BOOK_CHAPTER.matches(t)) continue
            val key = t.lowercase().replace(Regex("\\d+"), "#")
            keyPages.getOrPut(key) { HashSet() } += p.index
            marginLines += key to l
        }
        val threshold = maxOf(3, (pages.size * 0.15f).roundToInt())
        for ((key, l) in marginLines) if ((keyPages[key]?.size ?: 0) >= threshold) out += l
        return out
    }

    // ---- scripts --------------------------------------------------------------------------------
    private fun scriptOf(c: Char): Character.UnicodeScript? = try {
        when (val s = Character.UnicodeScript.of(c.code)) {
            Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED, Character.UnicodeScript.UNKNOWN -> null
            else -> s
        }
    } catch (e: Exception) {
        null
    }

    private fun dominantScript(pages: List<PdfPage>): Character.UnicodeScript? {
        val counts = HashMap<Character.UnicodeScript, Int>()
        for (p in pages) for (l in p.lines) for (c in l.text) if (c.isLetter()) scriptOf(c)?.let { counts.merge(it, 1, Int::plus) }
        return counts.maxByOrNull { it.value }?.key
    }

    private fun lineScript(l: PdfLine): Character.UnicodeScript? {
        val counts = HashMap<Character.UnicodeScript, Int>()
        var letters = 0
        for (c in l.text) if (c.isLetter()) { letters++; scriptOf(c)?.let { counts.merge(it, 1, Int::plus) } }
        if (letters < 3) return null
        val top = counts.maxByOrNull { it.value } ?: return null
        return if (top.value >= letters * 0.6f) top.key else null
    }

    // ---- small helpers --------------------------------------------------------------------------
    private fun round05(v: Float) = (v * 2f).roundToInt() / 2f

    private fun charWeightedSize(lines: List<PdfLine>): Float {
        val m = HashMap<Float, Int>()
        for (l in lines) for (s in l.spans) m.merge(round05(s.size), s.text.count { !it.isWhitespace() }, Int::plus)
        return m.maxByOrNull { it.value }?.key ?: 10f
    }

    /** Collapses every kind of space (also no-break and thin spaces left where footnote letters were) to one. */
    private fun clean(s: String) = s.replace(Regex("[\\s\\u00A0\\u2000-\\u200B\\u202F\\u205F\\u3000]+"), " ").trim()

    /** "C H A P T E R" style letter-spacing. */
    private fun isLetterSpaced(s: String): Boolean {
        val tokens = s.split(' ').filter { it.isNotEmpty() }
        return tokens.size >= 4 && tokens.count { it.length == 1 } >= tokens.size * 0.7
    }

    private fun unspace(s: String): String =
        if (isLetterSpaced(s)) s.split(Regex("\\s{2,}")).joinToString(" ") { it.replace(" ", "") } else s

    /** Joins introduction lines into paragraphs: drop caps re-attached, letter-spaced labels dropped. */
    private fun joinIntro(lines: List<PdfLine>): String {
        val paras = mutableListOf<StringBuilder>()
        var dropCap = ""
        var lastSize = -1f
        for (l in lines) {
            val t = clean(l.text)
            if (t.isEmpty() || isLetterSpaced(t)) continue
            if (t.length == 1 && t[0].isUpperCase()) { dropCap = t; continue }
            val size = l.mainSize
            if (paras.isEmpty() || abs(size - lastSize) > 0.3f) paras += StringBuilder() else paras.last().append(' ')
            paras.last().append(dropCap).append(t)
            dropCap = ""
            lastSize = size
        }
        return paras.joinToString("\n\n") { it.toString().trim() }.trim()
    }

    private fun parseNumber(s: String): Int? = s.toIntOrNull() ?: if (ROMAN.matches(s)) romanToInt(s) else null

    private fun romanToInt(s: String): Int {
        val v = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        var total = 0
        var prev = 0
        for (ch in s.lowercase().reversed()) {
            val x = v[ch] ?: 0
            total += if (x < prev) -x else x
            prev = maxOf(prev, x)
        }
        return total
    }

    private fun titleCase(s: String): String {
        val t = clean(s)
        if (t.any { it.isLowerCase() }) return t
        return t.lowercase().split(' ').mapIndexed { i, w ->
            when {
                ROMAN.matches(w) && w.length <= 4 && i == 0 && t.split(' ').size > 1 -> w.uppercase()
                i > 0 && w in SMALL_WORDS -> w
                else -> w.replaceFirstChar { it.uppercase() }.replace(Regex("\\(([a-z])")) { "(" + it.groupValues[1].uppercase() }
            }
        }.joinToString(" ")
    }

    private fun abbreviate(name: String, collection: Boolean = false): String {
        val words = name.split(' ').filter { it.isNotBlank() }
        if (collection) {
            val sig = words.filterNot { it.lowercase() in SMALL_WORDS }.ifEmpty { words }
            return sig.take(4).joinToString("") { it.first().uppercase() }
        }
        val num = words.firstOrNull()?.takeIf { it.all(Char::isDigit) || ROMAN.matches(it) && it.length <= 3 }
        val rest = if (num != null) words.drop(1) else words
        val core = rest.firstOrNull()?.filter { it.isLetter() }?.take(3) ?: name.take(3)
        return listOfNotNull(num, core.replaceFirstChar { it.uppercase() }).joinToString(" ")
    }

    private fun collectionName(doc: PdfDocumentText, pages: List<PdfPage>, body: Float): String? {
        doc.title?.let { return it }
        val first = pages.take(2).flatMap { it.lines }.filter { it.mainSize >= body * 1.5f && it.text.count(Char::isLetter) >= 3 }
        return first.maxByOrNull { it.mainSize }?.let { titleCase(it.text) }
    }
}
