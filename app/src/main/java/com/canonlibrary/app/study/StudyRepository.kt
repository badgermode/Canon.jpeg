package com.canonlibrary.app.study

import androidx.sqlite.db.SimpleSQLiteQuery
import com.canonlibrary.app.data.LibraryRepository
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.LexiconEntity
import com.canonlibrary.app.data.db.StudyWordEntity
import com.canonlibrary.app.data.db.VERSE_CONTEXT_COLUMNS
import com.canonlibrary.app.data.db.VERSE_CONTEXT_FROM
import com.canonlibrary.app.data.db.VerseWithContext
import com.canonlibrary.app.util.SearchQuery

/** An original-language word as shown in the Study reader: the word, and its dictionary form's transliteration. */
data class StudyWord(val word: StudyWordEntity, val transliteration: String?)

/** Everything the word sheet shows about one word. */
data class WordDetail(
    val word: StudyWord,
    val entry: LexiconEntity?,
    val grammar: Morphology.Parsed,
    /** "father (533); fathers (352)" as pairs. */
    val renderings: List<Pair<String, Int?>>,
    /** How many times the Strong's word occurs, and in how many blocks. */
    val occurrences: Int,
    val verseCount: Int,
    /** The first blocks containing the word, in reading order. */
    val verses: List<VerseWithContext>,
)

/** What the Study search matched. */
enum class StudySearchKind { STRONG, ORIGINAL, ENGLISH }

data class StudyHit(val verse: VerseWithContext, val matched: List<StudyWordEntity>)

data class StudySearchResults(
    val input: String,
    val kind: StudySearchKind,
    /** Dictionary entries matching the query (by Strong's number, lemma or transliteration). */
    val words: List<LexiconEntity>,
    val hits: List<StudyHit>,
    val total: Int,
    /** The query as the English search understood it, for highlighting. */
    val englishQuery: SearchQuery? = null,
)

class StudyRepository(private val db: CanonDatabase, private val library: LibraryRepository) {
    private val dao = db.studyDao()

    /** The words of every block of a section, keyed by block id. Blocks without words are absent. */
    suspend fun chapterWords(chapterId: Long): Map<Long, List<StudyWord>> {
        val words = dao.wordsOfChapter(chapterId)
        if (words.isEmpty()) return emptyMap()
        val translit = transliterations(words.map { it.strong }.distinct())
        return words.groupBy { it.verseId }.mapValues { (_, ws) -> ws.map { StudyWord(it, translit[it.strong]) } }
    }

    private suspend fun transliterations(keys: List<String>): Map<String, String> =
        keys.chunked(500).flatMap { dao.lexicon(it) }.associate { it.key to it.transliteration }

    suspend fun lexicon(key: String): LexiconEntity? = dao.lexicon(key)

    suspend fun detail(word: StudyWordEntity, verseLimit: Int = 30): WordDetail {
        val entry = dao.lexicon(word.strong)
        return WordDetail(
            word = StudyWord(word, entry?.transliteration),
            entry = entry,
            grammar = Morphology.parse(word.morph),
            renderings = parseRenderings(entry?.renderings),
            occurrences = dao.countOccurrences(word.strong),
            verseCount = dao.countVersesWithStrong(word.strong),
            verses = dao.versesWithStrong(word.strong, verseLimit),
        )
    }

    /**
     * Searches a study text. A Strong's number ("G3056", "H430") finds every block with that word; Hebrew
     * or Greek letters find blocks whose words contain them (accents and vowel points ignored; with several
     * words, all must occur in the block); anything else searches the English (BSB) text, and the
     * dictionary entries whose transliteration begins with it are listed as words.
     */
    suspend fun search(text: StudyTexts.Text, collectionId: Long, input: String, limit: Int = 500): StudySearchResults {
        val q = input.trim()
        if (q.isEmpty()) return StudySearchResults(input, StudySearchKind.ENGLISH, emptyList(), emptyList(), 0)
        StudyKeys.strong(q)?.let { key ->
            val entry = dao.lexicon(key)
            val verses = dao.versesWithStrong(key, limit)
            return StudySearchResults(input, StudySearchKind.STRONG, listOfNotNull(entry), withMatches(verses) { it.strong == key }, dao.countVersesWithStrong(key))
        }
        if (StudyKeys.isHebrew(q) || StudyKeys.isGreek(q)) {
            val keys = q.split(Regex("\\s+")).map(StudyKeys::of).filter { it.isNotEmpty() }.distinct()
            if (keys.isEmpty()) return StudySearchResults(input, StudySearchKind.ORIGINAL, emptyList(), emptyList(), 0)
            val where = StringBuilder("v.collectionId = ?")
            val args = mutableListOf<Any>(collectionId)
            for (k in keys) {
                where.append(" AND v.id IN (SELECT verseId FROM study_words WHERE collectionId = ? AND searchKey LIKE ? ESCAPE '\\')")
                args += collectionId
                args += "%" + escape(k) + "%"
            }
            val verses = dao.searchRaw(SimpleSQLiteQuery("SELECT $VERSE_CONTEXT_COLUMNS $VERSE_CONTEXT_FROM WHERE $where ORDER BY v.seq LIMIT $limit", args.toTypedArray()))
            val total = if (verses.size < limit) verses.size
            else dao.countRaw(SimpleSQLiteQuery("SELECT COUNT(*) FROM verses v WHERE $where", args.toTypedArray()))
            val words = dao.searchLexicon(text.strongPrefix, escape(keys.first()) + "%", 12)
            return StudySearchResults(input, StudySearchKind.ORIGINAL, words, withMatches(verses) { w -> keys.any { w.searchKey.contains(it) } }, total)
        }
        val query = SearchQuery.parse(q)
        val english = library.search(collectionId, query, limit)
        val key = StudyKeys.of(q)
        val words = if (key.length >= 2) dao.searchLexicon(text.strongPrefix, escape(key) + "%", 12) else emptyList()
        return StudySearchResults(input, StudySearchKind.ENGLISH, words, english.verses.map { StudyHit(it, emptyList()) }, english.total, query)
    }

    /** The words of each block that matched, in their order. */
    private suspend fun withMatches(verses: List<VerseWithContext>, match: (StudyWordEntity) -> Boolean): List<StudyHit> {
        if (verses.isEmpty()) return emptyList()
        val byVerse = verses.map { it.verse.id }.chunked(500).flatMap { ids ->
            dao.wordsRaw(SimpleSQLiteQuery("SELECT * FROM study_words WHERE verseId IN (${ids.joinToString(",")}) ORDER BY verseId, position"))
        }.groupBy { it.verseId }
        return verses.map { v -> StudyHit(v, byVerse[v.verse.id].orEmpty().filter(match)) }
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    companion object {
        private val rendering = Regex("^(.*?)\\s*\\((\\d+)\\)$")

        /** "father (533); fathers (352)" → [("father", 533), ("fathers", 352)]. */
        fun parseRenderings(text: String?): List<Pair<String, Int?>> =
            text.orEmpty().split("; ").map { it.trim() }.filter { it.isNotEmpty() }.map { r ->
                rendering.matchEntire(r)?.let { it.groupValues[1] to it.groupValues[2].toIntOrNull() } ?: (r to null)
            }
    }
}
