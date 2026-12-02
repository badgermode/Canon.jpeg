package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.ImportFailure
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

private fun unzip(bytes: ByteArray, wanted: (String) -> Boolean): Map<String, ByteArray> {
    val out = HashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val e = zip.nextEntry ?: break
            if (!e.isDirectory && wanted(e.name)) out[e.name] = zip.readBytes()
        }
    }
    return out
}

private fun xml(bytes: ByteArray?): Document? = bytes?.let { Jsoup.parse(TextDecoding.decode(it).text, "", Parser.xmlParser()) }

private val NUMBER = Regex("^\\s*\\[?\\d{1,3}[a-z]?\\]?[.:]?\\s*$")

/** Builds a paragraph's text with its marks. */
private class Para {
    val sb = StringBuilder()
    val marks = ArrayList<InlineMark>()
    var maxSize = 0f
    var boldChars = 0
    var italicChars = 0
    var chars = 0

    fun text(s: String, size: Float, bold: Boolean, italic: Boolean, superscript: Boolean) {
        if (s.isEmpty()) return
        val start = sb.length
        sb.append(s)
        val visible = s.count { !it.isWhitespace() }
        chars += visible
        if (bold) boldChars += visible
        if (italic) italicChars += visible
        if (visible > 0 && size > maxSize) maxSize = size
        if (NUMBER.matches(s) && s.isNotBlank()) {
            when {
                superscript -> marks += InlineMark(start, sb.length, MarkKind.SUPERSCRIPT)
                bold -> marks += InlineMark(start, sb.length, MarkKind.STRONG_NUMBER)
            }
        }
    }

    fun build(level: Int, centered: Boolean, baseSize: Float, listItem: Boolean = false): DocBlock? {
        val raw = sb.toString()
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lead = raw.length - raw.trimStart().length
        val m = marks.map { it.copy(start = (it.start - lead).coerceIn(0, text.length), end = (it.end - lead).coerceIn(0, text.length)) }
        val prominence = if (baseSize > 0 && maxSize > 0) maxSize / baseSize else 1f
        if (level > 0) return DocHeading(text.replace('\n', ' '), level, prominence)
        return DocParagraph(
            text = text,
            lineBroken = '\n' in text,
            marks = m,
            centered = centered,
            prominence = prominence,
            bold = chars > 0 && boldChars >= chars * 0.9,
            italic = chars > 0 && italicChars >= chars * 0.9,
            listItem = listItem,
        )
    }
}

/**
 * Word documents (DOCX, Office Open XML). Heading levels come from paragraph styles
 * (Title, Heading 1–9, outline levels, and styles based on them); runs keep line breaks,
 * tabs and non-breaking hyphens; superscript or bold numbers are marked; footnotes and
 * endnotes are collected; deleted revisions and field instructions are skipped. The
 * document's "creator" property names whoever made the file, not the author of the
 * text, so it is not used as an author.
 */
object DocxExtractor {

