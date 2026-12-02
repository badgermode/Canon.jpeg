package com.canonlibrary.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Library texts
 * -------------
 * Collection → Work → Section → Content block, stored in the tables "collections",
 * "books", "chapters" and "verses" (names kept from 1.x so existing data and every
 * annotation key stay valid).
 *
 *  - A collection is a translation, edition, anthology or other library item.
 *  - A work (book) is one writing inside it.
 *  - A section (chapter) is any structural division: a numbered chapter, an ode, a
 *    psalm, a homily, a part, or a section known only by its title. Sections can
 *    nest ([ChapterEntity.level]).
 *  - A content block (verse) is a numbered verse, or an unnumbered paragraph or
 *    stanza ([VerseEntity.kind]).
 *
 * Three identifiers are kept apart:
 *  - the internal key used for storage and annotations ([ChapterEntity.number],
 *    [VerseEntity.label]), unique within its parent;
 *  - the visible reference printed in the document ([ChapterEntity.label] /
 *    [VerseEntity.printedLabel]); null when the document prints none, and then no
 *    number is ever shown;
 *  - the display label, derived from both (see Refs).
 *
 * Nothing assumes a particular canon: book order, chapter numbers and verse labels
 * ("25a", "0a") are whatever the imported text says.
 */

object SectionKind {
    const val CHAPTER = "chapter"
    /** A section known only by its title ("Introduction", "To Diognetus"). */
    const val TITLED = "titled"
    /** The whole text of a work that has no divisions of its own. */
    const val TEXT = "text"
}

object BlockKind {
    const val VERSE = "verse"
    const val PARAGRAPH = "paragraph"
    const val STANZA = "stanza"
}

/**
 * Where a collection came from. Imported documents store their format's name in lower case
 * ("pdf", "json", "epub", "docx", "txt" …), so new formats need no schema change.
 */
object SourceType {
    const val BUNDLED = "bundled"
    const val JSON = "json"
    const val PDF = "pdf"
    /**
     * The interlinear Study texts (1.4.0): installed from app/src/main/assets/study, kept out of the
     * Library, the main reader and "all texts" search, and read in the Study reader.
     */
    const val STUDY = "study"
}

@Entity(tableName = "collections", indices = [Index(value = ["uid"], unique = true)])
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable identifier used by bookmarks, notes and highlights. Survives re-imports. */
    val uid: String,
    val name: String,
    val abbreviation: String?,
    val language: String?,
    val edition: String?,
    val description: String?,
    val sourceName: String?,
    val sourceType: String,
    val importedAt: Long,
    val bookCount: Int,
    val chapterCount: Int,
    val verseCount: Int,
    /** Position in the user's own library order (drag and drop); lower comes first. */
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
)

@Entity(tableName = "books", indices = [Index(value = ["collectionId", "ordinal"], unique = true)])
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val collectionId: Long,
    /** Position of the book in its collection (0-based). */
    val ordinal: Int,
    val name: String,
    val abbreviation: String?,
    /** Word used for chapters, e.g. "Chapter" or "Psalm". */
    val chapterLabel: String?,
    val intro: String?,
    val chapterCount: Int,
    val verseCount: Int,
    /** Author or attributed author, only when the document itself states it. */
    val author: String? = null,
)

@Entity(
    tableName = "chapters",
    indices = [Index(value = ["bookId", "ordinal"], unique = true), Index(value = ["collectionId", "seq"], unique = true)],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val collectionId: Long,
    val bookId: Long,
    /** Position within the book (0-based). */
    val ordinal: Int,
    /** Position within the whole collection (0-based), for previous/next chapter. */
    val seq: Int,
    /**
     * Key of the section within its work. For numbered sections the number as printed
     * (need not be contiguous: Psalm 3, 4, 5, 6, 11 …); for sections known only by a
     * title, or numbered ambiguously, an internal sequence ([numbered] is then false).
     */
    val number: Int,
    val title: String?,
    val intro: String?,
    val summary: String?,
    val verseCount: Int,
    /** The section heading as printed ("Ode 1.", "CHAPTER IV", "Introduction"); null for plain numbered chapters. */
    val label: String? = null,
    /** "chapter", "ode", "psalm", "homily", "part", "titled" …; null means a plain chapter. */
    val kind: String? = null,
    /** Depth in the work's hierarchy: 0 for top-level sections, 1 for sections inside them, … */
    @ColumnInfo(defaultValue = "0") val level: Int = 0,
    /** True if [number] is printed in the document; false if it is only an internal sequence. */
    @ColumnInfo(defaultValue = "1") val numbered: Boolean = true,
    /** Page of the source document where the section starts, when known. */
    val page: Int? = null,
)

