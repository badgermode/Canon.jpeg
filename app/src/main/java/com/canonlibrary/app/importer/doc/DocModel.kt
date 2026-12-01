package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.ParsedCollection

/**
 * The common, format-neutral form of an imported document.
 *
 * Every format has its own extractor (PDF layout, EPUB spine, DOCX styles, Markdown
 * headings …), and each produces this model: a sequence of headings and paragraphs in
 * reading order, with the signals the structure analyser needs (heading levels where
 * the format has them, typographic prominence where it does not, raised or bold
 * numbers, footnotes, source pages). Nothing here decides what is a chapter or a
 * verse; that is the analyser's job (see analysis/StructureAnalyzer).
 */
enum class DocFormat(val label: String) {
    PDF("PDF"),
    TXT("Plain text"),
    MARKDOWN("Markdown"),
    HTML("HTML"),
    EPUB("EPUB"),
    DOCX("Word document (DOCX)"),
    DOC("Word 97–2003 document (DOC)"),
    ODT("OpenDocument text (ODT)"),
    RTF("Rich Text Format (RTF)"),
    XML("XML"),
    JSON("JSON"),
}

enum class MarkKind {
    /** A number printed raised (superscript): a verse number or a footnote reference. */
    SUPERSCRIPT,
    /** A number printed in bold or in a smaller size at the start of a verse. */
    STRONG_NUMBER,
    /** A link or reference to a footnote ([InlineMark.noteId]). */
    NOTE_REF,
}

/** A run of a paragraph's text that the source marked out typographically. */
data class InlineMark(val start: Int, val end: Int, val kind: MarkKind, val noteId: String? = null)

sealed interface DocBlock {
    val page: Int?
}

data class DocHeading(
    val text: String,
    /** 1 (most important) … 6, as given by the format; 0 when the format does not say. */
    val level: Int,
    /** Visual weight relative to body text: size ratio, raised for bold or centred. */
    val prominence: Float = 1f,
    override val page: Int? = null,
) : DocBlock

data class DocParagraph(
    /** The text; meaningful line breaks (poetry, addresses) are kept as "\n". */
    val text: String,
    /** True when the line breaks belong to the text (a stanza), not to the layout. */
    val lineBroken: Boolean = false,
    val marks: List<InlineMark> = emptyList(),
    /** Layout signals, used to recognise headings in formats that have no heading markup. */
    val centered: Boolean = false,
    val prominence: Float = 1f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** Stands alone, with clear space above and below (PDF, plain text). */
    val isolated: Boolean = false,
    val listItem: Boolean = false,
    override val page: Int? = null,
) : DocBlock

/** A page, section or scene break in the source. */
data class DocBreak(override val page: Int? = null) : DocBlock

data class SourceDocument(
    val format: DocFormat,
    val fileName: String,
    /** Title from the file's metadata; used only if the document prints no title of its own. */
    val metaTitle: String? = null,
    /** Author from metadata that names the author of the text (EPUB dc:creator, TEI author). */
    val metaAuthor: String? = null,
    val language: String? = null,
    val blocks: List<DocBlock>,
    /** Footnote and endnote texts by id. */
    val notes: Map<String, String> = emptyMap(),
    val warnings: List<String> = emptyList(),
    /**
     * Set when the format already states the verse structure exactly (OSIS and Zefania
     * Bibles, the app's own JSON, Bible PDFs read by the verse-label parser); the
     * analyser then keeps it as it is.
     */
    val preParsed: ParsedCollection? = null,
)

/** Reports progress (done, total; total 0 when unknown) and is the place long work checks for cancellation. */
fun interface Progress {
    fun report(done: Int, total: Int)

    companion object {
        val NONE = Progress { _, _ -> }
    }
}
