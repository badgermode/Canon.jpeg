package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.analysis.HeadingPatterns

/**
 * Plain text. The file's encoding is detected (see [TextDecoding]) and every
 * line-break convention accepted. Blank lines separate paragraphs; within a paragraph,
 * lines that were wrapped to a fixed width are joined into running prose, while lines
 * of very different lengths (poetry, addresses, lists) keep their breaks. A short line
 * standing alone is offered to the analyser as a possible heading, with its signals
 * (centred by leading spaces, written in capitals, underlined with === or ---).
 */
object TxtExtractor {

    fun extract(bytes: ByteArray, fileName: String, declaredCharset: String? = null): SourceDocument {
        val decoded = TextDecoding.decode(bytes, declaredCharset)
        val warnings = mutableListOf<String>()
        val (text, removed) = withoutPageFurniture(decoded.text)
        val blocks = blocks(text)
        if (decoded.charset != "UTF-8" && decoded.charset != "US-ASCII") warnings += "Read as ${decoded.charset} text."
        if (removed > 0) warnings += "$removed running headers, footers and page numbers were left out."
        return SourceDocument(DocFormat.TXT, fileName, blocks = blocks, warnings = warnings)
    }

    /**
     * Text converted from a paginated document (pages separated by form feeds) repeats running
     * headers, footers and page numbers on every page. Lines at the top or bottom of the pages
     * that repeat on a quarter of them or more are removed, and the pages are joined so that a
     * paragraph running over a page break stays one paragraph. A repeated line with a number in
     * it ("PSALM 88") counts only when the same number recurs on more than one page, so the
     * headings of a book whose every chapter starts a new page are never taken for furniture.
     */
    fun withoutPageFurniture(text: String): Pair<String, Int> {
        val pages = text.split('\u000C')
        if (pages.size < 4) return text to 0
        val digits = Regex("\\d+")
        fun key(l: String) = l.trim().replace(Regex("\\s+"), " ").replace(digits, "#")
        fun edges(page: String): List<String> {
            val ls = page.split('\n').filter { it.isNotBlank() }
            return (ls.take(2) + ls.takeLast(2)).distinct()
        }
        val pagesOf = HashMap<String, MutableSet<Int>>()
        val valuesOf = HashMap<String, MutableMap<String, MutableSet<Int>>>()
        pages.forEachIndexed { i, pg ->
            for (l in edges(pg)) {
                val k = key(l)
                pagesOf.getOrPut(k) { HashSet() } += i
                valuesOf.getOrPut(k) { HashMap() }.getOrPut(l.trim()) { HashSet() } += i
            }
        }
        val threshold = maxOf(3, (pages.size * 0.25).toInt())
        val furniture = pagesOf.filter { (k, ps) ->
            ps.size >= threshold && k.length <= 80 && when {
                k == "#" || !k.contains('#') -> true // page numbers; repeated titles
                else -> valuesOf[k]!!.values.any { it.size >= 2 } // a running head repeats its value on several pages
            }
        }.keys
        // a running head in capitals that repeats a heading printed elsewhere ("CORE PSALMS" after "Core Psalms")
        val mixedCaseLines = text.split('\n').map { it.trim() }.filter { l -> l.length in 3..60 && l.any { it.isLowerCase() } }.map { it.lowercase() }.toSet()
        fun echoesHeading(l: String): Boolean {
            val t = l.trim()
            val letters = t.filter { it.isLetter() }
            return letters.length >= 3 && letters.all { it.isUpperCase() } && t.lowercase() in mixedCaseLines
        }
        if (furniture.isEmpty()) return text to 0
        var removed = 0
        val cleaned = pages.map { pg ->
            val lines = pg.split('\n').toMutableList()
            fun strip(fromTop: Boolean) {
                var seen = 0
                var i = if (fromTop) 0 else lines.lastIndex
                while (i in lines.indices && seen < 2) {
                    if (lines[i].isBlank()) { if (fromTop) i++ else i--; continue }
                    if (key(lines[i]) in furniture || fromTop && echoesHeading(lines[i])) { lines.removeAt(i); removed++; if (!fromTop) i-- } else break
                    seen++
                }
            }
            strip(fromTop = true)
            strip(fromTop = false)
            lines.joinToString("\n").trim('\n', ' ', '\t')
        }.filter { it.isNotBlank() }
        // a sentence running over the page break continues the paragraph; anything else starts a new one
        val sb = StringBuilder()
        for (page in cleaned) {
            if (sb.isNotEmpty()) {
                val lastLine = sb.substring(sb.lastIndexOf('\n') + 1).trimEnd()
                val continues = lastLine.isNotEmpty() && lastLine.last() !in ".!?:;\u201D\u2019\")" && page.first().isLowerCase()
                sb.append(if (continues) "\n" else "\n\n")
            }
            sb.append(page)
        }
        return sb.toString() to removed
    }

