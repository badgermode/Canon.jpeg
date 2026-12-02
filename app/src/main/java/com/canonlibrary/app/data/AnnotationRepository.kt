package com.canonlibrary.app.data

import androidx.room.withTransaction
import com.canonlibrary.app.data.db.BookmarkEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.HighlightEntity
import com.canonlibrary.app.data.db.NoteEntity
import com.canonlibrary.app.data.db.VerseRefColumns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

enum class HighlightColor(val key: String, val label: String) {
    OLIVE("olive", "Olive"),
    AMBER("amber", "Amber"),
    BROWN("brown", "Brown"),
    BLUE("blue", "Blue");

    companion object {
        fun of(key: String?): HighlightColor? = entries.firstOrNull { it.key == key }
    }
}

/** Annotations of one chapter, keyed by verse label, for the reader. */
data class ChapterAnnotations(
    val bookmarks: Set<String> = emptySet(),
    val highlights: Map<String, HighlightColor> = emptyMap(),
    val notes: Map<String, List<NoteEntity>> = emptyMap(),
)

/** An annotation shown in the Bookmarks / Notes / Highlights lists. */
data class AnnotationItem<T>(val value: T, val ref: VerseRefColumns, val orphaned: Boolean)

data class OrphanGroup(val collectionUid: String, val collectionName: String, val count: Int)

class AnnotationRepository(private val db: CanonDatabase, private val library: LibraryRepository) {

    private val dao = db.annotationDao()

    fun chapterAnnotations(collectionUid: String, bookName: String, chapter: Int): Flow<ChapterAnnotations> =
        combine(
            dao.observeChapterBookmarks(collectionUid, bookName, chapter),
            dao.observeChapterHighlights(collectionUid, bookName, chapter),
            dao.observeChapterNotes(collectionUid, bookName, chapter),
        ) { b, h, n ->
            ChapterAnnotations(
                bookmarks = b.map { it.ref.verseLabel }.toSet(),
                highlights = h.mapNotNull { e -> HighlightColor.of(e.color)?.let { e.ref.verseLabel to it } }.toMap(),
                notes = n.groupBy { it.ref.verseLabel },
            )
        }

    /** Adds the bookmark if absent, removes it if present. Returns true if the verse is now bookmarked. */
    suspend fun toggleBookmark(ref: VerseRefColumns): Boolean = db.withTransaction {
        val existing = dao.findBookmark(ref.collectionUid, ref.bookName, ref.chapter, ref.verseLabel)
        if (existing != null) {
            dao.deleteBookmark(existing.uid)
            false
        } else {
            dao.insertBookmark(BookmarkEntity(uid = newUid(), ref = ref, createdAt = System.currentTimeMillis()))
            true
        }
    }

    suspend fun removeBookmark(uid: String) = dao.deleteBookmark(uid)

    /** Sets (or with null, removes) the verse's highlight colour. */
    suspend fun setHighlight(ref: VerseRefColumns, color: HighlightColor?) = db.withTransaction {
        val existing = dao.findHighlight(ref.collectionUid, ref.bookName, ref.chapter, ref.verseLabel)
        val now = System.currentTimeMillis()
        when {
            color == null -> existing?.let { dao.deleteHighlight(it.uid) }
            existing != null -> dao.upsertHighlight(existing.copy(color = color.key, ref = ref.copy(collectionName = ref.collectionName), updatedAt = now))
            else -> dao.upsertHighlight(HighlightEntity(uid = newUid(), ref = ref, color = color.key, createdAt = now, updatedAt = now))
        }
        Unit
    }

    suspend fun removeHighlight(uid: String) = dao.deleteHighlight(uid)

    /** Creates a note (uid == null) or updates an existing one. Returns the note's uid. */
    suspend fun saveNote(uid: String?, ref: VerseRefColumns, body: String): String {
        val now = System.currentTimeMillis()
        val existing = uid?.let { dao.getNote(it) }
        val note = existing?.copy(body = body, updatedAt = now)
            ?: NoteEntity(uid = uid ?: newUid(), ref = ref, body = body, createdAt = now, updatedAt = now)
        dao.upsertNote(note)
        return note.uid
    }

    suspend fun note(uid: String): NoteEntity? = dao.getNote(uid)

    suspend fun deleteNote(uid: String) = dao.deleteNote(uid)

    // ---- lists, with orphan status ------------------------------------------------
    fun bookmarks(): Flow<List<AnnotationItem<BookmarkEntity>>> =
        combine(dao.observeBookmarks(), library.allCollections) { items, cols ->
            val uids = cols.map { it.uid }.toSet()
            items.map { AnnotationItem(it, it.ref, it.ref.collectionUid !in uids) }
        }

    fun notes(): Flow<List<AnnotationItem<NoteEntity>>> =
        combine(dao.observeNotes(), library.allCollections) { items, cols ->
            val uids = cols.map { it.uid }.toSet()
            items.map { AnnotationItem(it, it.ref, it.ref.collectionUid !in uids) }
        }

    fun highlights(): Flow<List<AnnotationItem<HighlightEntity>>> =
        combine(dao.observeHighlights(), library.allCollections) { items, cols ->
            val uids = cols.map { it.uid }.toSet()
            items.map { AnnotationItem(it, it.ref, it.ref.collectionUid !in uids) }
        }

    /** Annotations whose collection has been removed, grouped by that collection. */
    fun orphanGroups(): Flow<List<OrphanGroup>> =
        combine(dao.observeBookmarks(), dao.observeNotes(), dao.observeHighlights(), library.allCollections) { b, n, h, cols ->
            val uids = cols.map { it.uid }.toSet()
            (b.map { it.ref } + n.map { it.ref } + h.map { it.ref })
                .filter { it.collectionUid !in uids }
                .groupBy { it.collectionUid }
                .map { (uid, refs) -> OrphanGroup(uid, refs.first().collectionName, refs.size) }
                .sortedBy { it.collectionName.lowercase() }
        }

    /**
     * Moves all annotations of a removed collection onto an installed one (for example
     * after importing an updated edition). They then appear in that collection's
     * chapters wherever the same book name, chapter and verse label exist.
     */
    suspend fun moveAnnotations(fromUid: String, to: CollectionEntity) = db.withTransaction {
        dao.moveBookmarks(fromUid, to.uid, to.name)
        dao.moveNotes(fromUid, to.uid, to.name)
        dao.moveHighlights(fromUid, to.uid, to.name)
    }

    /** Moves the annotations of the given books only (used when a text is split into several). */
    suspend fun moveAnnotationsOfBooks(fromUid: String, to: CollectionEntity, books: List<String>) {
        if (books.isEmpty()) return
        db.withTransaction {
            dao.moveBookmarksOfBooks(fromUid, to.uid, to.name, books)
            dao.moveNotesOfBooks(fromUid, to.uid, to.name, books)
            dao.moveHighlightsOfBooks(fromUid, to.uid, to.name, books)
        }
    }

    suspend fun renameCollectionIn(uid: String, name: String) = db.withTransaction {
        dao.renameInBookmarks(uid, name)
        dao.renameInNotes(uid, name)
        dao.renameInHighlights(uid, name)
    }

    private fun newUid() = UUID.randomUUID().toString()
}
