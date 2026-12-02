package com.canonlibrary.app.study

import android.content.Context
import androidx.room.withTransaction
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.LexiconEntity
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.data.db.StudyWordEntity
import com.canonlibrary.app.importer.JsonImporter
import com.canonlibrary.app.importer.LibraryWriter
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.ParsedVerse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Whether the Study texts are ready to read. */
sealed interface StudyStatus {
    data object NotStarted : StudyStatus
    /** [progress] from 0 to 1, over both texts. */
    data class Installing(val progress: Float) : StudyStatus
    data object Ready : StudyStatus
    data class Failed(val message: String) : StudyStatus
}

/**
 * Installs the two Study texts from app/src/main/assets/study: each text as a library text marked
 * [SourceType.STUDY] (so it stays out of the Library and the main reader), its original-language
 * words into study_words, and the Strong's lexicon.
 *
 * Runs in the background after start-up, because the words are many (about 440,000). A text counts as
 * installed only once all its words are in (its revision is then recorded), so an installation cut off
 * by the app being closed is simply done again at the next start. A file whose revision is higher than
 * the installed one replaces it. Bookmarks, notes and highlights refer to blocks by reference, not by
 * row, so reinstalling never loses them.
 */
class StudyLibrary(
    private val context: Context,
    private val db: CanonDatabase,
    private val settings: SettingsRepository,
) {
    private val writer = LibraryWriter(db)
    private val mutex = Mutex()

    private val _status = MutableStateFlow<StudyStatus>(StudyStatus.NotStarted)
    val status: StateFlow<StudyStatus> = _status

    /** Installs whatever is missing or out of date. Safe to call on every start, and more than once. */
    suspend fun installIfNeeded() = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val revisions = settings.studyRevisions()
                val todo = StudyTexts.ALL.filter { needsInstall(it, revisions) }
                val lexiconDue = db.studyDao().countLexicon() == 0 || revisions[LEXICON_ID] != LEXICON_REVISION
                if (todo.isEmpty() && !lexiconDue) {
                    _status.value = StudyStatus.Ready
                    return@withContext
                }
                _status.value = StudyStatus.Installing(0f)
                if (lexiconDue) installLexicon()
                todo.forEachIndexed { i, text ->
                    install(text) { p -> _status.value = StudyStatus.Installing((i + p) / todo.size) }
                }
                _status.value = StudyStatus.Ready
            } catch (e: Exception) {
                _status.value = StudyStatus.Failed(e.message ?: e.toString())
            }
        }
    }

    private suspend fun needsInstall(text: StudyTexts.Text, revisions: Map<String, Int>): Boolean {
        val existing = db.libraryDao().getCollectionByUid(text.uid) ?: return true
        if (existing.sourceType != SourceType.STUDY) return false // a text of the user's own with this id: never touched
        val revision = JsonImporter.collectionHeader(head(text.asset))?.revision ?: 1
        return revisions[text.uid] != revision || db.studyDao().countWords(existing.id) == 0
    }

    private suspend fun install(text: StudyTexts.Text, onProgress: (Float) -> Unit) {
        val dao = db.libraryDao()
        val study = db.studyDao()
        settings.setStudyRevision(text.uid, null)
        dao.getCollectionByUid(text.uid)?.takeIf { it.sourceType == SourceType.STUDY }?.let { old ->
            db.withTransaction {
                study.deleteWordsOf(old.id)
                dao.deleteCollection(old.id)
            }
        }
        val parsed = readText(text)
        val saved = writer.write(parsed, SourceType.STUDY, parsed.meta.source, preferredUid = text.uid)
        check(saved.uid == text.uid) { "Study text ${text.uid} could not be installed under its own identifier" }
        // a text of the user's own may already have this name; the study text keeps its real one
        if (saved.name != parsed.meta.name) dao.renameCollection(saved.id, parsed.meta.name)

        val ids = study.verseKeys(saved.id).associate { "${it.book}\t${it.chapter}\t${it.label}" to it.id }
        val total = ids.size.coerceAtLeast(1)
        val batch = ArrayList<StudyWordEntity>(BATCH)
        var lines = 0
        suspend fun flush() {
            if (batch.isEmpty()) return
            val rows = ArrayList(batch)
            batch.clear()
            db.withTransaction { study.insertWords(rows) }
        }
        open(text.words).useLines { seq ->
            for (line in seq) {
                if (line.isEmpty()) continue
                val fields = line.split('\t')
                val key = "${fields[0]}\t${fields[1]}\t${fields[2]}"
                val verseId = ids[key] ?: error("Study words for a block that is not in ${text.asset}: ${key.replace('\t', ' ')}")
                for (i in 3 until fields.size) {
                    val w = fields[i].split(UNIT)
                    check(w.size == 6) { "Malformed word in ${text.words} at ${key.replace('\t', ' ')}" }
                    batch += StudyWordEntity(
                        collectionId = saved.id,
                        verseId = verseId,
                        position = i - 3,
                        original = w[0],
                        strong = w[1],
                        gloss = w[2],
                        morph = w[3],
                        glossKind = w[4],
                        lemma = w[5].ifEmpty { null },
                        searchKey = StudyKeys.of(w[0]),
                    )
                }
                if (batch.size >= BATCH) flush()
                if (++lines % 500 == 0) onProgress(lines.toFloat() / total)
            }
        }
        flush()
        settings.setStudyRevision(text.uid, parsed.meta.revision ?: 1)
        onProgress(1f)
    }

    /**
     * Reads a study text. The Greek file numbers 17 verses that have no English, because the Berean
     * Standard Bible leaves them out of its text (Matthew 17:21, Mark 9:44, John 5:4, Acts 8:37 …). The
     * library's importer refuses blocks without text, so they are put back here as blocks with empty
     * text: the verse numbering stays whole, and the two of them that the SBL Greek text does include
     * (Romans 16:24, Revelation 12:18) keep their Greek words. Any other problem stops the installation.
     */
    private fun readText(text: StudyTexts.Text): ParsedCollection {
        val json = open(text.asset).use { it.readText() }
        val raw = JsonImporter.parse(json)
        val emptyErrors = raw.errors.filter { it.message.endsWith(" has no text.") }
        val parsed = raw.copy(warnings = raw.warnings.filterNot { it in emptyErrors })
        check(parsed.canImport) { "Study text ${text.asset} failed validation: ${parsed.errors}" }
        if (emptyErrors.isEmpty()) return parsed
        // book name → chapter number → (position, verse number) of each verse without text
        val empty = HashMap<String, HashMap<Int, MutableList<Pair<Int, String>>>>()
        for (b in Json.parseToJsonElement(json).jsonObject["books"]!!.jsonArray) {
            val book = b.jsonObject
            for (ch in book["chapters"]!!.jsonArray) {
                val chapter = ch.jsonObject
                chapter["verses"]!!.jsonArray.forEachIndexed { i, v ->
                    val o = v.jsonObject
                    if (o["text"]?.jsonPrimitive?.content.isNullOrBlank()) {
                        empty.getOrPut(book["name"]!!.jsonPrimitive.content) { HashMap() }
                            .getOrPut(chapter["number"]!!.jsonPrimitive.int) { ArrayList() } += i to o["number"]!!.jsonPrimitive.content
                    }
                }
            }
        }
        check(empty.values.sumOf { m -> m.values.sumOf { it.size } } == emptyErrors.size) { "Study text ${text.asset}: unexpected blocks without text" }
        return parsed.copy(
            books = parsed.books.map { book ->
                val inBook = empty[book.name] ?: return@map book
                book.copy(chapters = book.chapters.map { ch ->
                    val missing = inBook[ch.number] ?: return@map ch
                    val verses = ch.verses.toMutableList()
                    for ((at, number) in missing.sortedBy { it.first }) verses.add(at, ParsedVerse(label = number, text = ""))
                    ch.copy(verses = verses)
                })
            },
        )
    }

    private suspend fun installLexicon() {
        val entries = open(StudyTexts.LEXICON).useLines { seq ->
            seq.filter { it.isNotEmpty() }.map { line ->
                val f = line.split('\t')
                check(f.size == 7) { "Malformed lexicon line: ${line.take(40)}" }
                LexiconEntity(
                    key = f[0], lemma = f[1], transliteration = f[2], pronunciation = f[3], origin = f[4],
                    definition = f[5], renderings = f[6],
                    lemmaKey = StudyKeys.of(f[1]), transliterationKey = StudyKeys.of(f[2]),
                )
            }.toList()
        }
        val study = db.studyDao()
        db.withTransaction {
            study.clearLexicon()
            entries.chunked(BATCH).forEach { study.insertLexicon(it) }
        }
        settings.setStudyRevision(LEXICON_ID, LEXICON_REVISION)
    }

    private fun open(name: String) = context.assets.open("${StudyTexts.DIR}/$name").bufferedReader(Charsets.UTF_8)

    private fun head(asset: String): String = open(asset).use { r ->
        val buf = CharArray(16 * 1024)
        var n = 0
        while (n < buf.size) {
            val k = r.read(buf, n, buf.size - n)
            if (k < 0) break
            n += k
        }
        String(buf, 0, n)
    }

    companion object {
        private const val UNIT = '\u001F'
        private const val BATCH = 2000
        private const val LEXICON_ID = "lexicon"
        /** Raise when lexicon.tsv changes, so it is loaded again. */
        private const val LEXICON_REVISION = 1
    }
}