    fun extract(bytes: ByteArray, fileName: String, progress: Progress = Progress.NONE): SourceDocument {
        val files = unzip(bytes) { it.startsWith("word/") || it == "docProps/core.xml" }
        val document = xml(files["word/document.xml"]) ?: throw ImportFailure("This Word file has no document part.")
        val styles = xml(files["word/styles.xml"])
        val styleLevel = HashMap<String, Int>()
        var baseSize = 22f
        if (styles != null) {
            styles.selectFirst("w|docDefaults w|rPrDefault w|sz")?.attr("w:val")?.toFloatOrNull()?.let { baseSize = it }
            val byId = styles.select("w|style").associateBy { it.attr("w:styleId") }
            fun level(id: String, depth: Int = 0): Int {
                if (depth > 10) return 0
                val st = byId[id] ?: return 0
                val name = st.selectFirst("w|name")?.attr("w:val")?.lowercase() ?: ""
                Regex("^heading\\s*(\\d)$").find(name)?.let { return it.groupValues[1].toInt() }
                if (name == "title") return 1
                st.selectFirst("w|pPr w|outlineLvl")?.attr("w:val")?.toIntOrNull()?.let { if (it in 0..8) return it + 1 }
                return st.selectFirst("w|basedOn")?.attr("w:val")?.let { level(it, depth + 1) } ?: 0
            }
            for (id in byId.keys) styleLevel[id] = level(id)
            byId.values.firstOrNull { it.attr("w:default") == "1" && it.attr("w:type") == "paragraph" }
                ?.selectFirst("w|rPr w|sz")?.attr("w:val")?.toFloatOrNull()?.let { baseSize = it }
        }
        val notes = LinkedHashMap<String, String>()
        for ((part, prefix) in listOf("word/footnotes.xml" to "fn", "word/endnotes.xml" to "en")) {
            xml(files[part])?.select("w|footnote, w|endnote")?.forEach { n ->
                val type = n.attr("w:type")
                if (type == "separator" || type == "continuationSeparator" || type == "continuationNotice") return@forEach
                val t = n.select("w|p").joinToString(" ") { p -> p.select("w|t").joinToString("") { it.text() } }.trim()
                if (t.isNotEmpty()) notes["$prefix:${n.attr("w:id")}"] = t
            }
        }
        val core = xml(files["docProps/core.xml"])
        val title = core?.selectFirst("dc|title")?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val body = document.selectFirst("w|body") ?: throw ImportFailure("This Word file has no body.")
        val blocks = ArrayList<DocBlock>()
        val all = body.select("w|p")
        var done = 0
        fun paragraph(p: Element) {
            if (++done % 200 == 0) progress.report(done, all.size)
            val pPr = p.selectFirst("> w|pPr")
            val styleId = pPr?.selectFirst("w|pStyle")?.attr("w:val")
            var level = styleId?.let { styleLevel[it] } ?: 0
            pPr?.selectFirst("w|outlineLvl")?.attr("w:val")?.toIntOrNull()?.let { if (it in 0..8) level = it + 1 }
            val centered = pPr?.selectFirst("w|jc")?.attr("w:val") == "center"
            val listItem = pPr?.selectFirst("w|numPr") != null
            val para = Para()
            var inFieldCode = false
            fun run(r: Element) {
                val rPr = r.selectFirst("> w|rPr")
                fun on(tag: String) = rPr?.selectFirst(tag)?.let { it.attr("w:val").let { v -> v.isEmpty() || v == "1" || v == "true" || v == "on" } } ?: false
                val bold = on("w|b")
                val italic = on("w|i")
                val sup = rPr?.selectFirst("w|vertAlign")?.attr("w:val") == "superscript"
                val size = rPr?.selectFirst("w|sz")?.attr("w:val")?.toFloatOrNull() ?: baseSize
                for (c in r.children()) {
                    when (c.normalName()) {
                        "w:fldchar" -> when (c.attr("w:fldCharType")) { "begin" -> inFieldCode = true; "separate", "end" -> inFieldCode = false }
                        "w:t" -> if (!inFieldCode) para.text(c.wholeText(), size, bold, italic, sup)
                        "w:tab", "w:ptab" -> if (!inFieldCode) para.text(" ", size, bold, italic, false)
                        "w:br" -> if (c.attr("w:type") != "page" && c.attr("w:type") != "column") para.text("\n", size, bold, italic, false)
                        "w:cr" -> para.text("\n", size, bold, italic, false)
                        "w:nobreakhyphen" -> para.text("-", size, bold, italic, false)
                        "w:footnotereference" -> notes["fn:${c.attr("w:id")}"]?.let { para.marks += InlineMark(para.sb.length, para.sb.length, MarkKind.NOTE_REF, "fn:${c.attr("w:id")}") }
                        "w:endnotereference" -> notes["en:${c.attr("w:id")}"]?.let { para.marks += InlineMark(para.sb.length, para.sb.length, MarkKind.NOTE_REF, "en:${c.attr("w:id")}") }
                        "w:sym" -> c.attr("w:char").toIntOrNull(16)?.let { code -> if (code in 0x20..0xFFFF && code !in 0xF000..0xF0FF) para.text(code.toChar().toString(), size, bold, italic, sup) }
                    }
                }
            }
            fun inline(e: Element) {
                for (c in e.children()) {
                    when (c.normalName()) {
                        "w:r" -> run(c)
                        "w:del", "w:movefrom", "w:pPr", "w:proofErr", "w:bookmarkStart", "w:bookmarkEnd" -> Unit
                        "w:ppr" -> Unit
                        else -> inline(c) // hyperlinks, insertions, smart tags, simple fields, content controls
                    }
                }
            }
            inline(p)
            para.build(level, centered, baseSize, listItem)?.let { blocks += it }
            if (p.select("w|br").any { it.attr("w:type") == "page" } || pPr?.selectFirst("w|sectPr") != null) blocks += DocBreak()
        }
        fun container(e: Element) {
            for (c in e.children()) {
                when (c.normalName()) {
                    "w:p" -> paragraph(c)
                    "w:tbl" -> c.select("w|tc").forEach { tc -> container(tc) }
                    "w:sdt" -> c.selectFirst("w|sdtContent")?.let { container(it) }
                    "w:customxml", "w:sdtcontent", "w:ins" -> container(c)
                    else -> Unit
                }
            }
        }
        container(body)
        progress.report(all.size, all.size)
        return SourceDocument(DocFormat.DOCX, fileName, metaTitle = title, blocks = blocks, notes = notes)
    }
}

