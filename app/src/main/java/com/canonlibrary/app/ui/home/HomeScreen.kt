package com.canonlibrary.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.ReadingPosition
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.CollectionPickerDialog
import com.canonlibrary.app.ui.components.PickerStep
import com.canonlibrary.app.ui.components.ReferencePickerDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.components.SelectorField
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ContinueInfo(val position: ReadingPosition, val reference: String, val preview: String?, val chapterLabel: String?)

data class GoTo(val book: String, val chapter: Int, val verse: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    val collections = c.library.collections.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val current: StateFlow<CollectionEntity?> = combine(collections, c.settings.currentCollectionUid) { cols, uid ->
        cols.firstOrNull { it.uid == uid } ?: cols.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The saved reading position, expressed in the currently selected collection. */
    val continueInfo: StateFlow<ContinueInfo?> = combine(current, c.settings.position) { col, pos -> col to pos }
        .mapLatest { (col, pos) ->
            col ?: return@mapLatest null
            val resolved = c.library.resolve(col, pos?.bookName, pos?.chapter, pos?.verseLabel) ?: return@mapLatest null
            val content = c.library.loadChapter(col, resolved.bookName, resolved.chapter)
            val verse = content?.verses?.firstOrNull { it.label == resolved.verseLabel } ?: content?.verses?.firstOrNull()
            val ref = if (resolved.verseLabel != null) Refs.verse(resolved.bookName, resolved.chapter, resolved.verseLabel)
            else content?.let { Refs.chapterTitle(it.book.name, it.book.chapterLabel, it.chapter.number) }
                ?: "${resolved.bookName} ${resolved.chapter}"
            ContinueInfo(resolved, ref, verse?.text, content?.book?.chapterLabel)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val counts = combine(c.annotations.bookmarks(), c.annotations.notes(), c.annotations.highlights()) { b, n, h ->
        Triple(b.size, n.size, h.size)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Triple(0, 0, 0))

    private val _goto = MutableStateFlow<GoTo?>(null)
    val goto: StateFlow<GoTo?> = combine(_goto, continueInfo) { g, ci ->
        g ?: ci?.let { GoTo(it.position.bookName, it.position.chapter, it.position.verseLabel) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setGoTo(g: GoTo) { _goto.value = g }

    fun selectCollection(col: CollectionEntity) {
        viewModelScope.launch {
            val pos = continueInfo.value?.position
            val resolved = c.library.resolve(col, pos?.bookName, pos?.chapter, pos?.verseLabel)
            if (resolved != null) c.settings.setPosition(resolved) else c.settings.setCurrentCollection(col.uid)
            _goto.value = null
        }
    }
}

@Composable
fun HomeScreen(container: AppContainer, nav: Nav) {
    val vm: HomeViewModel = viewModel { HomeViewModel(container) }
    val collections by vm.collections.collectAsState()
    val current by vm.current.collectAsState()
    val cont by vm.continueInfo.collectAsState()
    val counts by vm.counts.collectAsState()
    val goto by vm.goto.collectAsState()
    val startupError by container.startupError.collectAsState()
    var showCollections by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<PickerStep?>(null) }
    val muted = LocalCanonColors.current.muted

    Scaffold(
        topBar = {
            CanonTopBar(title = "Gospel", actions = {
                IconButton(onClick = nav::search) { CIcon(R.drawable.ic_search, "Search") }
                IconButton(onClick = nav::settings) { CIcon(R.drawable.ic_settings, "Settings") }
            })
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (collections.isEmpty()) {
                Text("Your library is empty.", style = MaterialTheme.typography.titleMedium)
                Text("Import a PDF or JSON text in the Library.", color = muted)
                OutlinedButton(onClick = nav::library) { Text("Open Library") }
                return@Column
            }

            startupError?.let { msg ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Some built-in texts could not be installed: $msg. You can retry from the Library.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            SelectorField(label = "Reading", value = current?.name ?: "—", modifier = Modifier.fillMaxWidth()) {
                showCollections = true
            }

            // ---- Continue reading -------------------------------------------------------
            Surface(
                onClick = { cont?.let { nav.reader(it.position.collectionUid, it.position.bookName, it.position.chapter, it.position.verseLabel) } },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Continue reading")
                    Text(cont?.reference ?: "—", style = MaterialTheme.typography.headlineSmall)
                    cont?.preview?.let {
                        Text(
                            it.replace('\n', ' '),
                            style = MaterialTheme.typography.bodyLarge,
                            fontStyle = FontStyle.Italic,
                            color = muted,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        FilledTonalButton(onClick = {
                            cont?.let { nav.reader(it.position.collectionUid, it.position.bookName, it.position.chapter, it.position.verseLabel) }
                        }) {
                            CIcon(R.drawable.ic_menu_book, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(8.dp))
                            Text("Continue")
                        }
                    }
                }
            }

            // ---- Go to ---------------------------------------------------------------------
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Go to")
                val g = goto
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorField("Book", g?.book ?: "—", Modifier.weight(2f)) { picker = PickerStep.BOOK }
                    SelectorField(cont?.chapterLabel ?: "Chapter", g?.chapter?.toString() ?: "—", Modifier.weight(1.1f)) { picker = PickerStep.CHAPTER }
                    SelectorField("Verse", g?.verse ?: "—", Modifier.weight(1f)) { picker = PickerStep.VERSE }
                }
                OutlinedButton(
                    onClick = { val cur = current; if (g != null && cur != null) nav.reader(cur.uid, g.book, g.chapter, g.verse) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = nav::random, modifier = Modifier.weight(1f).height(52.dp)) {
                    CIcon(R.drawable.ic_shuffle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.width(8.dp)); Text("Random verse")
                }
                FilledTonalButton(onClick = nav::search, modifier = Modifier.weight(1f).height(52.dp)) {
                    CIcon(R.drawable.ic_search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.width(8.dp)); Text("Search")
                }
            }

            Column {
                SectionLabel("Your study", Modifier.padding(bottom = 4.dp))
                HomeLink(R.drawable.ic_bookmark, "Bookmarks", counts.first.toString(), nav::bookmarks)
                HomeLink(R.drawable.ic_note, "Notes", counts.second.toString(), nav::notes)
                HomeLink(R.drawable.ic_highlighter, "Highlights", counts.third.toString(), nav::highlights)
                HomeLink(R.drawable.ic_library, "Library", "${collections.size} ${if (collections.size == 1) "text" else "texts"}", nav::library)
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showCollections) {
        CollectionPickerDialog(collections, current?.uid, onPick = vm::selectCollection, onDismiss = { showCollections = false })
    }
    val step = picker
    val col = current
    if (step != null && col != null) {
        ReferencePickerDialog(
            container = container,
            collection = col,
            initialBook = goto?.book,
            initialChapter = goto?.chapter,
            startStep = step,
            onDismiss = { picker = null },
            onPick = { b, ch, v -> vm.setGoTo(GoTo(b, ch, v)) },
        )
    }
}

@Composable
private fun HomeLink(icon: Int, title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            CIcon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = LocalCanonColors.current.muted)
            Spacer(Modifier.width(4.dp))
            CIcon(R.drawable.ic_chevron_right, null, Modifier.size(20.dp))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
