package com.canonlibrary.app.importer.pdf

/** Reading order of a page's lines. */
object PageOrder {
    /**
     * Lines in content-stream order (which keeps columns together), except that large titles
     * printed above all other text on the page come first. Some typesetters draw a book's title
     * after its text (the Berean Standard Bible does), which would otherwise make the title look
     * like a heading for the following page.
     */
    fun titlesFirst(lines: List<PdfLine>): List<PdfLine> {
        if (lines.size < 2) return lines
        val sizes = lines.map { it.mainSize }.sorted()
        val median = sizes[sizes.size / 2]
        val big = lines.filter { it.mainSize >= median * 1.6f && it.text.count { c -> c.isLetter() } >= 2 }
        if (big.isEmpty() || big.size > 3) return lines
        val restTop = lines.filter { it !in big }.minOfOrNull { it.baseline } ?: return lines
        val titles = big.filter { it.baseline < restTop }
        if (titles.isEmpty() || lines.indexOf(titles.first()) == 0) return lines
        return titles.sortedBy { it.baseline } + lines.filter { it !in titles }
    }
}
