package com.canonlibrary.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Library texts
 * -------------
 * A collection (translation / edition) owns books, which own chapters, which own
 * verses. Nothing assumes a particular canon: book order, chapter numbers and
 * verse labels ("25a", "0a") are whatever the imported text says.
 */

object SourceType {
    const val BUNDLED = "bundled"
    const val JSON = "json"
    const val PDF = "pdf"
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
    /** Chapter number as printed (need not be contiguous, e.g. Psalm 3, 4, 5, 6, 11 …). */
    val number: Int,
    val title: String?,
    val intro: String?,
    val summary: String?,
    val verseCount: Int,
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
    /** Numeric part of the label, e.g. 25 for "25a". */
    val number: Int,
    /** Verse label as printed: "1", "25a", "0a". */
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

/** A verse together with its book and chapter, as returned by search, random and lookups. */
data class VerseWithContext(
    @Embedded val verse: VerseEntity,
    val bookName: String,
    val bookAbbreviation: String?,
    val bookOrdinal: Int,
    val chapterNumber: Int,
    val chapterLabel: String?,
)
