package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.importer.CollectionValidator
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.ImportIssue
import com.canonlibrary.app.importer.ParsedBook
import com.canonlibrary.app.importer.ParsedChapter
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.ParsedCommentary
import com.canonlibrary.app.importer.ParsedMeta
import com.canonlibrary.app.importer.ParsedVerse
import com.canonlibrary.app.importer.Severity
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/**
 * XML documents, by vocabulary:
 *
 *  - **OSIS** and **Zefania XML** Bibles state their books, chapters and verses, which are
 *    kept exactly (section titles become headings, notes become footnotes).
 *  - **TEI** texts: `div`s with their `head`s (or their type and number) give the
 *    hierarchy; `p`, `ab` and `seg` are paragraphs, `lg`/`l` stanzas and lines, `note`s
 *    footnotes, `pb` page numbers; `n` attributes on verse-like elements are verse numbers.
 *    The author and title in the TEI header are used.
 *  - Any other XML is read generically: heading-like elements become headings, elements
 *    with text become paragraphs.
 */
object XmlExtractor {

    fun extract(bytes: ByteArray, fileName: String, progress: Progress = Progress.NONE): SourceDocument {
        val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val declared = Regex("encoding\\s*=\\s*[\"']([A-Za-z0-9_.-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
        val text = TextDecoding.decode(bytes, declared).text
        val doc = Jsoup.parse(text, "", Parser.xmlParser())
        val root = doc.children().firstOrNull() ?: throw ImportFailure("This XML file is empty.")
        progress.report(0, 0)
        return when (root.normalName().substringAfter(':')) {
            "osis" -> osis(root, fileName)
            "xmlbible", "x" -> if (root.normalName().contains("xmlbible")) zefania(root, fileName) else generic(root, fileName)
            "tei", "tei.2", "teicorpus" -> tei(root, fileName)
            "html" -> HtmlExtractor.extract(bytes, fileName)
            else -> generic(root, fileName)
        }
    }

    // ---- OSIS ---------------------------------------------------------------------------------

    private fun osis(root: Element, fileName: String): SourceDocument {
        val work = root.selectFirst("osisText")
        val title = root.selectFirst("header work title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: work?.attr("osisIDWork")?.takeIf { it.isNotEmpty() } ?: fileName.substringBeforeLast('.')
        data class V(val label: String, val sb: StringBuilder = StringBuilder(), var heading: String? = null, val notes: MutableList<String> = mutableListOf())
        class C(val number: Int) { val verses = ArrayList<V>() }
        class B(val id: String, var name: String) { val chapters = ArrayList<C>() }
        val books = ArrayList<B>()
        var book: B? = null
        var chapter: C? = null
        var verse: V? = null
        var pendingHeading: String? = null
        var inVerse = false

        fun startBook(id: String, name: String?) {
            book = B(id, name ?: OsisBooks.name(id)).also { books += it }
            chapter = null; verse = null
        }
        fun startChapter(osisId: String) {
            val n = osisId.substringAfterLast('.').toIntOrNull() ?: ((chapter?.number ?: 0) + 1)
            if (book == null) startBook(osisId.substringBefore('.'), null)
            chapter = C(n).also { book!!.chapters += it }
            verse = null
        }
        fun startVerse(osisId: String) {
            val parts = osisId.split(' ').first().split('.')
            val bookId = parts.getOrNull(0) ?: ""
            if (book == null || (bookId.isNotEmpty() && book!!.id != bookId && parts.size >= 3)) startBook(bookId, null)
            val ch = parts.getOrNull(1)?.toIntOrNull()
            if (chapter == null || (ch != null && chapter!!.number != ch)) { if (ch != null) startChapter("$bookId.$ch") else startChapter("$bookId.1") }
            verse = V(parts.getOrNull(2) ?: ((chapter!!.verses.size + 1).toString())).also { it.heading = pendingHeading; pendingHeading = null; chapter!!.verses += it }
        }
        fun walk(n: Node) {
            when (n) {
                is TextNode -> if (inVerse || verse != null && inVerse) verse?.sb?.append(n.wholeText)
                is Element -> when (n.normalName().substringAfter(':')) {
                    "header" -> Unit
                    "div" -> {
                        if (n.attr("type") == "book") startBook(n.attr("osisID").ifEmpty { n.attr("sID") }, n.children().firstOrNull { it.normalName() == "title" }?.text()?.trim())
                        n.childNodes().forEach { walk(it) }
                    }
                    "chapter" -> {
                        if (n.hasAttr("eID")) { inVerse = false; return }
                        startChapter(n.attr("osisID").ifEmpty { n.attr("sID") })
                        n.childNodes().forEach { walk(it) }
                    }
                    "verse" -> {
                        if (n.hasAttr("eID") && !n.hasAttr("osisID")) { inVerse = false; return }
                        startVerse(n.attr("osisID").ifEmpty { n.attr("sID") })
                        inVerse = true
                        if (n.childNodeSize() > 0) { n.childNodes().forEach { walk(it) }; inVerse = n.hasAttr("sID") }
                    }
                    "title" -> {
                        val t = n.text().trim()
                        if (t.isNotEmpty() && book != null && book!!.chapters.isNotEmpty()) pendingHeading = t
                    }
                    "note" -> n.text().trim().takeIf { it.isNotEmpty() }?.let { verse?.notes?.add(it) }
                    "lb", "l" -> { if (verse != null && inVerse) verse!!.sb.append('\n'); n.childNodes().forEach { walk(it) } }
                    else -> n.childNodes().forEach { walk(it) }
                }
                else -> Unit
            }
        }
        (work ?: root).childNodes().forEach { walk(it) }
        val parsedBooks = books.filter { b -> b.chapters.any { it.verses.isNotEmpty() } }.map { b ->
            ParsedBook(name = b.name, abbreviation = b.id.takeIf { it.isNotEmpty() }, chapters = b.chapters.map { c ->
                val verses = c.verses.mapNotNull { v ->
                    val t = v.sb.toString().replace(Regex("[ \\t]+"), " ").replace(Regex(" ?\\n ?"), "\n").trim().replace(Regex("\\n{2,}"), "\n")
                    if (t.isEmpty()) null else ParsedVerse(v.label, t, heading = v.heading)
                }
                ParsedChapter(c.number, verses = verses, commentary = c.verses.flatMap { v -> v.notes.map { ParsedCommentary(v.label, v.label, it) } })
            })
        }
        if (parsedBooks.isEmpty()) throw ImportFailure("No verses were found in this OSIS file.")
        val parsed = CollectionValidator.validate(ParsedCollection(ParsedMeta(name = title, source = fileName), parsedBooks))
        return SourceDocument(DocFormat.XML, fileName, metaTitle = title, blocks = emptyList(), preParsed = parsed)
    }

    // ---- Zefania ---------------------------------------------------------------------------------

    private fun zefania(root: Element, fileName: String): SourceDocument {
        val title = root.selectFirst("INFORMATION title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: root.attr("biblename").takeIf { it.isNotEmpty() } ?: fileName.substringBeforeLast('.')
        val books = root.children().filter { it.normalName() == "biblebook" }.map { b ->
            val number = b.attr("bnumber").toIntOrNull()
            val name = b.attr("bname").ifEmpty { b.attr("bsname") }.ifEmpty { number?.let { OsisBooks.byNumber(it) } ?: "Book ${number ?: "?"}" }
            ParsedBook(name = name, abbreviation = b.attr("bsname").ifEmpty { null }, chapters = b.children().filter { it.normalName() == "chapter" }.mapIndexed { ci, c ->
                var heading: String? = null
                val verses = ArrayList<ParsedVerse>()
                val notes = ArrayList<ParsedCommentary>()
                for (el in c.children()) {
                    when (el.normalName()) {
                        "caption" -> heading = el.text().trim().ifEmpty { null }
                        "vers" -> {
                            val label = el.attr("vnumber").ifEmpty { (verses.size + 1).toString() }
                            el.select("NOTE, note").forEach { nt -> nt.text().trim().takeIf { it.isNotEmpty() }?.let { notes += ParsedCommentary(label, label, it) }; nt.remove() }
                            el.select("BR, br").forEach { it.replaceWith(TextNode("\n")) }
                            val t = el.wholeText().replace(Regex("[ \\t]+"), " ").replace(Regex(" ?\\n ?"), "\n").trim()
                            if (t.isNotEmpty()) verses += ParsedVerse(label, t, heading = heading)
                            heading = null
                        }
                    }
                }
                ParsedChapter(c.attr("cnumber").toIntOrNull() ?: (ci + 1), verses = verses, commentary = notes)
            })
        }.filter { b -> b.chapters.any { it.verses.isNotEmpty() } }
        if (books.isEmpty()) throw ImportFailure("No verses were found in this Zefania file.")
        val parsed = CollectionValidator.validate(ParsedCollection(ParsedMeta(name = title, source = fileName), books))
        return SourceDocument(DocFormat.XML, fileName, metaTitle = title, blocks = emptyList(), preParsed = parsed)
    }

    // ---- TEI ---------------------------------------------------------------------------------------

    private fun tei(root: Element, fileName: String): SourceDocument {
        val header = root.selectFirst("teiHeader")
        val title = header?.selectFirst("fileDesc titleStmt title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val author = header?.selectFirst("fileDesc titleStmt author")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val text = root.selectFirst("text") ?: root
        val blocks = ArrayList<DocBlock>()
        val notes = LinkedHashMap<String, String>()
        var page: Int? = null
        var noteNo = 0

        fun inline(e: Element, marks: MutableList<InlineMark>, sb: StringBuilder) {
            for (n in e.childNodes()) {
                when (n) {
                    is TextNode -> sb.append(n.wholeText.replace(Regex("\\s+"), " "))
                    is Element -> when (n.normalName()) {
                        "note" -> {
                            val id = "tei:${++noteNo}"
                            notes[id] = n.text().trim()
                            marks += InlineMark(sb.length, sb.length, MarkKind.NOTE_REF, id)
                        }
                        "lb" -> sb.append(' ')
                        "pb" -> n.attr("n").toIntOrNull()?.let { page = it }
                        "hi" -> {
                            val start = sb.length
                            inline(n, marks, sb)
                            val rend = n.attr("rend").lowercase()
                            if (("sup" in rend || "super" in rend) && sb.substring(start).trim().matches(Regex("\\d{1,3}"))) marks += InlineMark(start, sb.length, MarkKind.SUPERSCRIPT)
                        }
                        "milestone", "anchor" -> {
                            if (n.attr("unit") == "verse" && n.attr("n").isNotEmpty()) {
                                val label = n.attr("n")
                                if (sb.isNotEmpty() && !sb.endsWith(" ")) sb.append(' ')
                                marks += InlineMark(sb.length, sb.length + label.length, MarkKind.STRONG_NUMBER)
                                sb.append(label).append(' ')
                            }
                        }
                        "seg" -> {
                            if (n.attr("type").contains("verse") && n.attr("n").isNotEmpty()) {
                                val label = n.attr("n")
                                if (sb.isNotEmpty() && !sb.endsWith(" ")) sb.append(' ')
                                marks += InlineMark(sb.length, sb.length + label.length, MarkKind.STRONG_NUMBER)
                                sb.append(label).append(' ')
                            }
                            inline(n, marks, sb)
                        }
                        else -> inline(n, marks, sb)
                    }
                    else -> Unit
                }
            }
        }
        fun para(e: Element, verseLabel: String? = null) {
            val sb = StringBuilder()
            val marks = ArrayList<InlineMark>()
            if (verseLabel != null) { marks += InlineMark(0, verseLabel.length, MarkKind.STRONG_NUMBER); sb.append(verseLabel).append(' ') }
            inline(e, marks, sb)
            val t = sb.toString().trim()
            if (t.isNotEmpty()) blocks += DocParagraph(t, marks = marks.filter { it.end <= t.length }, page = page)
        }
        fun stanza(lines: List<Element>) {
            val t = lines.joinToString("\n") { l ->
                val sb = StringBuilder(); inline(l, ArrayList(), sb); sb.toString().trim()
            }.trim()
            if (t.isNotEmpty()) blocks += DocParagraph(t, lineBroken = true, page = page)
        }
        fun walk(e: Element, depth: Int) {
            val loose = ArrayList<Element>()
            fun flushLines() { if (loose.isNotEmpty()) { stanza(loose.toList()); loose.clear() } }
            for (c in e.children()) {
                val n = c.normalName()
                if (n != "l") flushLines()
                when (n) {
                    "teiheader", "fw", "facsimile" -> Unit
                    "front", "body", "back", "group", "text" -> walk(c, depth)
                    "div", "div0", "div1", "div2", "div3", "div4", "div5", "div6", "div7" -> {
                        val head = c.children().firstOrNull { it.normalName() == "head" }
                        val headText = head?.text()?.trim()?.takeIf { it.isNotEmpty() }
                            ?: listOf(c.attr("type"), c.attr("n")).filter { it.isNotBlank() }.takeIf { it.size == 2 }
                                ?.let { (t, num) -> t.replaceFirstChar { it.uppercase() } + " " + num }
                        if (headText != null) blocks += DocHeading(headText, (depth + 1).coerceAtMost(6), page = page)
                        walk(c, depth + 1)
                    }
                    "head" -> if (e.normalName().startsWith("div") && e.children().firstOrNull() === c) Unit else c.text().trim().takeIf { it.isNotEmpty() }?.let { blocks += DocHeading(it, (depth + 1).coerceAtMost(6), page = page) }
                    "p", "ab" -> para(c, c.attr("n").takeIf { n == "ab" && it.matches(Regex("\\d{1,3}[a-z]?")) })
                    "lg" -> if (c.children().any { it.normalName() == "lg" }) walk(c, depth) else stanza(c.children().filter { it.normalName() == "l" })
                    "l" -> loose.add(c)
                    "pb" -> c.attr("n").toIntOrNull()?.let { page = it }
                    "note" -> c.text().trim().takeIf { it.isNotEmpty() }?.let { notes["tei:${++noteNo}"] = it }
                    "list" -> c.children().filter { it.normalName() == "item" }.forEach { para(it) }
                    "quote", "sp", "floatingtext", "argument", "epigraph", "opener", "closer", "trailer", "docTitle", "titlepage", "titlePage" -> walk(c, depth)
                    else -> if (c.children().isEmpty()) para(c) else walk(c, depth)
                }
            }
            flushLines()
        }
        walk(text, 0)
        if (blocks.isEmpty()) throw ImportFailure("No text was found in this TEI file.")
        return SourceDocument(DocFormat.XML, fileName, metaTitle = title, metaAuthor = author,
            language = root.attr("xml:lang").ifEmpty { null }, blocks = blocks, notes = notes)
    }

    // ---- any other XML ----------------------------------------------------------------------------

    private val HEADING_NAMES = Regex("^(head|heading|title|h[1-6]|caption|chapter-?title|section-?title)$", RegexOption.IGNORE_CASE)

    private fun generic(root: Element, fileName: String): SourceDocument {
        val blocks = ArrayList<DocBlock>()
        fun walk(e: Element, depth: Int) {
            val hasText = e.textNodes().any { it.text().isNotBlank() }
            val local = e.normalName().substringAfter(':')
            when {
                HEADING_NAMES.matches(local) && e.text().length <= 160 -> blocks += DocHeading(e.text().trim(), depth.coerceIn(1, 6))
                hasText -> e.text().trim().takeIf { it.isNotEmpty() }?.let { blocks += DocParagraph(it) }
                else -> e.children().forEach { walk(it, depth + 1) }
            }
        }
        walk(root, 0)
        if (blocks.none { it is DocParagraph }) {
            throw ImportFailure("This XML file holds no readable text, or uses a structure Gospel does not know.",
                listOf("Supported XML: TEI, OSIS and Zefania XML Bibles, XHTML, or any XML whose elements contain the text."))
        }
        return SourceDocument(DocFormat.XML, fileName, blocks = blocks, warnings = listOf("Read as generic XML: check the structure carefully."))
    }
}

/** OSIS book identifiers and the conventional Protestant order (for Zefania book numbers). */
object OsisBooks {
    private val IDS = listOf(
        "Gen" to "Genesis", "Exod" to "Exodus", "Lev" to "Leviticus", "Num" to "Numbers", "Deut" to "Deuteronomy", "Josh" to "Joshua",
        "Judg" to "Judges", "Ruth" to "Ruth", "1Sam" to "1 Samuel", "2Sam" to "2 Samuel", "1Kgs" to "1 Kings", "2Kgs" to "2 Kings",
        "1Chr" to "1 Chronicles", "2Chr" to "2 Chronicles", "Ezra" to "Ezra", "Neh" to "Nehemiah", "Esth" to "Esther", "Job" to "Job",
        "Ps" to "Psalms", "Prov" to "Proverbs", "Eccl" to "Ecclesiastes", "Song" to "Song of Solomon", "Isa" to "Isaiah", "Jer" to "Jeremiah",
        "Lam" to "Lamentations", "Ezek" to "Ezekiel", "Dan" to "Daniel", "Hos" to "Hosea", "Joel" to "Joel", "Amos" to "Amos",
        "Obad" to "Obadiah", "Jonah" to "Jonah", "Mic" to "Micah", "Nah" to "Nahum", "Hab" to "Habakkuk", "Zeph" to "Zephaniah",
        "Hag" to "Haggai", "Zech" to "Zechariah", "Mal" to "Malachi", "Matt" to "Matthew", "Mark" to "Mark", "Luke" to "Luke",
        "John" to "John", "Acts" to "Acts", "Rom" to "Romans", "1Cor" to "1 Corinthians", "2Cor" to "2 Corinthians", "Gal" to "Galatians",
        "Eph" to "Ephesians", "Phil" to "Philippians", "Col" to "Colossians", "1Thess" to "1 Thessalonians", "2Thess" to "2 Thessalonians",
        "1Tim" to "1 Timothy", "2Tim" to "2 Timothy", "Titus" to "Titus", "Phlm" to "Philemon", "Heb" to "Hebrews", "Jas" to "James",
        "1Pet" to "1 Peter", "2Pet" to "2 Peter", "1John" to "1 John", "2John" to "2 John", "3John" to "3 John", "Jude" to "Jude", "Rev" to "Revelation",
        "Tob" to "Tobit", "Jdt" to "Judith", "AddEsth" to "Additions to Esther", "Wis" to "Wisdom", "Sir" to "Sirach", "Bar" to "Baruch",
        "1Macc" to "1 Maccabees", "2Macc" to "2 Maccabees", "PrMan" to "Prayer of Manasseh", "1Esd" to "1 Esdras", "2Esd" to "2 Esdras",
    )
    private val byId = IDS.toMap()

    fun name(id: String): String = byId[id] ?: id
    fun byNumber(n: Int): String? = IDS.getOrNull(n - 1)?.second
}
