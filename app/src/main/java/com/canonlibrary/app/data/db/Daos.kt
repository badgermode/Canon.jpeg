package com.canonlibrary.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** Columns of [VerseWithContext]; shared with the search query in LibraryRepository. */
const val VERSE_CONTEXT_COLUMNS = """
    v.*, b.name AS bookName, b.abbreviation AS bookAbbreviation, b.ordinal AS bookOrdinal,
    c.number AS chapterNumber, b.chapterLabel AS chapterLabel,
    c.label AS sectionLabel, c.kind AS sectionKind, c.numbered AS sectionNumbered,
    col.uid AS collectionUid, col.name AS collectionName
"""

const val VERSE_CONTEXT_FROM = """
    FROM verses v
    JOIN books b ON b.id = v.bookId
    JOIN chapters c ON c.id = v.chapterId
    JOIN collections col ON col.id = v.collectionId
"""

private const val VERSE_CONTEXT_SELECT = "SELECT $VERSE_CONTEXT_COLUMNS $VERSE_CONTEXT_FROM"

data class VerseText(val id: Long, val text: String)

/** A block as listed in the picker: internal key, printed number (null if unnumbered), kind and opening words. */
data class VerseKey(val label: String, val printedLabel: String?, val kind: String, val preview: String)

@Dao
interface LibraryDao {
    // ---- collections ----------------------------------------------------
    /** In the user's own library order (see [CollectionEntity.sortOrder]). */
    @Query("SELECT * FROM collections ORDER BY sortOrder, name COLLATE NOCASE, importedAt")
    fun observeCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY sortOrder, name COLLATE NOCASE, importedAt")
    suspend fun getCollections(): List<CollectionEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM collections")
    suspend fun maxSortOrder(): Int

