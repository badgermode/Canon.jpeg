package com.canonlibrary.app.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.CommentaryEntity
import com.canonlibrary.app.data.db.VerseEntity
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

object Refs {
    fun chapterTitle(bookName: String, chapterLabel: String?, number: Int): String =
        if (chapterLabel.isNullOrBlank()) "$bookName $number" else "$chapterLabel $number"

    fun verse(bookName: String, chapter: Int, label: String) = "$bookName $chapter:$label"

    fun verse(v: VerseWithContext) = verse(v.bookName, v.chapterNumber, v.verse.label)
}

class LibraryRepository(private val db: CanonDatabase) {

    private val dao = db.libraryDao()
    private val random: Random = SecureRandom().asKotlinRandom()

    val collections: Flow<List<CollectionEntity>> = dao.observeCollections()

    suspend fun collections(): List<CollectionEntity> = dao.getCollections()
    suspend fun collection(uid: String): CollectionEntity? = dao.getCollectionByUid(uid)
    suspend fun books(collectionId: Long): List<BookEntity> = dao.getBooks(collectionId)
    suspend fun chapters(bookId: Long): List<ChapterEntity> = dao.getChapters(bookId)
    suspend fun verseLabels(chapterId: Long): List<String> = dao.getVerseLabels(chapterId)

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
        val prev = dao.getChapterBySeq(collection.id, chapter.seq - 1)?.let { link(it) }
        val next = dao.getChapterBySeq(collection.id, chapter.seq + 1)?.let { link(it) }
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

    private suspend fun link(ch: ChapterEntity): ChapterLink? {
        val b = dao.getBook(ch.bookId) ?: return null
        return ChapterLink(b.name, ch.number, Refs.chapterTitle(b.name, b.chapterLabel, ch.number))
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

    /** All words (and "quoted phrases") must appear; accent-, case- and punctuation-insensitive. */
    suspend fun search(collectionId: Long, query: SearchQuery, limit: Int = 500): SearchResults {
        if (query.isEmpty) return SearchResults(query, emptyList(), 0)
        val where = StringBuilder("v.collectionId = ?")
        val args = mutableListOf<Any>(collectionId)
        for (term in query.terms) {
            where.append(" AND v.searchText LIKE ? ESCAPE '\\'")
            args += "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        }
        val select = """
            SELECT v.*, b.name AS bookName, b.abbreviation AS bookAbbreviation, b.ordinal AS bookOrdinal,
                   c.number AS chapterNumber, b.chapterLabel AS chapterLabel
            FROM verses v JOIN books b ON b.id = v.bookId JOIN chapters c ON c.id = v.chapterId
            WHERE $where ORDER BY v.seq LIMIT $limit
        """.trimIndent()
        val verses = dao.searchRaw(SimpleSQLiteQuery(select, args.toTypedArray()))
        val total = if (verses.size < limit) verses.size
        else dao.countRaw(SimpleSQLiteQuery("SELECT COUNT(*) FROM verses v WHERE $where", args.toTypedArray()))
        return SearchResults(query, verses, total)
    }

    suspend fun deleteCollection(id: Long) = dao.deleteCollection(id)
}
