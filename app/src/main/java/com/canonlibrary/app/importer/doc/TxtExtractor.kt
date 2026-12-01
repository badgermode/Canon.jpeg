package com.canonlibrary.app.importer.doc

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
        val blocks = blocks(decoded.text)
        val warnings = mutableListOf<String>()
        if (decoded.charset != "UTF-8" && decoded.charset != "US-ASCII") warnings += "Read as ${decoded.charset} text."
        return SourceDocument(DocFormat.TXT, fileName, blocks = blocks, warnings = warnings)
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
            val groups = ArrayList<List<String>>()
            var cur = ArrayList<String>()
            for (raw in lines) {
                val l = raw.trimEnd()
                if (l.isBlank() || linePerParagraph) {
                    if (cur.isNotEmpty()) groups += cur
                    cur = ArrayList()
                    if (linePerParagraph && l.isNotBlank()) groups += listOf(l)
                } else {
                    cur += l
                }
            }
            if (cur.isNotEmpty()) groups += cur
            for (g in groups) out += paragraph(g, wrapWidth, dehyphenator)
        }
        return out
    }

    private val UNDERLINE = Regex("^\\s*(=+|-+|\\*+|~+)\\s*$")

    private fun paragraph(lines: List<String>, wrapWidth: Int, dehyphenator: Dehyphenator): DocBlock {
        // setext-style heading: a line underlined with === or ---
        if (lines.size == 2 && UNDERLINE.matches(lines[1]) && lines[0].trim().length in 1..120) {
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