@Entity(
    tableName = "verses",
    indices = [Index(value = ["collectionId", "seq"], unique = true), Index(value = ["chapterId", "ordinal"], unique = true)],
)
data class VerseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val collectionId: Long,
    val bookId: Long,
    val chapterId: Long,
    /** Position within the whole collection (0-based); used for uniform random choice. */
    val seq: Int,
    /** Position within the chapter (0-based). */
    val ordinal: Int,
    /** Numeric part of the label, e.g. 25 for "25a" (for unnumbered blocks, the position in the section). */
    val number: Int,
    /**
     * Internal key of the block within its section, used by bookmarks, notes and
     * highlights. For numbered verses it is the label as printed ("1", "25a", "0a").
     */
    val label: String,
    val text: String,
    /** Section heading printed before this verse, if any. */
    val heading: String?,
    /** Short apparatus printed after the verse, e.g. "[Lk. 3:1] (A)". */
    val marker: String?,
    /** Newline-separated tags printed under the verse, e.g. "Doctrine: …". */
    val tags: String?,
    /** Normalised text used by search. */
    val searchText: String,
    /** "verse" (numbered), "paragraph" or "stanza". */
    @ColumnInfo(defaultValue = "verse") val kind: String = BlockKind.VERSE,
    /** The verse number as printed, shown to the reader; null for blocks the document does not number. */
    val printedLabel: String? = null,
    /** Page of the source document, when known. */
    val page: Int? = null,
)

@Entity(tableName = "commentary", indices = [Index(value = ["chapterId", "ordinal"])])
data class CommentaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val collectionId: Long,
    val chapterId: Long,
    val ordinal: Int,
    val fromOrdinal: Int,
    val toOrdinal: Int,
    val fromLabel: String,
    val toLabel: String,
    val text: String,
)

/*
 * Personal annotations
 * --------------------
 * Deliberately NOT linked to the text tables by foreign keys. Each annotation
 * stores a stable reference (collection uid + book name + chapter number +
 * verse label) and a snapshot of the reference and verse text, so removing or
 * replacing a collection can never delete or corrupt it. Annotations whose
 * collection is no longer installed are shown as "orphaned" and can be moved
 * to another collection.
 */

data class VerseRefColumns(
    val collectionUid: String,
    val collectionName: String,
    val bookName: String,
    val bookOrdinal: Int,
    val chapter: Int,
    val verseLabel: String,
    /** Position of the verse in its collection when the annotation was made (for sorting). */
    val verseSeq: Int,
    val verseText: String,
    /** The section's display name when it is not a plain numbered chapter ("Ode 1", "Introduction"). */
    val sectionLabel: String? = null,
    /** The block's printed number; null for an unnumbered paragraph or stanza. Null in 1.x rows (then the verse label is printed). */
    val blockLabel: String? = null,
    /** "paragraph" or "stanza" for unnumbered blocks; null for verses. */
    val blockKind: String? = null,
)

@Entity(
    tableName = "bookmarks",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["collectionUid", "bookName", "chapter", "verseLabel"], unique = true),
    ],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    @Embedded val ref: VerseRefColumns,
    val createdAt: Long,
)

