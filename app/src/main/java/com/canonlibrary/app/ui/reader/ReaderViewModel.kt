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

    val collections: StateFlow<List<CollectionEntity>> =
        c.library.collections.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val state: StateFlow<ReaderState> = location.mapLatest { loc ->
        val col = c.library.collection(loc.collectionUid) ?: c.library.collections().firstOrNull()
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
        c.settings.setPosition(ReadingPosition(col.uid, content.book.name, content.chapter.number, label))
        ReaderState.Ready(content, label, System.nanoTime())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ReaderState.Loading)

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
            c.settings.setPosition(ReadingPosition(content.collection.uid, content.book.name, content.chapter.number, label))
        }
    }

    fun ref(v: VerseEntity): VerseRefColumns? {
        val s = ready() ?: return null
        return VerseRefColumns(
            collectionUid = s.content.collection.uid,
            collectionName = s.content.collection.name,
            bookName = s.content.book.name,
            bookOrdinal = s.content.book.ordinal,
            chapter = s.content.chapter.number,
            verseLabel = v.label,
            verseSeq = v.seq,
            verseText = v.text,
        )
    }

    fun toggleBookmark(v: VerseEntity) {
        val r = ref(v) ?: return
        viewModelScope.launch { c.annotations.toggleBookmark(r) }
    }

    fun setHighlight(v: VerseEntity, color: HighlightColor?) {
        val r = ref(v) ?: return
        viewModelScope.launch { c.annotations.setHighlight(r, color) }
    }

    fun reference(v: VerseEntity): String {
        val s = ready() ?: return v.label
        return Refs.verse(s.content.book.name, s.content.chapter.number, v.label)
    }

    /** Plain-text form used for copying and sharing. */
    fun shareText(v: VerseEntity): String {
        val s = ready() ?: return v.text
        return "“${v.text}”\n— ${reference(v)} (${s.content.collection.name})"
    }
}