    @Query("UPDATE collections SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Int)

    /** Stores a new library order: [ids] from first to last. */
    @Transaction
    suspend fun reorderCollections(ids: List<Long>) {
        ids.forEachIndexed { i, id -> setSortOrder(id, i) }
    }

    // ---- order of works inside a collection ----
    // Book ordinals and section/block positions are unique, so they are first moved out of the
    // way (to negative values, which real positions never use) and then numbered afresh.

    @Query("UPDATE books SET ordinal = -ordinal - 1 WHERE collectionId = :collectionId")
    suspend fun parkBookOrdinals(collectionId: Long)

    @Query("UPDATE chapters SET seq = -seq - 1 WHERE collectionId = :collectionId")
    suspend fun parkChapterSeqs(collectionId: Long)

    @Query("UPDATE verses SET seq = -seq - 1 WHERE collectionId = :collectionId")
    suspend fun parkVerseSeqs(collectionId: Long)

    @Query("UPDATE books SET ordinal = :ordinal WHERE id = :id")
    suspend fun setBookOrdinal(id: Long, ordinal: Int)

    @Query("UPDATE chapters SET seq = :seq WHERE id = :id")
    suspend fun setChapterSeq(id: Long, seq: Int)

    /** Block positions of a section continue from [base] in the section's own order. */
    @Query("UPDATE verses SET seq = :base + ordinal WHERE chapterId = :chapterId")
    suspend fun setVerseSeqs(chapterId: Long, base: Int)

    @Query("SELECT COALESCE(MAX(ordinal) + 1, 0) FROM verses WHERE chapterId = :chapterId")
    suspend fun chapterVerseSpan(chapterId: Long): Int

    /**
     * Puts the works of a collection in a new order ([bookIds] first to last). Sections and blocks
     * keep their order inside each work; their collection-wide positions follow the works, so
     * reading on from the end of one work leads into the next one in the new order.
     */
    @Transaction
    suspend fun reorderBooks(collectionId: Long, bookIds: List<Long>) {
        val current = getBooks(collectionId).map { it.id }
        require(bookIds.size == current.size && bookIds.toSet() == current.toSet()) { "The works do not match the collection" }
        parkBookOrdinals(collectionId)
        parkChapterSeqs(collectionId)
        parkVerseSeqs(collectionId)
        var chapterSeq = 0
        var verseSeq = 0
        bookIds.forEachIndexed { i, id ->
            setBookOrdinal(id, i)
            for (ch in getChapters(id)) {
                setChapterSeq(ch.id, chapterSeq++)
                setVerseSeqs(ch.id, verseSeq)
                verseSeq += chapterVerseSpan(ch.id)
            }
        }
    }

    @Query("SELECT COUNT(*) FROM chapters WHERE collectionId = :collectionId AND label IS NOT NULL")
    suspend fun countNamedSections(collectionId: Long): Int

    @Query("SELECT COUNT(*) FROM verses WHERE collectionId = :collectionId AND printedLabel IS NOT NULL")
    suspend fun countNumberedBlocks(collectionId: Long): Int

    @Query("SELECT * FROM collections WHERE uid = :uid")
    suspend fun getCollectionByUid(uid: String): CollectionEntity?

    @Query("SELECT * FROM collections WHERE id = :id")
    suspend fun getCollection(id: Long): CollectionEntity?

    @Query("SELECT uid FROM collections")
    suspend fun getCollectionUids(): List<String>

    @Query("UPDATE collections SET name = :name WHERE id = :id")
    suspend fun renameCollection(id: Long, name: String)

    // ---- books & chapters ------------------------------------------------
    @Query("SELECT * FROM books WHERE collectionId = :collectionId ORDER BY ordinal")
    suspend fun getBooks(collectionId: Long): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getBook(id: Long): BookEntity?

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY ordinal")
    suspend fun getChapters(bookId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE collectionId = :collectionId ORDER BY seq")
    suspend fun getAllChapters(collectionId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE id = :id")
    suspend fun getChapter(id: Long): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE collectionId = :collectionId AND seq = :seq")
    suspend fun getChapterBySeq(collectionId: Long, seq: Int): ChapterEntity?

    @Query("SELECT COUNT(*) FROM chapters WHERE collectionId = :collectionId")
    suspend fun countChapters(collectionId: Long): Int

    // ---- verses ------------------------------------------------------------
    @Query("SELECT * FROM verses WHERE chapterId = :chapterId ORDER BY ordinal")
    suspend fun getVerses(chapterId: Long): List<VerseEntity>

    @Query("SELECT id, text FROM verses WHERE collectionId = :collectionId")
    suspend fun getVerseTexts(collectionId: Long): List<VerseText>

    @Query("UPDATE verses SET searchText = :searchText WHERE id = :id")
    suspend fun updateSearchText(id: Long, searchText: String)

    @Query("SELECT label FROM verses WHERE chapterId = :chapterId ORDER BY ordinal")
    suspend fun getVerseLabels(chapterId: Long): List<String>

    /** Internal key, printed number (null for unnumbered blocks), kind and opening words of each block, in order. */
    @Query("SELECT label, printedLabel, kind, substr(text, 1, 120) AS preview FROM verses WHERE chapterId = :chapterId ORDER BY ordinal")
    suspend fun getVerseKeys(chapterId: Long): List<VerseKey>

    @Query("SELECT * FROM commentary WHERE chapterId = :chapterId ORDER BY ordinal")
    suspend fun getCommentary(chapterId: Long): List<CommentaryEntity>

    @Query("SELECT COUNT(*) FROM verses WHERE collectionId = :collectionId")
    suspend fun countVerses(collectionId: Long): Int

    @Query("$VERSE_CONTEXT_SELECT WHERE v.collectionId = :collectionId AND v.seq = :seq")
    suspend fun getVerseBySeq(collectionId: Long, seq: Int): VerseWithContext?

    @Query(
        "$VERSE_CONTEXT_SELECT WHERE v.collectionId = :collectionId AND b.name = :bookName COLLATE NOCASE " +
            "AND c.number = :chapter AND v.label = :label LIMIT 1",
    )
    suspend fun findVerse(collectionId: Long, bookName: String, chapter: Int, label: String): VerseWithContext?

    @RawQuery(observedEntities = [VerseEntity::class, BookEntity::class, ChapterEntity::class])
    suspend fun searchRaw(query: SupportSQLiteQuery): List<VerseWithContext>

    @RawQuery(observedEntities = [VerseEntity::class])
    suspend fun countRaw(query: SupportSQLiteQuery): Int

    // ---- writing -----------------------------------------------------------
    @Insert
    suspend fun insertCollection(collection: CollectionEntity): Long

    @Update
    suspend fun updateCollection(collection: CollectionEntity)

    @Insert
    suspend fun insertBook(book: BookEntity): Long

    @Insert
    suspend fun insertChapter(chapter: ChapterEntity): Long

    @Insert
    suspend fun insertVerses(verses: List<VerseEntity>)

    @Insert
    suspend fun insertCommentary(items: List<CommentaryEntity>)

    @Query("DELETE FROM commentary WHERE collectionId = :collectionId")
    suspend fun deleteCommentaryOf(collectionId: Long)

    @Query("DELETE FROM verses WHERE collectionId = :collectionId")
    suspend fun deleteVersesOf(collectionId: Long)

    @Query("DELETE FROM chapters WHERE collectionId = :collectionId")
    suspend fun deleteChaptersOf(collectionId: Long)

    @Query("DELETE FROM books WHERE collectionId = :collectionId")
    suspend fun deleteBooksOf(collectionId: Long)

    @Query("DELETE FROM collections WHERE id = :collectionId")
    suspend fun deleteCollectionRow(collectionId: Long)

    /** Removes a collection's text. Personal annotations are not touched. */
    @Transaction
    suspend fun deleteCollection(collectionId: Long) {
        deleteCommentaryOf(collectionId)
        deleteVersesOf(collectionId)
        deleteChaptersOf(collectionId)
        deleteBooksOf(collectionId)
        deleteCollectionRow(collectionId)
    }
}

@Dao
interface AnnotationDao {
    // sort columns of annotations on a collection whose works were reordered (the references do not change)
    @Query(
        "UPDATE bookmarks SET " +
            "bookOrdinal = COALESCE((SELECT b.ordinal FROM books b WHERE b.collectionId = :collectionId AND b.name = bookmarks.bookName COLLATE NOCASE), bookOrdinal), " +
            "verseSeq = COALESCE((SELECT v.seq FROM verses v JOIN chapters c ON v.chapterId = c.id JOIN books b ON c.bookId = b.id " +
            "WHERE b.collectionId = :collectionId AND b.name = bookmarks.bookName COLLATE NOCASE AND c.number = bookmarks.chapter AND v.label = bookmarks.verseLabel), verseSeq) " +
            "WHERE collectionUid = :uid",
    )
    suspend fun refreshBookmarkOrder(collectionId: Long, uid: String)

    @Query(
        "UPDATE notes SET " +
            "bookOrdinal = COALESCE((SELECT b.ordinal FROM books b WHERE b.collectionId = :collectionId AND b.name = notes.bookName COLLATE NOCASE), bookOrdinal), " +
            "verseSeq = COALESCE((SELECT v.seq FROM verses v JOIN chapters c ON v.chapterId = c.id JOIN books b ON c.bookId = b.id " +
            "WHERE b.collectionId = :collectionId AND b.name = notes.bookName COLLATE NOCASE AND c.number = notes.chapter AND v.label = notes.verseLabel), verseSeq) " +
            "WHERE collectionUid = :uid",
    )
    suspend fun refreshNoteOrder(collectionId: Long, uid: String)

    @Query(
        "UPDATE highlights SET " +
            "bookOrdinal = COALESCE((SELECT b.ordinal FROM books b WHERE b.collectionId = :collectionId AND b.name = highlights.bookName COLLATE NOCASE), bookOrdinal), " +
            "verseSeq = COALESCE((SELECT v.seq FROM verses v JOIN chapters c ON v.chapterId = c.id JOIN books b ON c.bookId = b.id " +
            "WHERE b.collectionId = :collectionId AND b.name = highlights.bookName COLLATE NOCASE AND c.number = highlights.chapter AND v.label = highlights.verseLabel), verseSeq) " +
            "WHERE collectionUid = :uid",
    )
    suspend fun refreshHighlightOrder(collectionId: Long, uid: String)

    // ---- per chapter (reader) ---------------------------------------------
    @Query("SELECT * FROM bookmarks WHERE collectionUid = :uid AND bookName = :book COLLATE NOCASE AND chapter = :chapter")
    fun observeChapterBookmarks(uid: String, book: String, chapter: Int): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM notes WHERE collectionUid = :uid AND bookName = :book COLLATE NOCASE AND chapter = :chapter ORDER BY createdAt")
    fun observeChapterNotes(uid: String, book: String, chapter: Int): Flow<List<NoteEntity>>

    @Query("SELECT * FROM highlights WHERE collectionUid = :uid AND bookName = :book COLLATE NOCASE AND chapter = :chapter")
    fun observeChapterHighlights(uid: String, book: String, chapter: Int): Flow<List<HighlightEntity>>

    // ---- lists --------------------------------------------------------------
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM highlights ORDER BY updatedAt DESC")
    fun observeHighlights(): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getBookmarks(): List<BookmarkEntity>

    @Query("SELECT * FROM notes")
    suspend fun getNotes(): List<NoteEntity>

    @Query("SELECT * FROM highlights")
    suspend fun getHighlights(): List<HighlightEntity>

    @Query("SELECT * FROM notes WHERE uid = :uid")
    suspend fun getNote(uid: String): NoteEntity?

    // ---- single verse ----------------------------------------------------------
    @Query("SELECT * FROM bookmarks WHERE collectionUid = :uid AND bookName = :book COLLATE NOCASE AND chapter = :chapter AND verseLabel = :label")
    suspend fun findBookmark(uid: String, book: String, chapter: Int, label: String): BookmarkEntity?

    @Query("SELECT * FROM highlights WHERE collectionUid = :uid AND bookName = :book COLLATE NOCASE AND chapter = :chapter AND verseLabel = :label")
    suspend fun findHighlight(uid: String, book: String, chapter: Int, label: String): HighlightEntity?

    // ---- writes ----------------------------------------------------------------
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookmark(b: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE uid = :uid")
    suspend fun deleteBookmark(uid: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(n: NoteEntity): Long

    @Query("DELETE FROM notes WHERE uid = :uid")
    suspend fun deleteNote(uid: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHighlight(h: HighlightEntity): Long

    @Query("DELETE FROM highlights WHERE uid = :uid")
    suspend fun deleteHighlight(uid: String)

    // ---- moving orphaned annotations to another collection ----------------------
    @Query("UPDATE OR IGNORE bookmarks SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid")
    suspend fun moveBookmarks(fromUid: String, toUid: String, toName: String)

    @Query("UPDATE notes SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid")
    suspend fun moveNotes(fromUid: String, toUid: String, toName: String)

    @Query("UPDATE OR IGNORE highlights SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid")
    suspend fun moveHighlights(fromUid: String, toUid: String, toName: String)

    @Query("UPDATE OR IGNORE bookmarks SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid AND bookName IN (:books)")
    suspend fun moveBookmarksOfBooks(fromUid: String, toUid: String, toName: String, books: List<String>)

    @Query("UPDATE notes SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid AND bookName IN (:books)")
    suspend fun moveNotesOfBooks(fromUid: String, toUid: String, toName: String, books: List<String>)

    @Query("UPDATE OR IGNORE highlights SET collectionUid = :toUid, collectionName = :toName WHERE collectionUid = :fromUid AND bookName IN (:books)")
    suspend fun moveHighlightsOfBooks(fromUid: String, toUid: String, toName: String, books: List<String>)

    @Query("UPDATE bookmarks SET collectionName = :name WHERE collectionUid = :uid")
    suspend fun renameInBookmarks(uid: String, name: String)

    @Query("UPDATE notes SET collectionName = :name WHERE collectionUid = :uid")
    suspend fun renameInNotes(uid: String, name: String)

    @Query("UPDATE highlights SET collectionName = :name WHERE collectionUid = :uid")
    suspend fun renameInHighlights(uid: String, name: String)
}

/** The user's own collections of texts (1.3.2). */
@Dao
interface GroupDao {
    @Query("SELECT * FROM text_groups ORDER BY sortOrder, id")
    fun observeGroups(): Flow<List<TextGroupEntity>>

    @Query("SELECT * FROM text_groups ORDER BY sortOrder, id")
    suspend fun getGroups(): List<TextGroupEntity>

    @Query("SELECT * FROM text_groups WHERE uid = :uid")
    suspend fun getGroupByUid(uid: String): TextGroupEntity?

    @Query("SELECT * FROM text_group_members ORDER BY addedAt, collectionUid")
    fun observeMembers(): Flow<List<TextGroupMemberEntity>>

    @Query("SELECT * FROM text_group_members WHERE groupId = :groupId ORDER BY addedAt, collectionUid")
    suspend fun getMembers(groupId: Long): List<TextGroupMemberEntity>

    @Query("SELECT * FROM text_group_members WHERE collectionUid = :collectionUid")
    suspend fun getMembershipsOf(collectionUid: String): List<TextGroupMemberEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM text_groups")
    suspend fun maxSortOrder(): Int

    @Insert
    suspend fun insertGroup(group: TextGroupEntity): Long

    @Query("UPDATE text_groups SET name = :name WHERE id = :id")
    suspend fun renameGroup(id: Long, name: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembers(members: List<TextGroupMemberEntity>)

    @Query("DELETE FROM text_group_members WHERE groupId = :groupId")
    suspend fun deleteMembersOf(groupId: Long)

    @Query("DELETE FROM text_group_members WHERE groupId = :groupId AND collectionUid = :collectionUid")
    suspend fun deleteMember(groupId: Long, collectionUid: String)

    @Query("DELETE FROM text_groups WHERE id = :id")
    suspend fun deleteGroupRow(id: Long)

    /** Removes a collection; its texts stay in the library. */
    @Transaction
    suspend fun deleteGroup(id: Long) {
        deleteMembersOf(id)
        deleteGroupRow(id)
    }

    /** Makes [collectionUids] the texts of collection [groupId]; texts that stay keep the date they were added. */
    @Transaction
    suspend fun setMembers(groupId: Long, collectionUids: List<String>, now: Long) {
        val kept = getMembers(groupId).associateBy { it.collectionUid }
        deleteMembersOf(groupId)
        insertMembers(collectionUids.distinct().map { kept[it] ?: TextGroupMemberEntity(groupId, it, now) })
    }
}

/** The interlinear words and lexicon of the Study texts (schema 4). */
@Dao
interface StudyDao {
    @Insert
    suspend fun insertWords(words: List<StudyWordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLexicon(entries: List<LexiconEntity>)

    @Query("DELETE FROM study_words WHERE collectionId = :collectionId")
    suspend fun deleteWordsOf(collectionId: Long)

    @Query("DELETE FROM lexicon")
    suspend fun clearLexicon()

    @Query(
        "SELECT v.id AS id, b.name AS book, c.number AS chapter, v.label AS label FROM verses v " +
            "JOIN books b ON b.id = v.bookId JOIN chapters c ON c.id = v.chapterId WHERE v.collectionId = :collectionId",
    )
    suspend fun verseKeys(collectionId: Long): List<StudyVerseKey>

    @Query("SELECT COUNT(*) FROM study_words WHERE collectionId = :collectionId")
    suspend fun countWords(collectionId: Long): Int

    @Query("SELECT COUNT(*) FROM lexicon")
    suspend fun countLexicon(): Int

    /** Every word of a section, by block and position. */
    @Query(
        "SELECT w.* FROM study_words w JOIN verses v ON v.id = w.verseId " +
            "WHERE v.chapterId = :chapterId ORDER BY v.ordinal, w.position",
    )
    suspend fun wordsOfChapter(chapterId: Long): List<StudyWordEntity>

    @Query("SELECT * FROM study_words WHERE verseId = :verseId ORDER BY position")
    suspend fun wordsOfVerse(verseId: Long): List<StudyWordEntity>

    @Query("SELECT * FROM lexicon WHERE `key` = :key")
    suspend fun lexicon(key: String): LexiconEntity?

    @Query("SELECT * FROM lexicon WHERE `key` IN (:keys)")
    suspend fun lexicon(keys: List<String>): List<LexiconEntity>

    /** Blocks containing a word with this Strong's key, in reading order. */
    @Query(
        "SELECT $VERSE_CONTEXT_COLUMNS $VERSE_CONTEXT_FROM " +
            "WHERE v.id IN (SELECT verseId FROM study_words WHERE strong = :strong) ORDER BY v.collectionId, v.seq LIMIT :limit",
    )
    suspend fun versesWithStrong(strong: String, limit: Int): List<VerseWithContext>

    @Query("SELECT COUNT(DISTINCT verseId) FROM study_words WHERE strong = :strong")
    suspend fun countVersesWithStrong(strong: String): Int

    @Query("SELECT COUNT(*) FROM study_words WHERE strong = :strong")
    suspend fun countOccurrences(strong: String): Int

    /** Lexicon entries whose key, lemma or transliteration matches, for the search's "Words" list. */
    @Query(
        "SELECT * FROM lexicon WHERE `key` LIKE :prefix || '%' AND (lemmaKey LIKE :pattern ESCAPE '\\' OR transliterationKey LIKE :pattern ESCAPE '\\') " +
            "ORDER BY length(transliterationKey), `key` LIMIT :limit",
    )
    suspend fun searchLexicon(prefix: String, pattern: String, limit: Int): List<LexiconEntity>

    @RawQuery(observedEntities = [VerseEntity::class, StudyWordEntity::class])
    suspend fun searchRaw(query: SupportSQLiteQuery): List<VerseWithContext>

    @RawQuery(observedEntities = [StudyWordEntity::class])
    suspend fun countRaw(query: SupportSQLiteQuery): Int

    @RawQuery(observedEntities = [StudyWordEntity::class])
    suspend fun wordsRaw(query: SupportSQLiteQuery): List<StudyWordEntity>
}

/** A block's identity, used to attach study words to the blocks just written. */
data class StudyVerseKey(val id: Long, val book: String, val chapter: Int, val label: String)
