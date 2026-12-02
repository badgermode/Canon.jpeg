package com.canonlibrary.app.importer.doc

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * HTML and XHTML (also used for every EPUB content document).
 *
 * The document is walked in order: h1–h6 become headings with their level; paragraphs,
 * list items, block quotes and table cells become paragraphs; `<br>` and poem/stanza
 * markup keep their line breaks. Inside paragraphs, numbers printed in `<sup>` or bold
 * (or in elements whose class says "verse") are marked as possible verse numbers, and
 * links to footnotes become footnote references whose text is collected separately and
 * removed from the reading flow. Scripts, styles, navigation and forms are ignored.
 */
object HtmlExtractor {

    fun extract(bytes: ByteArray, fileName: String): SourceDocument {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val declared = Regex("charset\\s*=\\s*[\"']?([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
            ?: Regex("encoding\\s*=\\s*[\"']([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
        val text = TextDecoding.decode(bytes, declared).text
        val doc = Jsoup.parse(text)
        val notes = LinkedHashMap<String, String>()
        val blocks = Walker(NoteResolver.within(doc), notes).blocks(doc.body() ?: doc)
        val metaAuthor = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
        return SourceDocument(
            DocFormat.HTML, fileName,
            metaTitle = doc.title().trim().takeIf { it.isNotEmpty() },
            metaAuthor = metaAuthor,
            language = doc.selectFirst("html")?.attr("lang")?.takeIf { it.isNotBlank() },
            blocks = blocks,
            notes = notes,
        )
    }

    /** Finds the element a footnote link points to (across documents for EPUB). */
    fun interface NoteResolver {
        fun resolve(href: String): Element?

        companion object {
            fun within(doc: Document) = NoteResolver { href ->
                val id = href.substringAfter('#', "")
                if (id.isEmpty() || !href.startsWith("#")) null else doc.getElementById(id)
            }
        }
    }

    private val SKIP = setOf("script", "style", "noscript", "nav", "form", "button", "select", "textarea", "head", "svg", "math", "template", "iframe", "object", "audio", "video", "canvas")
    private val BLOCK = setOf(
        "p", "div", "section", "article", "main", "header", "footer", "aside", "blockquote", "li", "ul", "ol", "dl", "dt", "dd",
        "table", "thead", "tbody", "tfoot", "tr", "td", "th", "figure", "figcaption", "pre", "hr", "address", "center",
        "h1", "h2", "h3", "h4", "h5", "h6", "body", "hgroup", "details", "summary", "caption", "fieldset", "legend",
    )
    private val CELLS = setOf("p", "li", "dt", "dd", "td", "th", "figcaption", "pre", "address", "caption", "summary", "legend")
    private val NUMBER = Regex("^\\s*\\[?\\(?\\d{1,3}[a-z]?\\)?\\]?[.:]?\\s*$")

    class Walker(private val resolver: NoteResolver, private val notes: MutableMap<String, String>, private val page: Int? = null) {
        private val out = ArrayList<DocBlock>()
        private val consumed = HashSet<Element>()

        fun blocks(root: Element): List<DocBlock> {
            collectNotes(root)
            walk(root, inPoem = false)
            return out
        }

        /** Footnote definitions referenced from the text are taken out of the reading flow. */
        private fun collectNotes(root: Element) {
            for (a in root.select("a[href]")) {
                if (!isNoteRef(a)) continue
                val target = resolver.resolve(a.attr("href")) ?: continue
                val id = noteId(a.attr("href"))
                if (id !in notes) notes[id] = noteText(target)
                consumed.add(target)
            }
            // containers that hold nothing but the notes (Pandoc's <section class="footnotes">, EPUB endnotes)
            for (sec in root.select("section.footnotes, div.footnotes, aside, section[epub:type], div[epub:type], ol.footnotes")) {
                val type = sec.attr("epub:type") + " " + sec.className() + " " + sec.attr("role")
                if (Regex("foot|end|rear|note", RegexOption.IGNORE_CASE).containsMatchIn(type)) consumed.add(sec)
            }
        }

        private fun isNoteRef(a: Element): Boolean {
            val href = a.attr("href")
            if (!href.contains('#')) return false
            val sig = (a.attr("epub:type") + " " + a.attr("role") + " " + a.className() + " " + a.id()).lowercase()
            if (Regex("noteref|footnote-ref|fnref|footnote|endnote|note-ref").containsMatchIn(sig)) return true
            val inSup = a.parents().any { it.normalName() == "sup" } || a.children().any { it.normalName() == "sup" }
            return inSup && NUMBER.matches(a.text()) || Regex("^\\s*[*†‡§]+\\s*$").matches(a.text())
        }

        private fun noteId(href: String) = "n:" + href.substringAfterLast('/').ifEmpty { href }

        private fun noteText(e: Element): String {
            val copy = e.clone()
            copy.select("a[href]").filter { it.text().trim() in setOf("↩", "↩︎", "↑", "^", "back") || it.attr("role") == "doc-backlink" || it.className().contains("back") }
                .forEach { it.remove() }
            return copy.text().trim().removePrefix("^").trim()
        }

        private fun walk(e: Element, inPoem: Boolean) {
            if (e in consumed) return
            val name = e.normalName()
            if (name in SKIP) return
            if (e.attr("hidden").isNotEmpty() || e.attr("style").replace(" ", "").contains("display:none", ignoreCase = true)) return
            when {
                name.length == 2 && name[0] == 'h' && name[1] in '1'..'6' -> {
                    val (text, _) = inline(e, poem = false)
                    if (text.isNotBlank()) out += DocHeading(text.replace('\n', ' ').trim(), name[1] - '0', page = page)
                }
                name == "hr" -> out += DocBreak(page)
                name == "br" -> Unit
                isStanza(e) -> paragraph(e, poem = true)
                inPoem && !hasBlockChildren(e) && name in setOf("div", "p", "span") -> paragraph(e, poem = true)
                name in CELLS && !hasBlockChildren(e) -> paragraph(e, poem = inPoem || name == "pre")
                !hasBlockChildren(e) && name in BLOCK -> paragraph(e, poem = inPoem)
                else -> {
                    // a container: blocks inside it, and loose inline content between them as paragraphs
                    val pending = ArrayList<Node>()
                    fun flush() {
                        if (pending.isEmpty()) return
                        val holder = Element("p")
                        pending.forEach { holder.appendChild(it.clone()) }
                        pending.clear()
                        paragraph(holder, poem = inPoem || isPoem(e), attrsFrom = e)
                    }
                    for (child in e.childNodes()) {
                        if (child is Element && (child.normalName() in BLOCK || child.normalName() in SKIP)) {
                            flush(); walk(child, inPoem || isPoem(e))
                        } else if (child is Element && child in consumed) {
                            continue
                        } else {
                            pending += child
                        }
                    }
                    flush()
                }
            }
        }

        private fun hasBlockChildren(e: Element) = e.children().any { it.normalName() in BLOCK && it !in consumed }

        /** A group of poem lines: a stanza, or a poem whose lines are not grouped into stanzas. */
        private fun isStanza(e: Element): Boolean {
            val sig = (e.className() + " " + e.attr("epub:type")).lowercase()
            if (Regex("\\b(stanza|lg|linegroup|line-group)\\b").containsMatchIn(sig)) return true
            return isPoem(e) && e.children().none { c -> Regex("\\b(stanza|lg|linegroup|line-group)\\b").containsMatchIn(c.className().lowercase()) } &&
                e.children().none { it.normalName() in setOf("h1", "h2", "h3", "h4", "h5", "h6", "table", "ul", "ol") }
        }

        private fun isPoem(e: Element): Boolean {
            val sig = (e.className() + " " + e.attr("epub:type")).lowercase()
            return Regex("\\b(poem|poetry|stanza|verse-line|lg|linegroup|line-group|song|hymn)\\b").containsMatchIn(sig)
        }

        private fun paragraph(e: Element, poem: Boolean, attrsFrom: Element? = null) {
            val (text, marks) = inline(e, poem)
            val t = text.trim()
            if (t.isEmpty()) return
            val lead = text.length - text.trimStart().length
            val shifted = marks.mapNotNull { m ->
                val s = m.start - lead
                val en = m.end - lead
                if (en < 0 || s > t.length) null else m.copy(start = s.coerceAtLeast(0), end = en.coerceAtMost(t.length))
            }
            val src = attrsFrom ?: e
            val style = (src.attr("style") + " " + e.attr("style")).replace(" ", "").lowercase()
            val cls = (src.className() + " " + e.className()).lowercase()
            val centered = "text-align:center" in style || src.attr("align").equals("center", true) || src.normalName() == "center" ||
                Regex("\\b(center|centre|centered|centred)\\b").containsMatchIn(cls)
            val headingClass = Regex("\\b(title|heading|chapter|chap|section-title|subtitle|head)\\b").containsMatchIn(cls)
            val allBold = e.select("b, strong").let { bs -> bs.isNotEmpty() && bs.joinToString("") { it.text() }.replace(" ", "") == t.replace(" ", "").replace("\n", "") }
            val allItalic = e.select("i, em").let { bs -> bs.isNotEmpty() && bs.joinToString("") { it.text() }.replace(" ", "") == t.replace(" ", "").replace("\n", "") }
            out += DocParagraph(
                text = t,
                lineBroken = '\n' in t,
                marks = shifted,
                centered = centered,
                prominence = if (headingClass) 1.3f else 1f,
                bold = allBold,
                italic = allItalic,
                listItem = e.normalName() == "li",
                page = page,
            )
        }

        /** Text of an element with its marks; `<br>` (and poem lines) become "\n". */
        private fun inline(e: Element, poem: Boolean): Pair<String, List<InlineMark>> {
            val sb = StringBuilder()
            val marks = ArrayList<InlineMark>()
            fun appendText(s: String, pre: Boolean) {
                if (pre) { sb.append(s); return }
                val collapsed = s.replace(Regex("[ \\t\\r\\n\\f]+"), " ")
                if (collapsed == " " && (sb.isEmpty() || sb.last() == ' ' || sb.last() == '\n')) return
                if (collapsed.startsWith(" ") && (sb.isEmpty() || sb.last() == ' ' || sb.last() == '\n')) sb.append(collapsed.drop(1)) else sb.append(collapsed)
            }
            fun rec(n: Node, pre: Boolean) {
                when (n) {
                    is TextNode -> appendText(n.wholeText, pre)
                    is Element -> {
                        if (n in consumed) return
                        val nn = n.normalName()
                        if (nn in SKIP || nn == "img") return
                        if (nn == "br") { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append('\n'); return }
                        if (nn == "a" && isNoteRef(n)) {
                            val id = noteId(n.attr("href"))
                            if (id in notes) { marks += InlineMark(sb.length, sb.length, MarkKind.NOTE_REF, id); return }
                        }
                        val isLine = poem && (nn == "div" || nn == "p" || n.className().contains("line"))
                        if (isLine && sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                        val start = sb.length
                        for (c in n.childNodes()) rec(c, pre || nn == "pre")
                        val txt = sb.substring(start)
                        if (NUMBER.matches(txt) && txt.isNotBlank()) {
                            val cls = n.className().lowercase()
                            when {
                                nn == "sup" -> marks += InlineMark(start, sb.length, MarkKind.SUPERSCRIPT)
                                nn == "b" || nn == "strong" || Regex("vers|vnum|verse-?num|v-?num").containsMatchIn(cls) ->
                                    marks += InlineMark(start, sb.length, MarkKind.STRONG_NUMBER)
                            }
                        }
                        if (isLine && sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    }
                    else -> Unit
                }
            }
            for (c in e.childNodes()) rec(c, e.normalName() == "pre")
            // tidy spaces around line breaks, keeping mark offsets valid
            var text = sb.toString()
            val fixed = ArrayList(marks)
            var i = 0
            while (i < text.length) {
                val nl = text.indexOf('\n', i)
                if (nl < 0) break
                var a = nl
                while (a > 0 && text[a - 1] == ' ') a--
                var b = nl + 1
                while (b < text.length && text[b] == ' ') b++
                if (a != nl || b != nl + 1) {
                    val removedBefore = nl - a
                    val removedAfter = b - nl - 1
                    text = text.substring(0, a) + "\n" + text.substring(b)
                    for (k in fixed.indices) {
                        val m = fixed[k]
                        fun adj(p: Int) = when {
                            p <= a -> p
                            p <= nl -> a
                            p <= b -> a + 1
                            else -> p - removedBefore - removedAfter
                        }
                        fixed[k] = m.copy(start = adj(m.start), end = adj(m.end))
                    }
                    i = a + 1
                } else {
                    i = nl + 1
                }
            }
            return text.trimEnd() to fixed
        }
    }
}