    fun blocks(text: String): List<DocBlock> {
        val pages = text.split('\u000C')
        val out = ArrayList<DocBlock>()
        val allLines = text.split('\n')
        val lengths = allLines.map { it.trimEnd().length }.filter { it > 0 }.sorted()
        val dehyphenator = Dehyphenator(allLines)
        if (lengths.isEmpty()) return out
        // the width the text was wrapped to, if it was wrapped
        val wrapWidth = lengths[(lengths.size * 0.9).toInt().coerceAtMost(lengths.size - 1)]
        val blankLines = allLines.count { it.isBlank() }
        // files with one paragraph per line and no blank lines between them
        val linePerParagraph = blankLines < allLines.size * 0.05 && wrapWidth > 120

        pages.forEachIndexed { pi, pageText ->
            if (pi > 0) out += DocBreak()
            val lines = pageText.split('\n')
            val groups = ArrayList<Group>()
            var cur = ArrayList<String>()
            var ornamentBefore = false
            for (raw in lines) {
                val l = raw.trimEnd()
                // an ornament line ("***") standing alone separates parts of the text; it is not text itself
                val ornament = cur.isEmpty() && ORNAMENT.matches(l)
                // a heading line ("Psalm 5") right after a finished sentence begins a new block even without a blank line
                if (cur.isNotEmpty() && isHeadingLine(l) && cur.last().trimEnd().lastOrNull()?.let { it in ".!?;:\u201D\u2019\")" } == true) {
                    groups += Group(cur, ornamentBefore); ornamentBefore = false
                    cur = ArrayList()
                }
                if (l.isBlank() || linePerParagraph || ornament) {
                    if (cur.isNotEmpty()) { groups += Group(cur, ornamentBefore); ornamentBefore = false }
                    cur = ArrayList()
                    if (ornament) { groups.lastOrNull()?.ornamentAfter = true; ornamentBefore = true }
                    if (linePerParagraph && l.isNotBlank() && !ornament) groups += Group(listOf(l), false)
                } else {
                    cur += l
                }
            }
            if (cur.isNotEmpty()) groups += Group(cur, ornamentBefore)
            for (g in groups) {
                out += (if (g.ornamentBefore && g.ornamentAfter) framed(g.lines) else null) ?: paragraphs(g.lines, wrapWidth, dehyphenator)
            }
        }
        return out
    }

    private fun isHeadingLine(l: String): Boolean {
        val t = l.trim()
        if (t.length > 24) return false
        val m = HeadingPatterns.match(t, allowBare = false) ?: return false
        return m.kind != null && m.title == null
    }

    private class Group(val lines: List<String>, val ornamentBefore: Boolean) {
        var ornamentAfter = false
    }

    private val ORNAMENT = Regex("^\\s*(?:(?:\\*\\s*){3,}|(?:[\u2022\u00B7\u2219]\\s*){3,}|(?:~\\s*){3,}|(?:#\\s*){3,})$")