/**
 * OpenDocument text (ODT). Headings come from `text:h` outline levels and Title/Heading
 * styles; `text:s`, tabs and line breaks are rebuilt; superscript and bold numbers are
 * marked; footnotes and endnotes (`text:note`) are collected.
 */
object OdtExtractor {

    fun extract(bytes: ByteArray, fileName: String, progress: Progress = Progress.NONE): SourceDocument {
        val files = unzip(bytes) { it == "content.xml" || it == "styles.xml" || it == "meta.xml" }
        val content = xml(files["content.xml"]) ?: throw ImportFailure("This OpenDocument file has no content part.")
        val styleDocs = listOfNotNull(xml(files["styles.xml"]), content)
        data class Style(val parent: String?, val size: Float?, val bold: Boolean?, val italic: Boolean?, val sup: Boolean?, val center: Boolean?, val name: String)
        val styles = HashMap<String, Style>()
        var baseSize = 12f
        for (d in styleDocs) {
            d.select("style|default-style").firstOrNull { it.attr("style:family") == "paragraph" }?.selectFirst("style|text-properties")?.attr("fo:font-size")?.removeSuffix("pt")?.toFloatOrNull()?.let { baseSize = it }
            for (st in d.select("style|style")) {
                val tp = st.selectFirst("style|text-properties")
                val pp = st.selectFirst("style|paragraph-properties")
                val pos = tp?.attr("style:text-position") ?: ""
                styles[st.attr("style:name")] = Style(
                    parent = st.attr("style:parent-style-name").takeIf { it.isNotEmpty() },
                    size = tp?.attr("fo:font-size")?.removeSuffix("pt")?.toFloatOrNull(),
                    bold = tp?.attr("fo:font-weight")?.takeIf { it.isNotEmpty() }?.let { it == "bold" || (it.toIntOrNull() ?: 400) >= 600 },
                    italic = tp?.attr("fo:font-style")?.takeIf { it.isNotEmpty() }?.let { it == "italic" || it == "oblique" },
                    sup = if (pos.isNotEmpty()) pos.startsWith("super") || (pos.substringBefore(' ').removeSuffix("%").toIntOrNull() ?: 0) > 0 else null,
                    center = pp?.attr("fo:text-align")?.takeIf { it.isNotEmpty() }?.let { it == "center" },
                    name = st.attr("style:display-name").ifEmpty { st.attr("style:name") },
                )
            }
        }
        fun <T> prop(name: String?, get: (Style) -> T?): T? {
            var n = name
            var guard = 0
            while (n != null && guard++ < 12) {
                val st = styles[n] ?: return null
                get(st)?.let { return it }
                n = st.parent
            }
            return null
        }
        fun headingLevel(name: String?): Int {
            var n = name
            var guard = 0
            while (n != null && guard++ < 12) {
                val display = (styles[n]?.name ?: n).replace("_20_", " ").lowercase()
                Regex("^heading\\s*(\\d)$").find(display)?.let { return it.groupValues[1].toInt() }
                if (display == "title") return 1
                n = styles[n]?.parent
            }
            return 0
        }
        val notes = LinkedHashMap<String, String>()
        val blocks = ArrayList<DocBlock>()
        val bodyText = content.selectFirst("office|body office|text") ?: throw ImportFailure("This OpenDocument file has no text body.")
        var noteCount = 0

        fun paragraph(p: Element, level: Int) {
            val para = Para()
            val pStyle = p.attr("text:style-name").ifEmpty { null }
            val center = prop(pStyle) { it.center } ?: false
            fun inline(n: Node, spanStyle: String?) {
                when (n) {
                    is TextNode -> {
                        val st = spanStyle ?: pStyle
                        para.text(n.wholeText.replace(Regex("[\\t\\n\\r ]+"), " "), prop(st) { it.size } ?: baseSize, prop(st) { it.bold } ?: false, prop(st) { it.italic } ?: false, prop(spanStyle) { it.sup } ?: false)
                    }
                    is Element -> when (n.normalName()) {
                        "text:s" -> para.text(" ".repeat(n.attr("text:c").toIntOrNull() ?: 1), baseSize, false, false, false)
                        "text:tab" -> para.text(" ", baseSize, false, false, false)
                        "text:line-break" -> para.text("\n", baseSize, false, false, false)
                        "text:note" -> {
                            val id = "note:${++noteCount}"
                            val body = n.selectFirst("text|note-body")?.select("text|p")?.joinToString(" ") { it.text() }?.trim().orEmpty()
                            if (body.isNotEmpty()) { notes[id] = body; para.marks += InlineMark(para.sb.length, para.sb.length, MarkKind.NOTE_REF, id) }
                        }
                        "text:span" -> n.childNodes().forEach { inline(it, n.attr("text:style-name").ifEmpty { spanStyle }) }
                        "text:soft-page-break", "text:bookmark", "text:bookmark-start", "text:bookmark-end", "office:annotation", "draw:frame" -> Unit
                        else -> n.childNodes().forEach { inline(it, spanStyle) }
                    }
                    else -> Unit
                }
            }
            p.childNodes().forEach { inline(it, null) }
            val lvl = if (level > 0) level else headingLevel(pStyle)
            para.build(lvl, center, baseSize)?.let { blocks += it }
        }
        fun container(e: Element, listItem: Boolean = false) {
            for (c in e.children()) {
                when (c.normalName()) {
                    "text:h" -> paragraph(c, c.attr("text:outline-level").toIntOrNull() ?: 1)
                    "text:p" -> paragraph(c, 0)
                    "text:list" -> container(c, true)
                    "text:list-item", "text:list-header", "text:section", "table:table", "table:table-row", "table:table-cell",
                    "table:table-header-rows", "table:table-rows", "text:index-body" -> container(c, listItem)
                    else -> Unit
                }
            }
        }
        container(bodyText)
        progress.report(1, 1)
        val title = xml(files["meta.xml"])?.selectFirst("dc|title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        return SourceDocument(DocFormat.ODT, fileName, metaTitle = title, blocks = blocks, notes = notes)
    }
}
