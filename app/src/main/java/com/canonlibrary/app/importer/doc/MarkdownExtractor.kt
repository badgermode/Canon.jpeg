package com.canonlibrary.app.importer.doc

import org.commonmark.ext.footnotes.FootnoteDefinition
import org.commonmark.ext.footnotes.FootnoteReference
import org.commonmark.ext.footnotes.FootnotesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/**
 * Markdown (CommonMark with footnotes). `#` and underlined headings keep their level;
 * paragraphs keep hard line breaks (two trailing spaces or a backslash) as poetic lines;
 * numbered list items keep their numbers (possible verse numbers, judged by the
 * analyser in context); `[^1]` footnotes are collected; bold and `<sup>` numbers are
 * marked.
 */
object MarkdownExtractor {

    fun extract(bytes: ByteArray, fileName: String): SourceDocument {
        val text = TextDecoding.decode(bytes).text
        val parser = Parser.builder().extensions(listOf(FootnotesExtension.create())).build()
        val doc = parser.parse(text) as Document
        val blocks = ArrayList<DocBlock>()
        val notes = LinkedHashMap<String, String>()
        // footnote definitions first, so references can be resolved
        var n: Node? = doc.firstChild
        while (n != null) {
            if (n is FootnoteDefinition) notes["n:" + n.label] = plain(n).trim()
            n = n.next
        }
        walk(doc, blocks, notes, listNumber = null)
        return SourceDocument(DocFormat.MARKDOWN, fileName, blocks = blocks, notes = notes)
    }

    private fun walk(parent: Node, out: MutableList<DocBlock>, notes: Map<String, String>, listNumber: Int?) {
        var node = parent.firstChild
        var itemNo = (parent as? OrderedList)?.markerStartNumber ?: 1
        while (node != null) {
            if (node is ListItem) {
                val number = if (parent is OrderedList) itemNo++ else null
                // only the item's first paragraph carries the number
                var first = true
                var c = node.firstChild
                while (c != null) {
                    one(c, out, notes, if (first && c is Paragraph) number else null)
                    if (c is Paragraph) first = false
                    c = c.next
                }
            } else {
                one(node, out, notes, listNumber)
            }
            node = node.next
        }
    }

    private fun one(node: Node, out: MutableList<DocBlock>, notes: Map<String, String>, listNumber: Int?) {
        when (node) {
            is Heading -> out += DocHeading(inline(node, notes).first.replace('\n', ' ').trim(), node.level)
            is Paragraph -> {
                val (t, marks) = inline(node, notes)
                if (t.isBlank()) return
                if (listNumber != null) {
                    val prefix = "$listNumber. "
                    out += DocParagraph(
                        prefix + t.trim(), lineBroken = '\n' in t.trim(), listItem = true,
                        marks = listOf(InlineMark(0, prefix.length - 2, MarkKind.STRONG_NUMBER)) +
                            marks.map { it.copy(start = it.start + prefix.length, end = it.end + prefix.length) },
                    )
                } else {
                    out += DocParagraph(t.trim(), lineBroken = '\n' in t.trim(), marks = marks)
                }
            }
            is BlockQuote, is BulletList, is OrderedList -> walk(node, out, notes, null)
            is FencedCodeBlock -> node.literal.trimEnd().takeIf { it.isNotBlank() }?.let { out += DocParagraph(it, lineBroken = true) }
            is IndentedCodeBlock -> node.literal.trimEnd().takeIf { it.isNotBlank() }?.let { out += DocParagraph(it, lineBroken = true) }
            is ThematicBreak -> out += DocBreak()
            is HtmlBlock -> out += HtmlExtractor.extract(node.literal.toByteArray(), "inline.html").blocks
            is FootnoteDefinition -> Unit
            else -> walk(node, out, notes, null)
        }
    }

    private fun plain(n: Node): String {
        val sb = StringBuilder()
        fun rec(x: Node) {
            when (x) {
                is Text -> sb.append(x.literal)
                is Code -> sb.append(x.literal)
                is SoftLineBreak -> sb.append(' ')
                is HardLineBreak -> sb.append(' ')
                is Paragraph -> { if (sb.isNotEmpty()) sb.append(' '); var c = x.firstChild; while (c != null) { rec(c); c = c.next } }
                else -> { var c = x.firstChild; while (c != null) { rec(c); c = c.next } }
            }
        }
        rec(n)
        return sb.toString().replace(Regex("\\s+"), " ")
    }

    private val NUMBER = Regex("^\\d{1,3}[a-z]?$")

    private fun inline(p: Node, notes: Map<String, String>): Pair<String, List<InlineMark>> {
        val sb = StringBuilder()
        val marks = ArrayList<InlineMark>()
        var supStart = -1
        fun rec(x: Node) {
            when (x) {
                is Text -> sb.append(x.literal)
                is Code -> sb.append(x.literal)
                is SoftLineBreak -> sb.append(' ')
                is HardLineBreak -> { while (sb.endsWith(" ")) sb.setLength(sb.length - 1); sb.append('\n') }
                is FootnoteReference -> {
                    val id = "n:" + x.label
                    if (id in notes) marks += InlineMark(sb.length, sb.length, MarkKind.NOTE_REF, id)
                }
                is HtmlInline -> {
                    val tag = x.literal.lowercase()
                    when {
                        tag.startsWith("<sup") -> supStart = sb.length
                        tag.startsWith("</sup") && supStart >= 0 -> {
                            if (NUMBER.matches(sb.substring(supStart).trim())) marks += InlineMark(supStart, sb.length, MarkKind.SUPERSCRIPT)
                            supStart = -1
                        }
                        tag.startsWith("<br") -> sb.append('\n')
                    }
                }
                is StrongEmphasis -> {
                    val start = sb.length
                    var c = x.firstChild; while (c != null) { rec(c); c = c.next }
                    if (NUMBER.matches(sb.substring(start).trim())) marks += InlineMark(start, sb.length, MarkKind.STRONG_NUMBER)
                }
                is Emphasis -> { var c = x.firstChild; while (c != null) { rec(c); c = c.next } }
                else -> { var c = x.firstChild; while (c != null) { rec(c); c = c.next } }
            }
        }
        var c = p.firstChild
        while (c != null) { rec(c); c = c.next }
        return sb.toString() to marks
    }
}
