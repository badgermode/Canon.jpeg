package com.canonlibrary.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.data.ChapterAnnotations
import com.canonlibrary.app.data.ChapterContent
import com.canonlibrary.app.data.ChapterLink
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.ReadingPosition
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.ui.ReaderRoute
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.data.db.StudyWordEntity
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.study.StudyWord
import com.canonlibrary.app.study.WordDetail
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(val content: ChapterContent, val focusVerse: String?, val token: Long) : ReaderState
    data class Missing(val message: String) : ReaderState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(private val c: AppContainer, route: ReaderRoute) : ViewModel() {

    private data class Location(val collectionUid: String, val book: String, val chapter: Int, val verse: String?)

    private val location = MutableStateFlow(Location(route.collectionUid, route.book, route.chapter, route.verse))

    val settings: StateFlow<ReaderSettings> =
        c.settings.readerSettings.stateIn(viewModelScope, SharingStarted.Eagerly, ReaderSettings())

    /** For the translation switcher, in the library's chosen order. */
    val collections: StateFlow<List<CollectionEntity>> =
        c.orderedCollections.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val state: StateFlow<ReaderState> = location.mapLatest { loc ->
        val col = c.library.collection(loc.collectionUid)
            ?: if (StudyTexts.isStudy(loc.collectionUid)) return@mapLatest ReaderState.Missing("The Study texts are still being prepared. Try again in a moment.")
            else c.library.collections().firstOrNull()
            ?: return@mapLatest ReaderState.Missing("No texts are installed. Import one in the Library.")
        var content = c.library.loadChapter(col, loc.book, loc.chapter)
        var focus = loc.verse
        if (content == null) {
            val pos = c.library.resolve(col, loc.book, loc.chapter, loc.verse)
                ?: return@mapLatest ReaderState.Missing("This collection has no chapters.")
            content = c.library.loadChapter(col, pos.bookName, pos.chapter)
                ?: return@mapLatest ReaderState.Missing("This chapter could not be found.")
            focus = pos.verseLabel
        }
        val label = focus?.takeIf { f -> content.verses.any { it.label == f } }
        storePosition(ReadingPosition(col.uid, content.book.name, content.chapter.number, label))
        ReaderState.Ready(content, label, System.nanoTime())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ReaderState.Loading)

    /** The Study reader keeps its own place, so it never changes the main reader's text or position. */
    private suspend fun storePosition(pos: ReadingPosition) {
        if (StudyTexts.isStudy(pos.collectionUid)) c.settings.setStudyPosition(pos) else c.settings.setPosition(pos)
    }

    /** True when reading a Study text: the interlinear words are shown above each verse. */
    val isStudy: StateFlow<Boolean> = state.map { s -> (s as? ReaderState.Ready)?.content?.collection?.sourceType == SourceType.STUDY }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StudyTexts.isStudy(route.collectionUid))

    /** The original-language words of the section, by block id (Study texts only). */
    val studyWords: StateFlow<Map<Long, List<StudyWord>>> = state.mapLatest { s ->
        val content = (s as? ReaderState.Ready)?.content ?: return@mapLatest emptyMap()
        if (content.collection.sourceType != SourceType.STUDY) emptyMap() else c.study.chapterWords(content.chapter.id)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val studyDisplay: StateFlow<SettingsRepository.StudyDisplay> =
        c.settings.studyDisplay.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.StudyDisplay())

    private val _word = MutableStateFlow<StudyWordEntity?>(null)

    /** The word whose sheet is open, with its dictionary entry, grammar and other occurrences. */
    val wordDetail: StateFlow<WordDetail?> = _word.mapLatest { w -> w?.let { c.study.detail(it) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun openWord(word: StudyWordEntity?) { _word.value = word }

    val annotations: StateFlow<ChapterAnnotations> = state.flatMapLatest { s ->
        if (s is ReaderState.Ready) {
            c.annotations.chapterAnnotations(s.content.collection.uid, s.content.book.name, s.content.chapter.number)
        } else {
            flowOf(ChapterAnnotations())
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ChapterAnnotations())

    private val _selected = MutableStateFlow<VerseEntity?>(null)
    val selected: StateFlow<VerseEntity?> = _selected

    private fun ready() = state.value as? ReaderState.Ready

    fun goTo(book: String, chapter: Int, verse: String?) {
        _selected.value = null
        location.value = location.value.copy(book = book, chapter = chapter, verse = verse)
    }

    fun goTo(link: ChapterLink) = goTo(link.bookName, link.chapterNumber, null)

    /** Switches translation while keeping the same book, chapter and verse where they exist. */
    fun switchCollection(target: CollectionEntity) {
        viewModelScope.launch {
            val s = ready()
            val verse = _selected.value?.label ?: s?.focusVerse
            val pos = c.library.resolve(target, s?.content?.book?.name, s?.content?.chapter?.number, verse) ?: return@launch
            c.settings.setCurrentCollection(target.uid)
            _selected.value = null
            location.value = Location(target.uid, pos.bookName, pos.chapter, pos.verseLabel)
        }
    }

    fun select(verse: VerseEntity?) {
        _selected.value = verse
        val s = ready() ?: return
        if (verse != null) savePosition(s.content, verse.label)
    }

    /** Remembers the verse at the top of the screen as the reading position. */
    fun onScrolledTo(label: String?) {
        val s = ready() ?: return
        if (_selected.value != null) return
        savePosition(s.content, label)
    }

    private fun savePosition(content: ChapterContent, label: String?) {
        viewModelScope.launch {
            storePosition(ReadingPosition(content.collection.uid, content.book.name, content.chapter.number, label))
        }
    }

    /** The reference stored with an annotation, including how the block is named (section, printed number, kind). */
    fun ref(v: VerseEntity): VerseRefColumns? {
        val s = ready() ?: return null
        return Refs.ref(s.content.collection, s.content.book, s.content.chapter, v)
    }

    fun toggleBookmark(v: VerseEntity) {
        val r = ref(v) ?: return
        viewModelScope.launch { c.annotations.toggleBookmark(r) }
    }

    fun setHighlight(v: VerseEntity, color: HighlightColor?) {
        val r = ref(v) ?: return
        viewModelScope.launch { c.annotations.setHighlight(r, color) }
    }

    /** "Luke 2:10", "Odes of Solomon – Ode 1:3", "Epistle to Diognetus – Chapter 5 – Paragraph 2". */
    fun reference(v: VerseEntity): String {
        val s = ready() ?: return v.printedLabel ?: ""
        return Refs.block(s.content.book, s.content.chapter, v)
    }

    /** Plain-text form used for copying and sharing. */
    fun shareText(v: VerseEntity): String {
        val s = ready() ?: return v.text
        return "“${v.text}”\n— ${reference(v)} (${s.content.collection.name})"
    }
}
