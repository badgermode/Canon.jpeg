package com.canonlibrary.app.data

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.CollectionEntity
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

    /** Internal key of a psalm's title (the Study texts, 1.4.0), named "Title" rather than by position. */
    const val TITLE_KEY = "title"

    /** An unnumbered block named inside its section: "Paragraph 3", "Stanza 2", or "Title" for a psalm title. */
    fun unnumberedName(kind: String?, key: String): String =
        if (key == TITLE_KEY) "Title" else "${blockNoun(kind)} ${blockPosition(key)}"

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
            return if (unnumbered) "$bookName – ${unnumberedName(blockKind, key)}" else "$bookName $printedLabel"
        }
        return if (!isNamedSection(sectionLabel)) {
            if (unnumbered) "$bookName $number – ${unnumberedName(blockKind, key)}" else "$bookName $number:$printedLabel"
        } else {
            val sec = section(bookName, chapterNoun, number, sectionLabel, sectionKind, sectionNumbered)
            if (unnumbered) "$bookName – $sec – ${unnumberedName(blockKind, key)}" else "$bookName – $sec:$printedLabel"
        }
    }

    fun block(book: BookEntity, ch: ChapterEntity, v: VerseEntity): String =
        block(book.name, book.chapterLabel, ch.number, ch.label, ch.kind, ch.numbered, v.label, v.printedLabel, v.kind)

    fun block(v: VerseWithContext): String =
        block(v.bookName, v.chapterLabel, v.chapterNumber, v.sectionLabel, v.sectionKind, v.sectionNumbered, v.verse.label, v.verse.printedLabel, v.verse.kind)

    /** Reference stored with a bookmark, note or highlight (works for 1.x rows too). */
    fun annotation(r: VerseRefColumns): String {
        val printed = r.blockLabel ?: r.verseLabel.takeIf { r.blockKind == null }
        val name = unnumberedName(r.blockKind, r.verseLabel)
        return when {
            r.sectionLabel == null && printed != null -> "${r.bookName} ${r.chapter}:$printed"
            r.sectionLabel == null -> "${r.bookName} ${r.chapter} – $name"
            r.sectionLabel == r.bookName && printed != null -> "${r.bookName} $printed"
            r.sectionLabel == r.bookName -> "${r.bookName} – $name"
            printed != null -> "${r.bookName} – ${r.sectionLabel}:$printed"
            else -> "${r.bookName} – ${r.sectionLabel} – $name"
        }
    }

    /**
     * A section named with its work where the section's own name does not include it:
     * "Romans 8" and "Psalm 23" stay as they are, "Ode 1" becomes "Odes of Solomon – Ode 1".
     */
    fun sectionReference(book: BookEntity, ch: ChapterEntity): String =
        if (ch.label == null || ch.kind == SectionKind.TEXT) section(book, ch) else "${book.name} – ${section(book, ch)}"

    /** What a section is called in running text: "chapter", "psalm", "ode", "section". */
    fun sectionWord(book: BookEntity, ch: ChapterEntity): String {
        val kind = ch.kind
        return when {
            kind == null -> (book.chapterLabel ?: "chapter").lowercase()
            kind == SectionKind.TITLED -> "section"
            kind == SectionKind.TEXT -> "text"
            else -> kind.lowercase()
        }
    }

    /** A block named inside its section, for footnote and note lists: "v. 3", "Paragraph 2", "Stanza 4". */
    fun blockName(v: VerseEntity): String = v.printedLabel?.let { "v. $it" } ?: unnumberedName(v.kind, v.label)

    /** The stored reference for a bookmark, note or highlight made in the reader. */
    fun ref(collection: CollectionEntity, book: BookEntity, ch: ChapterEntity, v: VerseEntity): VerseRefColumns {
        val (section, block, kind) = snapshot(book, ch, v)
        return VerseRefColumns(
            collectionUid = collection.uid, collectionName = collection.name, bookName = book.name, bookOrdinal = book.ordinal,
            chapter = ch.number, verseLabel = v.label, verseSeq = v.seq, verseText = v.text,
            sectionLabel = section, blockLabel = block, blockKind = kind,
        )
    }

    /** The stored reference for a block found by a library query (search, note editor). */
    fun ref(collectionUid: String, collectionName: String, v: VerseWithContext): VerseRefColumns {
        val named = isNamedSection(v.sectionLabel) || v.sectionKind == SectionKind.TEXT
        return VerseRefColumns(
            collectionUid = collectionUid, collectionName = collectionName, bookName = v.bookName, bookOrdinal = v.bookOrdinal,
            chapter = v.chapterNumber, verseLabel = v.verse.label, verseSeq = v.verse.seq, verseText = v.verse.text,
            sectionLabel = if (named) section(v.bookName, v.chapterLabel, v.chapterNumber, v.sectionLabel, v.sectionKind, v.sectionNumbered) else null,
            blockLabel = v.verse.printedLabel,
            blockKind = if (v.verse.printedLabel == null) v.verse.kind else null,
        )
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
