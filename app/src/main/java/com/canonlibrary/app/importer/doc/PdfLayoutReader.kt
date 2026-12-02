package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.pdf.PdfDocumentText
import com.canonlibrary.app.importer.pdf.PageOrder
import com.canonlibrary.app.importer.pdf.PdfLine
import com.canonlibrary.app.importer.pdf.PdfPage
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Turns the positioned lines of a PDF into headings and paragraphs for the structure
 * analyser, for PDFs that are not laid out as verse-numbered Bibles (those are read by
 * the 1.x verse parser, see DocumentImporter).
 *
 *  - Running headers, footers and page numbers are recognised because they repeat in
 *    the page margins ("THE ODES OF SOLOMON.", "- 2 -"), and dropped.
 *  - Lines are grouped into paragraphs by the space between them, changes of size and
 *    indentation; a paragraph that runs on to the next page is joined again.
 *  - Within a paragraph, wrapped prose is joined (line-end hyphens decided from the rest
 *    of the document) and poetry keeps its lines.
 *  - Short lines that stand apart, are centred, larger or bold are passed on with those
 *    signals, so the analyser can recognise headings that use the body font ("Ode 1.").
 *  - Small raised numbers are marked; small text at the foot of a page becomes footnotes.
 */
object PdfLayoutReader {

    private class Block(val page: Int, val lines: MutableList<PdfLine>, var gapBefore: Float, var gapAfter: Float = Float.MAX_VALUE)

    fun read(doc: PdfDocumentText, fileName: String): SourceDocument {
        val pages = doc.pages
        val furniture = furniture(pages)
        val body = charWeightedSize(pages.flatMap { p -> p.lines.filter { it !in furniture } })
        val dehyphenator = Dehyphenator(pages.flatMap { p -> p.lines.filter { it !in furniture }.map { it.text } })
        val leading = leading(pages, furniture, body)
        val warnings = ArrayList<String>()
        val notes = LinkedHashMap<String, String>()
        val out = ArrayList<DocBlock>()
        var pendingProse: DocParagraph? = null
        var pendingEndsFull = false

        fun flushPending() {
            pendingProse?.let { out += it }
            pendingProse = null
        }

        for (p in pages) {
            val lines = PageOrder.titlesFirst(p.lines).filter { it !in furniture && it.text.isNotBlank() }
            if (lines.isEmpty()) continue
            val left = lines.filter { abs(it.mainSize - body) < 0.6f }.map { it.x0 }.let { xs -> if (xs.isEmpty()) lines.minOf { it.x0 } else mode(xs) }
            val right = lines.filter { abs(it.mainSize - body) < 0.6f }.map { it.x1 }.sorted().let { xs -> if (xs.isEmpty()) p.width else xs[(xs.size * 0.9).toInt().coerceAtMost(xs.size - 1)] }
            val textCenter = (left + right) / 2f
            // small text below the last body line: footnotes
            val lastBodyBase = lines.filter { it.mainSize >= body * 0.9f }.maxOfOrNull { it.baseline } ?: Float.MAX_VALUE
            val footLines = lines.filter { it.baseline > lastBodyBase && it.mainSize < body * 0.9f }
            val main = lines - footLines.toSet()

            // ---- group into blocks ----
            val blocks = ArrayList<Block>()
            var prev: PdfLine? = null
            for (l in main) {
                val pr = prev
                val gap = if (pr == null) Float.MAX_VALUE else l.baseline - pr.baseline
                val newBlock = pr == null ||
                    gap > leading * 1.4f || gap < -2f ||
                    abs(l.mainSize - pr.mainSize) > body * 0.15f ||
                    headingLike(l, textCenter, right - left, body) != headingLike(pr, textCenter, right - left, body) ||
                    headingLike(pr, textCenter, right - left, body) ||
                    (l.x0 > left + body * 1.2f && pr.x1 < right - body * 2f && !headingLike(l, textCenter, right - left, body) && l.x0 > pr.x0 + body)
                if (newBlock) {
                    blocks.lastOrNull()?.gapAfter = gap
                    blocks += Block(p.index, mutableListOf(l), gap)
                } else {
                    blocks.last().lines += l
                }
                prev = l
            }

            // ---- footnotes ----
            val footTexts = groupFootnotes(footLines)
            footTexts.forEachIndexed { i, t -> notes["pdf:${p.index}:$i"] = t }

            // ---- blocks to document blocks ----
            blocks.forEachIndexed { bi, b ->
                val first = b.lines.first()
                val text = joinLines(b.lines, left, right, body, dehyphenator)
                val single = b.lines.size <= 2
                val centered = b.lines.all { centered(it, textCenter, right - left) }
                val prominence = b.lines.maxOf { it.mainSize } / body
                val bold = b.lines.all { it.allBold }
                val italic = b.lines.all { l -> l.spans.filter { it.text.isNotBlank() }.all { it.italic } }
                val isolated = b.gapBefore > leading * 1.4f && b.gapAfter > leading * 1.4f
                val para = DocParagraph(
                    text = text.text,
                    lineBroken = text.poetry,
                    marks = text.marks,
                    centered = centered && single,
                    prominence = prominence,
                    bold = bold,
                    italic = italic,
                    isolated = isolated && single,
                    page = b.page,
                )
                val isFirstOnPage = bi == 0
                val isLastOnPage = bi == blocks.lastIndex
                val startsAtMargin = first.x0 <= left + body * 0.6f
                val prose = !text.poetry && !(single && (centered || prominence > 1.15f || bold))
                if (isFirstOnPage && prose && startsAtMargin && pendingProse != null && pendingEndsFull) {
                    // a paragraph continued from the previous page
                    val prevPara = pendingProse!!
                    val joined = if (Dehyphenator.endsWithBreak(prevPara.text)) dehyphenator.join(prevPara.text, para.text) else prevPara.text + " " + para.text
                    val shift = joined.length - para.text.length
                    pendingProse = prevPara.copy(text = joined, marks = prevPara.marks + para.marks.map { it.copy(start = it.start + shift, end = it.end + shift) })
                } else {
                    flushPending()
                    if (prominence >= 1.25f && single) {
                        out += DocHeading(text.text.replace('\n', ' '), 0, prominence, b.page)
                        pendingEndsFull = false
                        return@forEachIndexed
                    }
                    pendingProse = para
                }
                pendingEndsFull = isLastOnPage && prose && b.lines.last().x1 >= right - body * 2.5f
                if (!isLastOnPage) { flushPending() }
            }
            if (footTexts.isNotEmpty()) {
                // attach the page's footnotes to its last paragraph
                val refs = footTexts.indices.map { i -> "pdf:${p.index}:$i" }
                val target = pendingProse
                if (target != null) {
                    pendingProse = target.copy(marks = target.marks + refs.map { InlineMark(target.text.length, target.text.length, MarkKind.NOTE_REF, it) })
                } else {
                    val idx = out.indexOfLast { it is DocParagraph }
                    if (idx >= 0) {
                        val para = out[idx] as DocParagraph
                        out[idx] = para.copy(marks = para.marks + refs.map { InlineMark(para.text.length, para.text.length, MarkKind.NOTE_REF, it) })
                    }
                }
            }
        }
        flushPending()
        if (notes.isNotEmpty()) warnings += "${notes.size} footnotes were found at the foot of pages and attached to the text above them."
        val meta = doc.title?.trim()?.takeIf { usableMetaTitle(it) }
        return SourceDocument(DocFormat.PDF, fileName, metaTitle = meta, blocks = out, notes = notes, warnings = warnings)
    }

