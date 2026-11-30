package com.canonlibrary.app.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.canonlibrary.app.data.LibraryRepository
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.VerseWithContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** The verse shown on the home-screen widget for one calendar day (a self-contained snapshot). */
data class DailyVerse(
    val date: String,
    val collectionUid: String,
    val collectionName: String,
    val bookName: String,
    val chapter: Int,
    val verseLabel: String,
    val reference: String,
    val text: String,
)

private val Context.dailyVerseStore: DataStore<Preferences> by preferencesDataStore(name = "daily_verse")

/**
 * Chooses one random verse per local calendar day and keeps it until the date
 * changes. The choice is persisted, so it survives the app being closed and the
 * phone restarting. The verse comes from the currently selected collection; if
 * the user switches collection during the day, the same reference is shown in
 * the new collection when it exists there.
 */
class DailyVerseManager(
    private val store: DataStore<Preferences>,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val clock: () -> Clock = { Clock.systemDefaultZone() },
) {
    constructor(context: Context, library: LibraryRepository, settings: SettingsRepository) :
        this(context.applicationContext.dailyVerseStore, library, settings)

    private val mutex = Mutex()

    private object Keys {
        val date = stringPreferencesKey("date")
        val collectionUid = stringPreferencesKey("collection_uid")
        val collectionName = stringPreferencesKey("collection_name")
        val book = stringPreferencesKey("book")
        val chapter = intPreferencesKey("chapter")
        val verse = stringPreferencesKey("verse")
        val reference = stringPreferencesKey("reference")
        val text = stringPreferencesKey("text")
    }

    val flow: Flow<DailyVerse?> = store.data.map { p -> p.toDailyVerse() }

    fun today(): String = LocalDate.now(clock()).toString()

    /** Returns today's verse, choosing (and saving) a new one if the day or collection changed. */
    suspend fun ensureToday(): DailyVerse? = mutex.withLock {
        val collection = currentCollection() ?: return@withLock null
        val stored = store.data.first().toDailyVerse()
        val today = today()
        if (stored != null && stored.date == today) {
            if (stored.collectionUid == collection.uid) return@withLock stored
            // Same day, different collection: keep the same reference if possible.
            library.findVerse(collection.id, stored.bookName, stored.chapter, stored.verseLabel)?.let {
                return@withLock save(today, collection, it)
            }
        }
        val verse = library.randomVerse(collection.id) ?: return@withLock null
        save(today, collection, verse)
    }

    /** Manual refresh: replaces today's verse with a new random one. */
    suspend fun refresh(): DailyVerse? = mutex.withLock {
        val collection = currentCollection() ?: return@withLock null
        val previous = store.data.first().toDailyVerse()
        var verse = library.randomVerse(collection.id) ?: return@withLock null
        // Avoid showing the same verse again when the collection has more than one.
        if (previous != null && verse.verse.label == previous.verseLabel && verse.bookName == previous.bookName &&
            verse.chapterNumber == previous.chapter && collection.verseCount > 1
        ) {
            verse = library.randomVerse(collection.id) ?: verse
        }
        save(today(), collection, verse)
    }

    private suspend fun currentCollection(): CollectionEntity? {
        val uid = settings.currentCollectionUid.first()
        return uid?.let { library.collection(it) } ?: library.collections().firstOrNull()
    }

    private suspend fun save(date: String, c: CollectionEntity, v: VerseWithContext): DailyVerse {
        val dv = DailyVerse(
            date = date,
            collectionUid = c.uid,
            collectionName = c.name,
            bookName = v.bookName,
            chapter = v.chapterNumber,
            verseLabel = v.verse.label,
            reference = Refs.verse(v),
            text = v.verse.text,
        )
        store.edit {
            it[Keys.date] = dv.date
            it[Keys.collectionUid] = dv.collectionUid
            it[Keys.collectionName] = dv.collectionName
            it[Keys.book] = dv.bookName
            it[Keys.chapter] = dv.chapter
            it[Keys.verse] = dv.verseLabel
            it[Keys.reference] = dv.reference
            it[Keys.text] = dv.text
        }
        return dv
    }

    private fun Preferences.toDailyVerse(): DailyVerse? {
        return DailyVerse(
            date = this[Keys.date] ?: return null,
            collectionUid = this[Keys.collectionUid] ?: return null,
            collectionName = this[Keys.collectionName] ?: "",
            bookName = this[Keys.book] ?: return null,
            chapter = this[Keys.chapter] ?: return null,
            verseLabel = this[Keys.verse] ?: return null,
            reference = this[Keys.reference] ?: return null,
            text = this[Keys.text] ?: return null,
        )
    }
}
