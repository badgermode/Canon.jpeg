package com.canonlibrary.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class ReadingFont { SERIF, GARAMOND, SANS }

/**
 * How the library is listed. CUSTOM is the order the user arranged by dragging (stored in the
 * database); the other modes only change the view and never alter that order.
 */
enum class LibrarySort(val label: String) { CUSTOM("Custom order"), ALPHABETICAL("Alphabetical"), RECENT("Recently added") }

data class ReaderSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val fontSizeSp: Float = 19f,
    val lineSpacing: Float = 1.55f,
    val font: ReadingFont = ReadingFont.SERIF,
    val showHeadings: Boolean = true,
    val showMarkers: Boolean = true,
) {
    companion object {
        const val MIN_FONT = 14f
        const val MAX_FONT = 30f
        const val MIN_SPACING = 1.2f
        const val MAX_SPACING = 2.2f
    }
}

/** Where the reader was last: collection, book, chapter and (optionally) verse. */
data class ReadingPosition(
    val collectionUid: String,
    val bookName: String,
    val chapter: Int,
    val verseLabel: String? = null,
)

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.settingsStore)

    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val fontSize = floatPreferencesKey("font_size_sp")
        val lineSpacing = floatPreferencesKey("line_spacing")
        val font = stringPreferencesKey("reading_font")
        val showHeadings = booleanPreferencesKey("show_headings")
        val showMarkers = booleanPreferencesKey("show_markers")
        val currentCollection = stringPreferencesKey("current_collection_uid")
        val posCollection = stringPreferencesKey("position_collection_uid")
        val posBook = stringPreferencesKey("position_book")
        val posChapter = intPreferencesKey("position_chapter")
        val posVerse = stringPreferencesKey("position_verse")
        val bundledOffered = stringSetPreferencesKey("bundled_offered")
        /** "uid=revision" for each built-in text, as installed; texts installed before 1.3.1 have none (revision 1). */
        val bundledRevisions = stringSetPreferencesKey("bundled_revisions")
        /** The app's default collections already made once (1.3.2), so a deleted one is not made again. */
        val defaultGroupsOffered = stringSetPreferencesKey("default_groups_offered")
        val searchVersion = intPreferencesKey("search_normalizer_version")
        val librarySort = stringPreferencesKey("library_sort")
        val searchAll = booleanPreferencesKey("search_all_texts")
        /** "uid=revision" of each Study text whose words are fully installed (1.4.0). */
        val studyRevisions = stringSetPreferencesKey("study_revisions")
        val studyShowTransliteration = booleanPreferencesKey("study_show_transliteration")
        val studyShowGloss = booleanPreferencesKey("study_show_gloss")
        fun studyPosition(uid: String) = stringPreferencesKey("study_position_$uid")
    }

    val readerSettings: Flow<ReaderSettings> = store.data.map { p ->
        ReaderSettings(
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            fontSizeSp = (p[Keys.fontSize] ?: 19f).coerceIn(ReaderSettings.MIN_FONT, ReaderSettings.MAX_FONT),
            lineSpacing = (p[Keys.lineSpacing] ?: 1.55f).coerceIn(ReaderSettings.MIN_SPACING, ReaderSettings.MAX_SPACING),
            font = p[Keys.font]?.let { runCatching { ReadingFont.valueOf(it) }.getOrNull() } ?: ReadingFont.SERIF,
            showHeadings = p[Keys.showHeadings] ?: true,
            showMarkers = p[Keys.showMarkers] ?: true,
        )
    }

    /** The collection the user has chosen to read (null until the library is ready). */
    val currentCollectionUid: Flow<String?> = store.data.map { it[Keys.currentCollection] }

    val position: Flow<ReadingPosition?> = store.data.map { p ->
        val uid = p[Keys.posCollection] ?: return@map null
        val book = p[Keys.posBook] ?: return@map null
        val chapter = p[Keys.posChapter] ?: return@map null
        ReadingPosition(uid, book, chapter, p[Keys.posVerse])
    }

    suspend fun setThemeMode(mode: ThemeMode) = store.edit { it[Keys.theme] = mode.name }
    suspend fun setFontSize(sp: Float) = store.edit { it[Keys.fontSize] = sp.coerceIn(ReaderSettings.MIN_FONT, ReaderSettings.MAX_FONT) }
    suspend fun setLineSpacing(v: Float) = store.edit { it[Keys.lineSpacing] = v.coerceIn(ReaderSettings.MIN_SPACING, ReaderSettings.MAX_SPACING) }
    suspend fun setFont(font: ReadingFont) = store.edit { it[Keys.font] = font.name }
    suspend fun setShowHeadings(v: Boolean) = store.edit { it[Keys.showHeadings] = v }
    suspend fun setShowMarkers(v: Boolean) = store.edit { it[Keys.showMarkers] = v }

    suspend fun setCurrentCollection(uid: String) = store.edit { it[Keys.currentCollection] = uid }

    val librarySort: Flow<LibrarySort> = store.data.map { p ->
        p[Keys.librarySort]?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() } ?: LibrarySort.CUSTOM
    }
    suspend fun setLibrarySort(sort: LibrarySort) = store.edit { it[Keys.librarySort] = sort.name }

    /** Whether search looks through every text in the library rather than the one being read. */
    val searchAllTexts: Flow<Boolean> = store.data.map { it[Keys.searchAll] ?: false }
    suspend fun setSearchAllTexts(v: Boolean) = store.edit { it[Keys.searchAll] = v }

    suspend fun setPosition(pos: ReadingPosition) = store.edit {
        it[Keys.currentCollection] = pos.collectionUid
        it[Keys.posCollection] = pos.collectionUid
        it[Keys.posBook] = pos.bookName
        it[Keys.posChapter] = pos.chapter
        if (pos.verseLabel != null) it[Keys.posVerse] = pos.verseLabel else it.remove(Keys.posVerse)
    }

    // ---- Study (1.4.0) ------------------------------------------------------------
    // The Study reader keeps its own place in each study text, so reading there never changes the
    // main reader's text, position or the daily-verse widget.

    /** Where the Study reader was last in study text [uid]. */
    fun studyPosition(uid: String): Flow<ReadingPosition?> = store.data.map { p ->
        val parts = p[Keys.studyPosition(uid)]?.split('\u001F') ?: return@map null
        val chapter = parts.getOrNull(1)?.toIntOrNull() ?: return@map null
        ReadingPosition(uid, parts[0], chapter, parts.getOrNull(2)?.ifEmpty { null })
    }

    suspend fun setStudyPosition(pos: ReadingPosition) = store.edit {
        it[Keys.studyPosition(pos.collectionUid)] = listOf(pos.bookName, pos.chapter.toString(), pos.verseLabel ?: "").joinToString("\u001F")
    }

    data class StudyDisplay(val transliteration: Boolean = true, val gloss: Boolean = true)

    val studyDisplay: Flow<StudyDisplay> = store.data.map { p ->
        StudyDisplay(p[Keys.studyShowTransliteration] ?: true, p[Keys.studyShowGloss] ?: true)
    }
    suspend fun setStudyShowTransliteration(v: Boolean) = store.edit { it[Keys.studyShowTransliteration] = v }
    suspend fun setStudyShowGloss(v: Boolean) = store.edit { it[Keys.studyShowGloss] = v }

    suspend fun studyRevisions(): Map<String, Int> =
        (store.data.first()[Keys.studyRevisions] ?: emptySet()).mapNotNull { e ->
            val i = e.lastIndexOf('=')
            if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    suspend fun setStudyRevision(id: String, revision: Int?) = store.edit {
        val others = (it[Keys.studyRevisions] ?: emptySet()).filterNot { e -> e.substringBeforeLast('=') == id }.toSet()
        it[Keys.studyRevisions] = if (revision == null) others else others + "$id=$revision"
    }

    suspend fun searchVersion(): Int = store.data.first()[Keys.searchVersion] ?: 0
    suspend fun setSearchVersion(v: Int) = store.edit { it[Keys.searchVersion] = v }

    suspend fun bundledOffered(): Set<String> = store.data.first()[Keys.bundledOffered] ?: emptySet()

    /** The content revision of each built-in text as installed (absent: 1, the revision of 1.0–1.3.0). */
    suspend fun bundledRevisions(): Map<String, Int> =
        (store.data.first()[Keys.bundledRevisions] ?: emptySet()).mapNotNull { e ->
            val i = e.lastIndexOf('=')
            if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    suspend fun setBundledRevision(id: String, revision: Int) = store.edit {
        val others = (it[Keys.bundledRevisions] ?: emptySet()).filterNot { e -> e.substringBeforeLast('=') == id }
        it[Keys.bundledRevisions] = others.toSet() + "$id=$revision"
    }

    suspend fun defaultGroupsOffered(): Set<String> = store.data.first()[Keys.defaultGroupsOffered] ?: emptySet()

    suspend fun markDefaultGroupOffered(uid: String) = store.edit {
        it[Keys.defaultGroupsOffered] = (it[Keys.defaultGroupsOffered] ?: emptySet()) + uid
    }

    suspend fun markBundledOffered(id: String) = store.edit {
        it[Keys.bundledOffered] = (it[Keys.bundledOffered] ?: emptySet()) + id
    }

    // ---- backup support --------------------------------------------------------
    suspend fun snapshot(): Map<String, String> {
        val p = store.data.first()
        val out = LinkedHashMap<String, String>()
        p[Keys.theme]?.let { out["themeMode"] = it }
        p[Keys.fontSize]?.let { out["fontSizeSp"] = it.toString() }
        p[Keys.lineSpacing]?.let { out["lineSpacing"] = it.toString() }
        p[Keys.font]?.let { out["readingFont"] = it }
        p[Keys.showHeadings]?.let { out["showHeadings"] = it.toString() }
        p[Keys.showMarkers]?.let { out["showMarkers"] = it.toString() }
        p[Keys.currentCollection]?.let { out["currentCollectionUid"] = it }
        p[Keys.posCollection]?.let { out["positionCollectionUid"] = it }
        p[Keys.posBook]?.let { out["positionBook"] = it }
        p[Keys.posChapter]?.let { out["positionChapter"] = it.toString() }
        p[Keys.posVerse]?.let { out["positionVerse"] = it }
        p[Keys.librarySort]?.let { out["librarySort"] = it }
        p[Keys.searchAll]?.let { out["searchAllTexts"] = it.toString() }
        return out
    }

    suspend fun restore(values: Map<String, String>) = store.edit { p ->
        values["themeMode"]?.let { v -> runCatching { ThemeMode.valueOf(v) }.getOrNull()?.let { p[Keys.theme] = it.name } }
        values["fontSizeSp"]?.toFloatOrNull()?.let { p[Keys.fontSize] = it.coerceIn(ReaderSettings.MIN_FONT, ReaderSettings.MAX_FONT) }
        values["lineSpacing"]?.toFloatOrNull()?.let { p[Keys.lineSpacing] = it.coerceIn(ReaderSettings.MIN_SPACING, ReaderSettings.MAX_SPACING) }
        values["readingFont"]?.let { v -> runCatching { ReadingFont.valueOf(v) }.getOrNull()?.let { p[Keys.font] = it.name } }
        values["showHeadings"]?.toBooleanStrictOrNull()?.let { p[Keys.showHeadings] = it }
        values["showMarkers"]?.toBooleanStrictOrNull()?.let { p[Keys.showMarkers] = it }
        values["currentCollectionUid"]?.let { p[Keys.currentCollection] = it }
        values["positionCollectionUid"]?.let { p[Keys.posCollection] = it }
        values["positionBook"]?.let { p[Keys.posBook] = it }
        values["positionChapter"]?.toIntOrNull()?.let { p[Keys.posChapter] = it }
        values["positionVerse"]?.let { p[Keys.posVerse] = it }
        values["librarySort"]?.let { v -> runCatching { LibrarySort.valueOf(v) }.getOrNull()?.let { p[Keys.librarySort] = it.name } }
        values["searchAllTexts"]?.toBooleanStrictOrNull()?.let { p[Keys.searchAll] = it }
    }
}