    /** PDF metadata titles are often junk: file paths, "Microsoft Word - x.doc", "untitled". */
    fun usableMetaTitle(t: String): Boolean {
        val l = t.lowercase()
        return t.length in 2..150 && !Regex("^[a-z]:\\\\|/|\\\\").containsMatchIn(l) && !Regex("\\.(wpd|docx?|pdf|odt|rtf|txt|indd|qxd|tex)$").containsMatchIn(l) &&
            !l.startsWith("microsoft word") && l !in setOf("untitled", "document", "title", "untitled document")
    }

    private class Joined(val text: String, val poetry: Boolean, val marks: List<InlineMark>)

    private fun joinLines(lines: List<PdfLine>, left: Float, right: Float, body: Float, dehyphenator: Dehyphenator): Joined {
        // prose: lines (but the last) reach the right margin; poetry: short lines of varying length
        val poetry = lines.size >= 2 && lines.dropLast(1).count { it.x1 < right - body * 4f } >= (lines.size - 1) * 0.6f &&
            lines.all { it.x1 - it.x0 < (right - left) * 0.85f }
        val sb = StringBuilder()
        val marks = ArrayList<InlineMark>()
        for (l in lines) {
            val lineText = l.text.trimEnd()
            val lead = lineText.length - lineText.trimStart().length
            val t = lineText.trimStart()
            val offset: Int
            if (sb.isEmpty()) {
                offset = 0
                sb.append(t)
            } else if (poetry) {
                sb.append('\n'); offset = sb.length; sb.append(t)
            } else if (Dehyphenator.endsWithBreak(sb.toString()) && t.firstOrNull()?.isLetter() == true) {
                if (!dehyphenator.keepHyphen(sb.toString(), t)) sb.setLength(sb.length - 1)
                offset = sb.length; sb.append(t)
            } else if (sb.last() == '—' || t.startsWith("—")) {
                offset = sb.length; sb.append(t)
            } else {
                sb.append(' '); offset = sb.length; sb.append(t)
            }
            // raised small numbers in this line
            var pos = 0
            val base = l.baseline
            for (s in l.spans) {
                val start = pos - lead
                pos += s.text.length
                if (s.size <= body * 0.8f && s.text.trim().matches(Regex("^\\d{1,3}[a-z]?$"))) {
                    val raised = base - (s.baseline) > body * 0.12f || s.size <= body * 0.7f
                    if (raised && start >= 0) {
                        val st = offset + start + (s.text.length - s.text.trimStart().length)
                        marks += InlineMark(st, st + s.text.trim().length, MarkKind.SUPERSCRIPT)
                    }
                } else if (s.bold && !l.allBold && s.text.trim().matches(Regex("^\\d{1,3}[a-z]?$")) && start >= 0) {
                    val st = offset + start + (s.text.length - s.text.trimStart().length)
                    marks += InlineMark(st, st + s.text.trim().length, MarkKind.STRONG_NUMBER)
                }
            }
        }
        val text = sb.toString()
        return Joined(text, poetry, marks.filter { it.start >= 0 && it.end <= text.length })
    }

