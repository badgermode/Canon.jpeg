package com.canonlibrary.app.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.CommentaryEntity
import com.canonlibrary.app.data.db.VERSE_CONTEXT_COLUMNS
import com.canonlibrary.app.data.db.VERSE_CONTEXT_FROM
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.data.db.VerseKey
import com.canonlibrary.app.data.db.VerseWithContext
import com.canonlibrary.app.util.SearchQuery
import kotlinx.coroutines.flow.Flow
import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/** Everything the reader needs to show one chapter. */
data class ChapterContent(
    val collection: CollectionEntity,
    val book: BookEntity,
    val chapter: ChapterEntity,
    val verses: List<VerseEntity>,
    val commentary: List<CommentaryEntity>,
    val previous: ChapterLink?,
    val next: ChapterLink?,
    /** True for the first chapter of a book (the book introduction is shown above it). */
    val isFirstOfBook: Boolean,
)

data class ChapterLink(val bookName: String, val chapterNumber: Int, val title: String)

data class SearchResults(val query: SearchQuery, val verses: List<VerseWithContext>, val total: Int)

class LibraryRepository(private val db: CanonDatabase) {

    private val dao = db.libraryDao()
    private val random: Random = SecureRandom().asKotlinRandom()

    val collections: Flow<List<CollectionEntity>> = dao.observeCollections()

    suspend fun collections(): List<CollectionEntity> = dao.getCollections()
    suspend fun collection(uid: String): CollectionEntity? = dao.getCollectionByUid(uid)
    suspend fun books(collectionId: Long): List<BookEntity> = dao.getBooks(collectionId)
    suspend fun chapters(bookId: Long): List<ChapterEntity> = dao.getChapters(bookId)
    suspend fun verseLabels(chapterId: Long): List<String> = dao.getVerseLabels(chapterId)
    suspend fun verseKeys(chapterId: Long): List<VerseKey> = dao.getVerseKeys(chapterId)
    suspend fun reorderCollections(ids: List<Long>) = dao.reorderCollections(ids)

    /**
     * Finds the best available position in [collection] for a book/chapter/verse that
     * may come from another collection: same book name and chapter number if they exist,
     * otherwise the same book's first chapter, otherwise the collection's first chapter.
     */
    suspend fun resolve(collection: CollectionEntity, bookName: String?, chapter: Int?, verseLabel: String?): ReadingPosition? {
        val books = dao.getBooks(collection.id)
        if (books.isEmpty()) return null
        val book = books.firstOrNull { it.name.equals(bookName, ignoreCase = true) }
        if (book != null) {
            val chapters = dao.getChapters(book.id)
            val ch = chapters.firstOrNull { it.number == chapter } ?: chapters.firstOrNull()
            if (ch != null) {
                val label = verseLabel?.takeIf { ch.number == chapter && it in dao.getVerseLabels(ch.id) }
                return ReadingPosition(collection.uid, book.name, ch.number, label)
            }
        }
        val first = dao.getChapterBySeq(collection.id, 0) ?: return null
        val firstBook = dao.getBook(first.bookId) ?: return null
        return ReadingPosition(collection.uid, firstBook.name, first.number, null)
    }

    suspend fun loadChapter(collection: CollectionEntity, bookName: String, chapterNumber: Int): ChapterContent? {
        val book = dao.getBooks(collection.id).firstOrNull { it.name.equals(bookName, ignoreCase = true) } ?: return null
        val chapter = dao.getChapters(book.id).firstOrNull { it.number == chapterNumber } ?: return null
        return load(collection, book, chapter)
    }

    private suspend fun load(collection: CollectionEntity, book: BookEntity, chapter: ChapterEntity): ChapterContent {
        val prev = neighbour(collection.id, chapter.seq, -1)?.let { link(it) }
        val next = neighbour(collection.id, chapter.seq, +1)?.let { link(it) }
        return ChapterContent(
            collection = collection,
            book = book,
            chapter = chapter,
            verses = dao.getVerses(chapter.id),
            commentary = dao.getCommentary(chapter.id),
            previous = prev,
            next = next,
            isFirstOfBook = chapter.ordinal == 0,
        )
    }

    /**
     * The section before or after [seq]. A heading that only groups the sections under it
     * (no text of its own, e.g. "Book II" above "Chapter 1") is passed over; an empty
     * chapter that stands on its own is not.
     */
    private suspend fun neighbour(collectionId: Long, seq: Int, step: Int): ChapterEntity? {
        var s = seq + step
        while (true) {
            val ch = dao.getChapterBySeq(collectionId, s) ?: return null
            val groupOnly = ch.verseCount == 0 && ch.intro.isNullOrBlank() && ch.summary.isNullOrBlank() &&
                (dao.getChapterBySeq(collectionId, s + 1)?.let { it.bookId == ch.bookId && it.level > ch.level } ?: false)
            if (!groupOnly) return ch
            s += step
        }
    }

    private suspend fun link(ch: ChapterEntity): ChapterLink? {
        val b = dao.getBook(ch.bookId) ?: return null
        return ChapterLink(b.name, ch.number, Refs.section(b, ch))
    }

    /** A uniformly random verse from the whole collection (every verse equally likely). */
    suspend fun randomVerse(collectionId: Long): VerseWithContext? {
        val count = dao.countVerses(collectionId)
        if (count == 0) return null
        return dao.getVerseBySeq(collectionId, random.nextInt(count))
    }

    suspend fun verseBySeq(collectionId: Long, seq: Int): VerseWithContext? = dao.getVerseBySeq(collectionId, seq)

    suspend fun findVerse(collectionId: Long, bookName: String, chapter: Int, label: String): VerseWithContext? =
        dao.findVerse(collectionId, bookName, chapter, label)

    /**
     * All words (and "quoted phrases") must appear; accent-, case- and punctuation-insensitive.
     * [collectionId] null searches every text in the library (in library order).
     */
    suspend fun search(collectionId: Long?, query: SearchQuery, limit: Int = 500): SearchResults {
        if (query.isEmpty) return SearchResults(query, emptyList(), 0)
        val where = StringBuilder(if (collectionId != null) "v.collectionId = ?" else "1")
        val args = mutableListOf<Any>()
        if (collectionId != null) args += collectionId
        for (term in query.terms) {
            where.append(" AND v.searchText LIKE ? ESCAPE '\\'")
            args += "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        }
        val order = if (collectionId != null) "v.seq" else "col.sortOrder, col.id, v.seq"
        val select = "SELECT $VERSE_CONTEXT_COLUMNS $VERSE_CONTEXT_FROM WHERE $where ORDER BY $order LIMIT $limit"
        val verses = dao.searchRaw(SimpleSQLiteQuery(select, args.toTypedArray()))
        val total = if (verses.size < limit) verses.size
        else dao.countRaw(SimpleSQLiteQuery("SELECT COUNT(*) FROM verses v WHERE $where", args.toTypedArray()))
        return SearchResults(query, verses, total)
    }

    suspend fun deleteCollection(id: Long) = dao.deleteCollection(id)
}