@Entity(
    tableName = "notes",
    indices = [Index(value = ["uid"], unique = true), Index(value = ["collectionUid", "bookName", "chapter"])],
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    @Embedded val ref: VerseRefColumns,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "highlights",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["collectionUid", "bookName", "chapter", "verseLabel"], unique = true),
    ],
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    @Embedded val ref: VerseRefColumns,
    /** One of [HighlightColor] keys: olive, amber, brown, blue. */
    val color: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * A collection of the user's own making (1.3.2): a named group of texts from the library, such as
 * "True Testament" holding Evangelion and Letters, listed on the home screen. A text can be in
 * several collections; removing a collection never removes its texts.
 */
@Entity(tableName = "text_groups", indices = [Index(value = ["uid"], unique = true)])
data class TextGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable identifier, used by backups. */
    val uid: String,
    val name: String,
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
    val createdAt: Long,
)

/**
 * A text in a user collection, by the text's stable identifier, so that it stays in the collection
 * when the text is corrected, reinstalled or imported again.
 */
@Entity(
    tableName = "text_group_members",
    primaryKeys = ["groupId", "collectionUid"],
    indices = [Index(value = ["collectionUid"])],
)
data class TextGroupMemberEntity(
    val groupId: Long,
    val collectionUid: String,
    val addedAt: Long,
)

/** A verse together with its book, chapter and collection, as returned by search, random and lookups. */
data class VerseWithContext(
    @Embedded val verse: VerseEntity,
    val bookName: String,
    val bookAbbreviation: String?,
    val bookOrdinal: Int,
    val chapterNumber: Int,
    /** The book's chapter word ("Psalm"), not the section heading. */
    val chapterLabel: String?,
    val sectionLabel: String?,
    val sectionKind: String?,
    val sectionNumbered: Boolean,
    val collectionUid: String,
    val collectionName: String,
)

/*
 * Study texts (schema 4, 1.4.0)
 * -----------------------------
 * The interlinear Hebrew Bible and Greek New Testament are ordinary texts (collections whose
 * sourceType is [SourceType.STUDY]) whose blocks hold the Berean Standard Bible, so search,
 * bookmarks, notes and highlights work on them unchanged. Their original-language words and the
 * Strong's lexicon live in the two tables below. Both are rebuilt from the bundled files whenever a
 * study text is installed again, so nothing personal is stored here.
 */

/** One original-language word of a study block, in reading order. */
@Entity(
    tableName = "study_words",
    indices = [Index(value = ["verseId", "position"], unique = true), Index(value = ["strong"]), Index(value = ["collectionId"])],
)
data class StudyWordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val collectionId: Long,
    /** The block ([VerseEntity.id]) the word belongs to. */
    val verseId: Long,
    /** Position of the word in its block (0-based). */
    val position: Int,
    /** The word as printed in the Hebrew/Aramaic or Greek text. */
    val original: String,
    /** Strong's key: "H7225", "G3056", or a Hebrew particle key such as "Hb" (the prefix be-). */
    val strong: String,
    /** English gloss; multi-word glosses are joined with hyphens ("in-the-beginning"). */
    val gloss: String,
    /** Morphology code: OSHB for Hebrew and Aramaic ("HR/Ncfsa"), MorphGNT style for Greek ("V-3AAI-S--"). */
    val morph: String,
    /** How the gloss was found: "" aligned with the BSB, "l" the word's most common BSB rendering, "r" by rule. */
    val glossKind: String,
    /** Greek lemma (dictionary form) from MorphGNT; null for Hebrew. */
    val lemma: String?,
    /** [original] normalised for search (no accents or vowel points, final letters folded). */
    val searchKey: String,
)

/** A Strong's dictionary entry, with how the BSB renders the word. */
@Entity(tableName = "lexicon")
data class LexiconEntity(
    @PrimaryKey val key: String,
    val lemma: String,
    val transliteration: String,
    val pronunciation: String,
    val origin: String,
    val definition: String,
    /** "father (533); fathers (352); …": the BSB renderings with their counts, most frequent first. */
    val renderings: String,
    /** [lemma] normalised for search. */
    val lemmaKey: String,
    /** [transliteration] normalised for search ("ʼâb" → "ab"). */
    val transliterationKey: String,
)