    private fun groupFootnotes(lines: List<PdfLine>): List<String> {
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (l in lines) {
            val t = l.text.trim()
            val startsNote = Regex("^([*†‡§]|\\d{1,3}[.)]?|[a-z][.)])\\s").containsMatchIn(t)
            if (startsNote && cur.isNotEmpty()) { out += cur.toString().trim(); cur = StringBuilder() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(t)
        }
        if (cur.isNotEmpty()) out += cur.toString().trim()
        return out
    }

    private fun headingLike(l: PdfLine, textCenter: Float, textWidth: Float, body: Float): Boolean {
        val t = l.text.trim()
        if (t.length > 90) return false
        return l.mainSize >= body * 1.15f || (l.allBold && t.length <= 80) || centered(l, textCenter, textWidth)
    }

    private fun centered(l: PdfLine, textCenter: Float, textWidth: Float): Boolean {
        val c = (l.x0 + l.x1) / 2f
        return abs(c - textCenter) < textWidth * 0.06f && (l.x1 - l.x0) < textWidth * 0.7f
    }

    private fun leading(pages: List<PdfPage>, furniture: Set<PdfLine>, body: Float): Float {
        val gaps = ArrayList<Float>()
        for (p in pages) {
            var prev: PdfLine? = null
            for (l in p.lines) {
                if (l in furniture) continue
                val pr = prev
                if (pr != null && abs(l.mainSize - body) < 0.6f && abs(pr.mainSize - body) < 0.6f) {
                    val g = l.baseline - pr.baseline
                    if (g > body * 0.8f && g < body * 3f) gaps += g
                }
                prev = l
            }
        }
        if (gaps.isEmpty()) return body * 1.25f
        gaps.sort()
        return gaps[gaps.size / 2]
    }

    /** Lines repeated in the top or bottom margin of many pages, and bare page numbers. */
    fun furniture(pages: List<PdfPage>): Set<PdfLine> {
        val out = HashSet<PdfLine>()
        if (pages.isEmpty()) return out
        val keyPages = HashMap<String, MutableSet<Int>>()
        val marginLines = mutableListOf<Pair<String, PdfLine>>()
        for (p in pages) for (l in p.lines) {
            val inMargin = l.baseline < p.height * 0.09f || l.baseline > p.height * 0.91f
            if (!inMargin) continue
            val t = l.text.replace(Regex("\\s+"), " ").trim()
            if (PAGE_NUMBER.matches(t)) { out += l; continue }
            val key = t.lowercase().replace(Regex("\\d+"), "#")
            keyPages.getOrPut(key) { HashSet() } += p.index
            marginLines += key to l
        }
        val threshold = maxOf(2, (pages.size * 0.15f).roundToInt())
        for ((key, l) in marginLines) if ((keyPages[key]?.size ?: 0) >= threshold) out += l
        return out
    }

    private val PAGE_NUMBER = Regex("^(?:[-–—(\\[]\\s*)?(?:page\\s+)?(?:\\d{1,4}|[ivxlcdm]{1,7})(?:\\s*(?:of|/)\\s*\\d{1,4})?(?:\\s*[-–—)\\]])?$", RegexOption.IGNORE_CASE)

    private fun charWeightedSize(lines: List<PdfLine>): Float {
        val m = HashMap<Float, Int>()
        for (l in lines) for (s in l.spans) m.merge((s.size * 2f).roundToInt() / 2f, s.text.count { !it.isWhitespace() }, Int::plus)
        return m.maxByOrNull { it.value }?.key ?: 10f
    }

    private fun mode(xs: List<Float>): Float =
        xs.groupingBy { (it * 2f).roundToInt() / 2f }.eachCount().maxByOrNull { it.value }!!.key
}
