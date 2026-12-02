package com.canonlibrary.app.data

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.CommentaryEntity
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.data.db.VERSE_CONTEXT_COLUMNS
import com.canonlibrary.app.data.db.VERSE_CONTEXT_FROM
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.data.db.VerseKey
import com.canonlibrary.app.data.db.VerseWithContext
import com.canonlibrary.app.util.SearchQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.SecureRandom
import java.text.Collator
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
    /** Names of the headings this section is nested under, outermost first ("Book II"). */
    val ancestors: List<String> = emptyList(),
    /** For a heading without text of its own: the sections it groups. */
    val children: List<ChapterLink> = emptyList(),
)

data class ChapterLink(val bookName: String, val chapterNumber: Int, val title: String)

/** The library in a chosen order. CUSTOM is the stored drag-and-drop order; the others only change the view. */
fun List<CollectionEntity>.sortedFor(sort: LibrarySort): List<CollectionEntity> = when (sort) {
    LibrarySort.CUSTOM -> sortedWith(compareBy<CollectionEntity>({ it.sortOrder }, { it.name.lowercase() }, { it.importedAt }))
    LibrarySort.ALPHABETICAL -> {
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        sortedWith { a, b -> collator.compare(a.name, b.name).takeIf { it != 0 } ?: a.importedAt.compareTo(b.importedAt) }
    }
    LibrarySort.RECENT -> sortedWith(compareByDescending<CollectionEntity> { it.importedAt }.thenBy { it.sortOrder })
}

data class SearchResults(val query: SearchQuery, val verses: List<VerseWithContext>, val total: Int)

class LibraryRepository(private val db: CanonDatabase) {

    private val dao = db.libraryDao()
    private val random: Random = SecureRandom().asKotlinRandom()

    /**
     * The library: every installed text except the Study texts (1.4.0), which are read only in Study and
     * so stay out of the Library, the main reader, its pickers and "all texts" search.
     */
    val collections: Flow<List<CollectionEntity>> = dao.observeCollections().map { cols -> cols.filter { it.sourceType != SourceType.STUDY } }

    suspend fun collections(): List<CollectionEntity> = dao.getCollections().filter { it.sourceType != SourceType.STUDY }

    /** Every installed text, the Study texts included (an annotation on one of them is not orphaned). */
    val allCollections: Flow<List<CollectionEntity>> = dao.observeCollections()
    suspend fun collection(uid: String): CollectionEntity? = dao.getCollectionByUid(uid)
    suspend fun books(collectionId: Long): List<BookEntity> = dao.getBooks(collectionId)
    suspend fun chapters(bookId: Long): List<ChapterEntity> = dao.getChapters(bookId)
    suspend fun verseLabels(chapterId: Long): List<String> = dao.getVerseLabels(chapterId)
    suspend fun verseKeys(chapterId: Long): List<VerseKey> = dao.getVerseKeys(chapterId)
    suspend fun reorderCollections(ids: List<Long>) = dao.reorderCollections(ids)

    /** "27 books · 260 chapters · 7,957 verses", "1 work · 42 odes · 505 verses", "1 work · 12 chapters · 48 paragraphs". */
    suspend fun summary(collection: CollectionEntity): String {
        fun countOf(n: Int, singular: String) = "${"%,d".format(n)} ${if (n == 1) singular else singular + "s"}"
        val books = dao.getBooks(collection.id)
        val named = dao.countNamedSections(collection.id) > 0
        val numbered = dao.countNumberedBlocks(collection.id)
        val total = collection.verseCount
        val noun = books.map { it.chapterLabel?.lowercase() }.distinct().singleOrNull() ?: if (named) "section" else "chapter"
        val blocks = when {
            numbered == total -> countOf(total, "verse")
            numbered == 0 -> countOf(total, "paragraph")
            else -> "${countOf(numbered, "verse")} · ${countOf(total - numbered, "paragraph")}"
        }
        return "${countOf(books.size, if (named) "work" else "book")} · ${countOf(collection.chapterCount, noun)} · $blocks"
    }

    /**
     * Puts a collection's works in a new order. The sort columns stored with bookmarks, notes and
     * highlights on that collection are brought up to date in the same transaction (their
     * references themselves, by work name, section and block, do not change).
     */
    suspend fun reorderBooks(collection: CollectionEntity, bookIds: List<Long>) = db.withTransaction {
        dao.reorderBooks(collection.id, bookIds)
        val annotations = db.annotationDao()
        annotations.refreshBookmarkOrder(collection.id, collection.uid)
        annotations.refreshNoteOrder(collection.id, collection.uid)
        annotations.refreshHighlightOrder(collection.id, collection.uid)
    }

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
        val chapters = dao.getChapters(book.id)
        val index = chapters.indexOfFirst { it.number == chapterNumber }
        if (index < 0) return null
        return load(collection, book, chapters, index)
    }

    private suspend fun load(collection: CollectionEntity, book: BookEntity, chapters: List<ChapterEntity>, index: Int): ChapterContent {
        val chapter = chapters[index]
        val prev = neighbour(collection.id, chapter.seq, -1)?.let { link(it, book.id) }
        val next = neighbour(collection.id, chapter.seq, +1)?.let { link(it, book.id) }
        val verses = dao.getVerses(chapter.id)
        // enclosing headings: the nearest earlier section at each shallower level
        val ancestors = ArrayList<String>()
        var level = chapter.level
        for (i in index - 1 downTo 0) {
            if (level == 0) break
            val c = chapters[i]
            if (c.level < level) { ancestors.add(0, Refs.section(book, c)); level = c.level }
        }
        // a heading with no text of its own lists the sections it groups
        val children = if (verses.isEmpty() && chapter.intro.isNullOrBlank()) {
            val below = chapters.drop(index + 1).takeWhile { it.level > chapter.level }
            val top = below.minOfOrNull { it.level }
            below.filter { it.level == top }.map { ChapterLink(book.name, it.number, Refs.section(book, it)) }
        } else emptyList()
        return ChapterContent(
            collection = collection,
            book = book,
            chapter = chapter,
            verses = verses,
            commentary = dao.getCommentary(chapter.id),
            previous = prev,
            next = next,
            isFirstOfBook = chapter.ordinal == 0,
            ancestors = ancestors,
            children = children,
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

    /** A link to a neighbouring section; one in another work carries the work's name ("Epistle to Diognetus – Chapter 1"). */
    private suspend fun link(ch: ChapterEntity, fromBookId: Long): ChapterLink? {
        val b = dao.getBook(ch.bookId) ?: return null
        val title = if (ch.bookId == fromBookId) Refs.section(b, ch) else Refs.sectionReference(b, ch)
        return ChapterLink(b.name, ch.number, title)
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
        val where = StringBuilder(
            if (collectionId != null) "v.collectionId = ?"
            else "v.collectionId IN (SELECT id FROM collections WHERE sourceType != '${SourceType.STUDY}')",
        )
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
