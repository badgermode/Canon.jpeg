package com.canonlibrary.app.data

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.data.db.VerseWithContext

/**
 * How references are written, for every kind of structure:
 *
 *  - plain numbered chapters and verses:      "Luke 2:10", "Psalm 23" (title)
 *  - titled or named sections, numbered verse: "Odes of Solomon – Ode 1:3"
 *  - unnumbered paragraphs and stanzas:        "Odes of Solomon – Ode 1 – Paragraph 3",
 *                                              "Epistle to Diognetus – Chapter 5 – Paragraph 2"
 *
 * A verse number is only ever shown when the document printed one: unnumbered blocks are
 * referred to by their position ("Paragraph 3"), never by an invented verse number.
 */
object Refs {

    /** Display noun for a section kind ("ode" → "Ode"); null for titled sections. */
    fun noun(kind: String?): String? =
        kind?.trim()?.takeIf { it.isNotEmpty() && it != SectionKind.TITLED }?.replaceFirstChar { it.uppercase() }

    /** Noun for an unnumbered block ("Paragraph", "Stanza"). */
    fun blockNoun(kind: String?): String = when (kind) {
        BlockKind.STANZA -> "Stanza"
        null, "", BlockKind.VERSE, BlockKind.PARAGRAPH -> "Paragraph"
        else -> kind.replaceFirstChar { it.uppercase() }
    }

    /** A printed heading tidied for use as a title: "Ode 1." → "Ode 1". */
    fun cleanHeading(label: String): String = label.trim().trimEnd('.', ':').trim()

    /** Position of an unnumbered block from its internal key ("p3" → "3"). */
    fun blockPosition(key: String): String = key.trimStart('p', 'P')

    /**
     * Short name of a section inside its work, used as the reader's title and inside
     * references: "Romans 8", "Psalm 23", "Ode 1", "Chapter 5", "Introduction".
     */
    fun section(bookName: String, chapterNoun: String?, number: Int, label: String?, kind: String?, numbered: Boolean): String {
        if (kind == SectionKind.TEXT) return bookName
        if (label == null) return if (chapterNoun.isNullOrBlank()) "$bookName $number" else "$chapterNoun $number"
        val noun = noun(kind)
        return if (numbered && noun != null) "$noun $number" else cleanHeading(label)
    }

    fun section(book: BookEntity, ch: ChapterEntity): String =
        section(book.name, book.chapterLabel, ch.number, ch.label, ch.kind, ch.numbered)

    /** True when the section's name stands apart from the work's name (references then use " – "). */
    fun isNamedSection(label: String?): Boolean = label != null

    /** Full reference to a block. */
    fun block(
        bookName: String,
        chapterNoun: String?,
        number: Int,
        sectionLabel: String?,
        sectionKind: String?,
        sectionNumbered: Boolean,
        key: String,
        printedLabel: String?,
        blockKind: String?,
    ): String {
        val unnumbered = printedLabel == null
        if (sectionKind == SectionKind.TEXT) {
            return if (unnumbered) "$bookName – ${blockNoun(blockKind)} ${blockPosition(key)}" else "$bookName $printedLabel"
        }
        return if (!isNamedSection(sectionLabel)) {
            if (unnumbered) "$bookName $number – ${blockNoun(blockKind)} ${blockPosition(key)}" else "$bookName $number:$printedLabel"
        } else {
            val sec = section(bookName, chapterNoun, number, sectionLabel, sectionKind, sectionNumbered)
            if (unnumbered) "$bookName – $sec – ${blockNoun(blockKind)} ${blockPosition(key)}" else "$bookName – $sec:$printedLabel"
        }
    }

    fun block(book: BookEntity, ch: ChapterEntity, v: VerseEntity): String =
        block(book.name, book.chapterLabel, ch.number, ch.label, ch.kind, ch.numbered, v.label, v.printedLabel, v.kind)

    fun block(v: VerseWithContext): String =
        block(v.bookName, v.chapterLabel, v.chapterNumber, v.sectionLabel, v.sectionKind, v.sectionNumbered, v.verse.label, v.verse.printedLabel, v.verse.kind)

    /** Reference stored with a bookmark, note or highlight (works for 1.x rows too). */
    fun annotation(r: VerseRefColumns): String {
        val printed = r.blockLabel ?: r.verseLabel.takeIf { r.blockKind == null }
        val noun = blockNoun(r.blockKind)
        return when {
            r.sectionLabel == null && printed != null -> "${r.bookName} ${r.chapter}:$printed"
            r.sectionLabel == null -> "${r.bookName} ${r.chapter} – $noun ${blockPosition(r.verseLabel)}"
            r.sectionLabel == r.bookName && printed != null -> "${r.bookName} $printed"
            r.sectionLabel == r.bookName -> "${r.bookName} – $noun ${blockPosition(r.verseLabel)}"
            printed != null -> "${r.bookName} – ${r.sectionLabel}:$printed"
            else -> "${r.bookName} – ${r.sectionLabel} – $noun ${blockPosition(r.verseLabel)}"
        }
    }

    /** The annotation snapshot columns that describe a block's structure. */
    fun snapshot(book: BookEntity, ch: ChapterEntity, v: VerseEntity): Triple<String?, String?, String?> = Triple(
        if (isNamedSection(ch.label) || ch.kind == SectionKind.TEXT) section(book, ch) else null,
        v.printedLabel,
        if (v.printedLabel == null) v.kind else null,
    )

    // ---- 1.x helpers, still used for plain chapters ------------------------------------------

    fun chapterTitle(bookName: String, chapterLabel: String?, number: Int): String =
        if (chapterLabel.isNullOrBlank()) "$bookName $number" else "$chapterLabel $number"

    fun verse(bookName: String, chapter: Int, label: String) = "$bookName $chapter:$label"

    fun verse(v: VerseWithContext) = block(v)
}
