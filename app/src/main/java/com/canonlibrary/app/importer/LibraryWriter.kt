package com.canonlibrary.app.importer

import androidx.room.withTransaction
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.CommentaryEntity
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.util.TextNormalizer
import java.util.UUID

/** Writes a reviewed [ParsedCollection] into the library as a new, separate collection. */
class LibraryWriter(private val db: CanonDatabase) {

    private val dao = db.libraryDao()

    /**
     * @param preferredUid stable identifier to use if it is not already taken (for
     *   bundled texts and re-imports, so existing annotations re-attach automatically).
     */
    suspend fun write(
        parsed: ParsedCollection,
        sourceType: String,
        sourceName: String?,
        preferredUid: String?,
        now: Long = System.currentTimeMillis(),
    ): CollectionEntity {
        require(parsed.canImport) { "Collection has blocking errors" }
        return db.withTransaction {
            val existing = dao.getCollections()
            val uids = existing.map { it.uid }.toSet()
            val base = preferredUid?.takeIf { it.isNotBlank() } ?: ("c-" + UUID.randomUUID().toString())
            var uid = base
            var n = 2
            while (uid in uids) uid = "$base~${n++}"

            val names = existing.map { it.name.lowercase() }.toSet()
            var name = parsed.meta.name.trim()
            if (name.lowercase() in names) {
                var k = 2
                while ("$name ($k)".lowercase() in names) k++
                name = "$name ($k)"
            }

            val collection = CollectionEntity(
                uid = uid,
                name = name,
                abbreviation = parsed.meta.abbreviation,
                language = parsed.meta.language,
                edition = parsed.meta.edition,
                description = parsed.meta.description,
                sourceName = sourceName ?: parsed.meta.source,
                sourceType = sourceType,
                importedAt = now,
                bookCount = parsed.books.size,
                chapterCount = parsed.chapterCount,
                verseCount = parsed.verseCount,
                // a new text goes to the end of the user's library order, leaving it untouched
                sortOrder = dao.maxSortOrder() + 1,
            )
            val collectionId = dao.insertCollection(collection)
            writeContent(collectionId, parsed)
            collection.copy(id = collectionId)
        }
    }

    /**
     * Replaces the text of an installed collection with [parsed], in one transaction, keeping the
     * collection itself: its identifier (to which bookmarks, notes, highlights and the reading
     * position refer), the name the user may have given it, and its place in the library order.
     * Used to bring a built-in text up to date when the app ships a corrected revision.
     */
    suspend fun replaceContent(collection: CollectionEntity, parsed: ParsedCollection): CollectionEntity {
        require(parsed.canImport) { "Collection has blocking errors" }
        return db.withTransaction {
            dao.deleteCommentaryOf(collection.id)
            dao.deleteVersesOf(collection.id)
            dao.deleteChaptersOf(collection.id)
            dao.deleteBooksOf(collection.id)
            writeContent(collection.id, parsed)
            val updated = collection.copy(
                abbreviation = parsed.meta.abbreviation ?: collection.abbreviation,
                language = parsed.meta.language ?: collection.language,
                edition = parsed.meta.edition ?: collection.edition,
                description = parsed.meta.description ?: collection.description,
                bookCount = parsed.books.size,
                chapterCount = parsed.chapterCount,
                verseCount = parsed.verseCount,
            )
            dao.updateCollection(updated)
            updated
        }
    }

    /** Inserts the books, chapters, blocks and notes of [parsed] into collection [collectionId]. */
    private suspend fun writeContent(collectionId: Long, parsed: ParsedCollection) {
        var chapterSeq = 0
        var verseSeq = 0
        parsed.books.forEachIndexed { bi, book ->
            val bookId = dao.insertBook(
                BookEntity(
                    collectionId = collectionId,
                    ordinal = bi,
                    name = book.name.trim(),
                    abbreviation = book.abbreviation,
                    chapterLabel = book.chapterLabel,
                    intro = book.intro,
                    chapterCount = book.chapters.size,
                    verseCount = book.chapters.sumOf { it.verses.size },
                    author = book.author?.takeIf { it.isNotBlank() },
                ),
            )
            book.chapters.forEachIndexed { ci, ch ->
                val chapterId = dao.insertChapter(
                    ChapterEntity(
                        collectionId = collectionId,
                        bookId = bookId,
                        ordinal = ci,
                        seq = chapterSeq++,
                        number = ch.number,
                        title = ch.title,
                        intro = ch.intro,
                        summary = ch.summary,
                        verseCount = ch.verses.size,
                        label = ch.label?.takeIf { it.isNotBlank() },
                        kind = ch.kind?.takeIf { it.isNotBlank() },
                        level = ch.level,
                        numbered = ch.numbered,
                        page = ch.page,
                    ),
                )
                val verses = ch.verses.mapIndexed { vi, v ->
                    VerseEntity(
                        collectionId = collectionId,
                        bookId = bookId,
                        chapterId = chapterId,
                        seq = verseSeq++,
                        ordinal = vi,
                        // unnumbered blocks sort by their position
                        number = if (v.printed != null) v.number else vi + 1,
                        label = v.label,
                        text = v.text,
                        heading = v.heading?.takeIf { it.isNotBlank() },
                        marker = v.marker?.takeIf { it.isNotBlank() },
                        tags = v.tags.filter { it.isNotBlank() }.joinToString("\n").ifBlank { null },
                        searchText = TextNormalizer.normalize(v.text),
                        kind = v.kind,
                        printedLabel = v.printed,
                        page = v.page,
                    )
                }
                if (verses.isNotEmpty()) dao.insertVerses(verses)
                val ordinalOf = ch.verses.withIndex().associate { (i, v) -> v.label to i }
                val notes = ch.commentary.mapIndexedNotNull { i, c ->
                    val from = ordinalOf[c.from] ?: return@mapIndexedNotNull null
                    val to = ordinalOf[c.to] ?: return@mapIndexedNotNull null
                    CommentaryEntity(
                        collectionId = collectionId,
                        chapterId = chapterId,
                        ordinal = i,
                        fromOrdinal = minOf(from, to),
                        toOrdinal = maxOf(from, to),
                        fromLabel = c.from,
                        toLabel = c.to,
                        text = c.text,
                    )
                }
                if (notes.isNotEmpty()) dao.insertCommentary(notes)
            }
        }
    }
}