    /**
     * A few short lines set between two ornaments ("***") are a title, as in a title page or a part
     * title: the leading lines in one case style form the title ("The Marcionite" / "Psalter"),
     * and what follows in another style ("THE FIRST SECTION") is kept as a line of its own.
     */
    private fun framed(lines: List<String>): List<DocBlock>? {
        val ls = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (ls.isEmpty() || ls.size > 4 || ls.any { it.length > 70 }) return null
        fun caps(t: String) = t.any { it.isLetter() } && t.filter { it.isLetter() }.all { it.isUpperCase() }
        val title = ArrayList<String>()
        for ((i, l) in ls.withIndex()) {
            if (i > 0 && (caps(l) != caps(ls[0]) || title.size >= 2)) break
            title += l
        }
        val rest = ls.drop(title.size)
        val out = mutableListOf<DocBlock>(DocParagraph(title.joinToString(" "), isolated = true, centered = true, prominence = 1.4f))
        if (rest.isNotEmpty()) out += DocParagraph(rest.joinToString("\n"), lineBroken = rest.size > 1, isolated = true)
        return out
    }

    private val UNDERLINE = Regex("^\\s*(=+|-+|\\*+|~+)\\s*$")
    /** Only === and --- underline a heading (as in Markdown); a line of *** or ~~~ is an ornament. */
    private val SETEXT = Regex("^\\s*(=+|-+)\\s*$")

    /** A group of lines as one block, or two when its first line is a heading ("Psalm 3", "Chapter 5.") with text below it. */
    private fun paragraphs(lines: List<String>, wrapWidth: Int, dehyphenator: Dehyphenator): List<DocBlock> {
        val content = lines.filterNot { UNDERLINE.matches(it) && lines.size > 1 }
        if (content.size > 1) {
            val first = content[0].trim()
            val m = HeadingPatterns.match(first, allowBare = false)
            if (m != null && m.kind != null && first.length <= 40 && m.title == null) {
                val rest = content.drop(1)
                // a few lines under the heading are its title and subtitle lines, kept apart
                val below = if (rest.size in 2..3) DocParagraph(rest.joinToString("\n") { it.trim() }, lineBroken = true) else paragraph(rest, wrapWidth, dehyphenator)
                return listOf(DocParagraph(first, isolated = true), below)
            }
        }
        return listOf(paragraph(lines, wrapWidth, dehyphenator))
    }

    private fun paragraph(lines: List<String>, wrapWidth: Int, dehyphenator: Dehyphenator): DocBlock {
        // setext-style heading: a line underlined with === or ---
        if (lines.size == 2 && SETEXT.matches(lines[1]) && lines[0].trim().length in 1..120) {
            return DocParagraph(lines[0].trim(), isolated = true, prominence = if ('=' in lines[1]) 1.5f else 1.3f)
        }
        val content = lines.filterNot { UNDERLINE.matches(it) && lines.size > 1 }
        if (content.size == 1) {
            val raw = content[0]
            val t = raw.trim()
            val indent = raw.length - raw.trimStart().length
            val centered = indent >= 8 && indent + t.length <= wrapWidth + 4 && t.length < wrapWidth * 0.75
            val caps = t.any { it.isLetter() } && t.filter { it.isLetter() }.all { it.isUpperCase() } && t.length <= 100
            return DocParagraph(t, centered = centered, isolated = true, prominence = if (caps) 1.25f else 1f)
        }
        val trimmed = content.map { it.trim() }
        val wrapped = content.dropLast(1).count { it.trimEnd().length >= wrapWidth * 0.7 } >= (content.size - 1) * 0.6
        return if (wrapped) {
            DocParagraph(joinWrapped(trimmed, dehyphenator))
        } else {
            DocParagraph(trimmed.joinToString("\n"), lineBroken = true)
        }
    }

    /** Joins lines of wrapped prose; a hyphen at a line end is resolved by [dehyphenator]. */
    fun joinWrapped(lines: List<String>, dehyphenator: Dehyphenator? = null): String {
        val sb = StringBuilder()
        for (l in lines) {
            if (sb.isEmpty()) { sb.append(l); continue }
            val current = sb.toString()
            if (Dehyphenator.endsWithBreak(current) && l.firstOrNull()?.isLetter() == true) {
                val keep = dehyphenator?.keepHyphen(current, l) ?: l.first().isUpperCase()
                if (!keep) sb.setLength(sb.length - 1)
                sb.append(l)
            } else if (sb.last() == '—' || l.startsWith("—")) {
                sb.append(l)
            } else {
                sb.append(' ').append(l)
            }
        }
        return sb.toString()
    }
}
