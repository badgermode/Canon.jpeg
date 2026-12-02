package com.canonlibrary.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.canonlibrary.app.backup.BackupManager
import com.canonlibrary.app.data.AnnotationRepository
import com.canonlibrary.app.data.LibraryRepository
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.BundledLibrary
import com.canonlibrary.app.study.StudyLibrary
import com.canonlibrary.app.study.StudyRepository
import com.canonlibrary.app.importer.DocumentImporter
import com.canonlibrary.app.importer.CollectionExporter
import com.canonlibrary.app.importer.LibraryWriter
import com.canonlibrary.app.util.TextNormalizer
import com.canonlibrary.app.widget.DailyVerseManager
import com.canonlibrary.app.widget.DailyVerseScheduler
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.sortedFor
import com.canonlibrary.app.data.TextGroup
import com.canonlibrary.app.data.GroupRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock

/** Hand-wired dependencies for the whole app (no DI framework needed at this size). */
class AppContainer(
    context: Context,
    val db: CanonDatabase = CanonDatabase.create(context),
    settingsStore: DataStore<Preferences>? = null,
    dailyVerseStore: DataStore<Preferences>? = null,
    clock: () -> Clock = { Clock.systemDefaultZone() },
    /** Install the Study texts in the background after start-up (tests that do not need them turn this off). */
    private val installStudyOnStart: Boolean = true,
) {
    private val appContext = context.applicationContext

    val settings = settingsStore?.let { SettingsRepository(it) } ?: SettingsRepository(appContext)
    val library = LibraryRepository(db)
    val annotations = AnnotationRepository(db, library)
    val writer = LibraryWriter(db)
    val exporter = CollectionExporter(db)
    val bundled = BundledLibrary(appContext, db, settings)
    val backup = BackupManager(db, settings, BuildConfig.VERSION_NAME)
    val dailyVerse = dailyVerseStore?.let { DailyVerseManager(it, library, settings, clock) }
        ?: DailyVerseManager(appContext, library, settings)
    /** The interlinear Study texts (1.4.0): their installation, words, lexicon and search. */
    val studyLibrary = StudyLibrary(appContext, db, settings)
    val study = StudyRepository(db, library)

    /** Reads files of every supported format into a reviewable draft. */
    val documents by lazy { DocumentImporter(appContext) }

    /** Every list and picker of texts uses this order: the user's custom order, or the chosen automatic sort. */
    val orderedCollections: Flow<List<CollectionEntity>> =
        combine(library.collections, settings.librarySort) { cols, sort -> cols.sortedFor(sort) }

    /** The user's own collections of texts, each with its texts in the library's order. */
    val groups = GroupRepository(db)
    val textGroups: Flow<List<TextGroup>> = groups.groups(orderedCollections)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _ready = MutableStateFlow(false)
    /** True once the built-in library has been installed and a collection selected. */
    val ready: StateFlow<Boolean> = _ready

    private val _startupError = MutableStateFlow<String?>(null)
    val startupError: StateFlow<String?> = _startupError

    fun start() = scope.launch {
        run {
            try {
                reindexSearchIfNeeded()
                bundled.installNew()
                bundled.refreshChanged()
                retireReplacedBuiltIns()
                bundled.installDefaultGroups(groups)
                ensureCurrentCollection()
            } catch (e: Exception) {
                _startupError.value = e.message ?: e.toString()
            } finally {
                _ready.value = true
            }
        }
        // The Study texts are large; they are installed after the library is ready, without holding it up.
        if (installStudyOnStart) scope.launch { studyLibrary.installIfNeeded() }
        // The widget follows the selected translation: refresh it whenever that changes.
        scope.launch {
            settings.currentCollectionUid.filterNotNull().distinctUntilChanged().drop(1).collect {
                DailyVerseScheduler.refreshNow(appContext)
            }
        }
    }

    /** Rebuilds stored search text after an app update changes how text is normalised. */
    private suspend fun reindexSearchIfNeeded() {
        val stored = settings.searchVersion()
        if (stored == TextNormalizer.VERSION) return
        val dao = db.libraryDao()
        db.withTransaction {
            for (c in dao.getCollections()) for (v in dao.getVerseTexts(c.id)) {
                dao.updateSearchText(v.id, TextNormalizer.normalize(v.text))
            }
        }
        settings.setSearchVersion(TextNormalizer.VERSION)
    }

    /**
     * Removes built-in texts from earlier versions that have been replaced (see
     * [BundledLibrary.RETIRED]). Annotations move, book by book, to the replacement that
     * contains the same book, and the reading position follows, so nothing is lost.
     * Texts the user imported are never touched.
     */
    private suspend fun retireReplacedBuiltIns() {
        val dao = db.libraryDao()
        for ((oldUid, newUids) in BundledLibrary.RETIRED) {
            val old = dao.getCollectionByUid(oldUid) ?: continue
            if (old.sourceType != SourceType.BUNDLED) continue
            val replacements = newUids.mapNotNull { dao.getCollectionByUid(it) }
            val booksOf = replacements.associateWith { r -> dao.getBooks(r.id).map { it.name } }
            for ((r, books) in booksOf) annotations.moveAnnotationsOfBooks(oldUid, r, books)
            val pos = settings.position.first()
            if (pos != null && pos.collectionUid == oldUid) {
                val target = booksOf.entries.firstOrNull { (_, books) -> books.any { it.equals(pos.bookName, ignoreCase = true) } }?.key
                if (target != null) settings.setPosition(pos.copy(collectionUid = target.uid))
            }
            if (settings.currentCollectionUid.first() == oldUid) {
                replacements.firstOrNull()?.let { settings.setCurrentCollection(it.uid) }
            }
            dao.deleteCollection(old.id)
        }
    }

    /** Makes sure a valid collection is selected (preferring the Evangelion). */
    suspend fun ensureCurrentCollection() {
        val all = library.collections()
        if (all.isEmpty()) return
        val current = settings.currentCollectionUid.first()
        if (current == null || all.none { it.uid == current }) {
            val pick = all.firstOrNull { it.uid == DEFAULT_COLLECTION } ?: all.first()
            settings.setCurrentCollection(pick.uid)
        }
    }

    companion object {
        const val DEFAULT_COLLECTION = "true-testament-v7.6-evangelion"
    }
}
