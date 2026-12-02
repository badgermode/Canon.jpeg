package com.canonlibrary.app.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.ChapterAnnotations
import com.canonlibrary.app.data.ChapterContent
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CommentaryEntity
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.ReaderRoute
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.CollectionPickerDialog
import com.canonlibrary.app.ui.components.PickerStep
import com.canonlibrary.app.ui.components.ReferencePickerDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.ui.theme.readingFontFamily
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.ui.study.StudyVerseItem
import com.canonlibrary.app.ui.study.StudyView
import com.canonlibrary.app.ui.study.WordSheet
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private sealed interface Item {
    val key: String
    data class BookIntro(val title: String, val text: String) : Item { override val key = "bookintro" }
    data class Heading(val content: ChapterContent) : Item { override val key = "heading" }
    data class ChapterIntro(val text: String) : Item { override val key = "chintro" }
    data class Empty(val content: ChapterContent) : Item { override val key = "empty" }
    data class Verse(val verse: VerseEntity) : Item { override val key = "v${verse.id}" }
    data class Summary(val text: String) : Item { override val key = "summary" }
    data class Commentary(val notes: List<CommentaryEntity>) : Item { override val key = "commentary" }
    data class Navigation(val content: ChapterContent) : Item { override val key = "nav" }
}

private fun itemsFor(content: ChapterContent): List<Item> = buildList {
    val bookIntro = content.book.intro
    if (content.isFirstOfBook && !bookIntro.isNullOrBlank()) add(Item.BookIntro("Introduction to ${content.book.name}", bookIntro))
    add(Item.Heading(content))
    content.chapter.intro?.takeIf { it.isNotBlank() }?.let { add(Item.ChapterIntro(it)) }
    if (content.verses.isEmpty()) add(Item.Empty(content))
    content.verses.forEach { add(Item.Verse(it)) }
    content.chapter.summary?.takeIf { it.isNotBlank() }?.let { add(Item.Summary(it)) }
    if (content.commentary.isNotEmpty()) add(Item.Commentary(content.commentary))
    add(Item.Navigation(content))
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ReaderScreen(container: AppContainer, nav: Nav, route: ReaderRoute) {
    val vm: ReaderViewModel = viewModel { ReaderViewModel(container, route) }
    val state by vm.state.collectAsState()
    val settings by vm.settings.collectAsState()
    val annotations by vm.annotations.collectAsState()
    val selected by vm.selected.collectAsState()
    val collections by vm.collections.collectAsState()
    val isStudy by vm.isStudy.collectAsState()
    val studyWords by vm.studyWords.collectAsState()
    val studyDisplay by vm.studyDisplay.collectAsState()
    val wordDetail by vm.wordDetail.collectAsState()
    var showPicker by remember { mutableStateOf(false) }
    var showCollections by remember { mutableStateOf(false) }
    var showTextSettings by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val ready = state as? ReaderState.Ready
    val content = ready?.content
    // "Romans 8" and "Psalm 23" name their work; "Ode 1" or "Introduction" are completed by the subtitle
    val title = content?.let { Refs.section(it.book, it.chapter) } ?: ""
    val subtitle = content?.let {
        val showsWork = title.startsWith(it.book.name, ignoreCase = true)
        listOfNotNull(
            it.book.name.takeIf { _ -> !showsWork && (it.book.chapterLabel != null || it.chapter.label != null) },
            it.collection.name.takeIf { n -> !n.equals(it.book.name, ignoreCase = true) || !showsWork },
        ).distinct().joinToString(" · ").ifEmpty { null }
    }

    Scaffold(
        topBar = {
            CanonTopBar(
                title = title,
                subtitle = subtitle,
                onBack = { nav.back() },
                onTitleClick = { if (content != null) showPicker = true },
                actions = {
                    // a Study text is read on its own: no translation switch, and search looks in it
                    if (!isStudy) IconButton(onClick = { showCollections = true }) { CIcon(R.drawable.ic_translate, "Switch translation") }
                    IconButton(onClick = { showTextSettings = true }) { CIcon(R.drawable.ic_format_size, "Text size") }
                    IconButton(onClick = { if (isStudy) nav.studySearch(route.collectionUid) else nav.search() }) { CIcon(R.drawable.ic_search, "Search") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        when (val s = state) {
            ReaderState.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            is ReaderState.Missing -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(s.message, textAlign = TextAlign.Center)
            }
            is ReaderState.Ready -> ChapterList(
                ready = s,
                study = StudyTexts.of(s.content.collection.uid)?.takeIf { isStudy }?.let { StudyView(it, studyWords, studyDisplay, vm::openWord) },
                settings = settings,
                annotations = annotations,
                selected = selected,
                padding = padding,
                onVerseClick = { v -> vm.select(if (selected?.id == v.id) null else v) },
                onNavigate = { link -> vm.goTo(link) },
                onScrolledTo = vm::onScrolledTo,
            )
        }
    }

    // ---- verse actions -----------------------------------------------------------------
    val sel = selected
    if (sel != null && content != null) {
        VerseActionsSheet(
            content = content,
            verse = sel,
            annotations = annotations,
            reference = vm.reference(sel),
            onDismiss = { vm.select(null) },
            onToggleBookmark = { vm.toggleBookmark(sel) },
            onHighlight = { vm.setHighlight(sel, it) },
            onNewNote = {
                vm.select(null)
                nav.newNote(content.collection.uid, content.book.name, content.chapter.number, sel.label)
            },
            onEditNote = { uid -> vm.select(null); nav.editNote(uid) },
            onCopy = {
                copyToClipboard(context, vm.shareText(sel))
                vm.select(null)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) scope.launch { snackbar.showSnackbar("Verse copied") }
            },
            onShare = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.shareText(sel))
                context.startActivity(Intent.createChooser(send, null))
                vm.select(null)
            },
        )
    }

    if (showPicker && content != null) {
        ReferencePickerDialog(
            container = container,
            collection = content.collection,
            initialBook = content.book.name,
            initialChapter = content.chapter.number,
            startStep = PickerStep.CHAPTER,
            onDismiss = { showPicker = false },
            onPick = { b, c, v -> vm.goTo(b, c, v) },
        )
    }
    if (showCollections) {
        CollectionPickerDialog(collections, content?.collection?.uid, onPick = { vm.switchCollection(it) }, onDismiss = { showCollections = false })
    }
    if (showTextSettings) {
        TextSettingsSheet(container, settings, study = isStudy) { showTextSettings = false }
    }
    val detail = wordDetail
    val studyText = StudyTexts.of(content?.collection?.uid)
    if (detail != null && studyText != null) {
        WordSheet(
            detail = detail,
            text = studyText,
            onDismiss = { vm.openWord(null) },
            onOpenVerse = { v -> vm.openWord(null); vm.goTo(v.bookName, v.chapterNumber, v.verse.label) },
            onShowAll = { key -> vm.openWord(null); nav.studySearch(studyText.uid, key) },
        )
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun ChapterList(
    ready: ReaderState.Ready,
    study: StudyView?,
    settings: ReaderSettings,
    annotations: ChapterAnnotations,
    selected: VerseEntity?,
    padding: PaddingValues,
    onVerseClick: (VerseEntity) -> Unit,
    onNavigate: (com.canonlibrary.app.data.ChapterLink) -> Unit,
    onScrolledTo: (String?) -> Unit,
) {
    val content = ready.content
    val items = remember(content) { itemsFor(content) }
    val listState = remember(ready.token) { androidx.compose.foundation.lazy.LazyListState() }
    var focused by remember(ready.token) { mutableStateOf(ready.focusVerse) }
    val contextAbove = with(LocalDensity.current) { 120.dp.roundToPx() }

    LaunchedEffect(ready.token) {
        val target = ready.focusVerse
        if (target != null) {
            val index = items.indexOfFirst { it is Item.Verse && it.verse.label == target }
            // leave a little of the preceding text visible above the verse
            if (index >= 0) listState.scrollToItem(maxOf(0, index), scrollOffset = -contextAbove)
            delay(1600)
            focused = null
        }
    }
    LaunchedEffect(ready.token) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .debounce(700)
            .collect { first ->
                val label = items.drop(first).firstNotNullOfOrNull { (it as? Item.Verse)?.verse?.label }
                if (first > 0) onScrolledTo(label)
            }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(items, key = { _, it -> it.key }) { _, item ->
            when (item) {
                is Item.BookIntro -> Collapsible(item.title, item.text, settings, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                is Item.Heading -> ChapterHeading(item.content, settings)
                is Item.ChapterIntro -> {
                    val text = item.text
                    if (text.length <= 320) {
                        Text(
                            text,
                            style = TextStyle(
                                fontFamily = readingFontFamily(settings.font),
                                fontSize = (effectiveFontSize(settings).value * 0.8f).sp,
                                fontStyle = FontStyle.Italic,
                                color = LocalCanonColors.current.muted,
                                textAlign = TextAlign.Center,
                                lineHeight = (effectiveFontSize(settings).value * 1.15f).sp,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Collapsible("Chapter introduction", text, settings, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    }
                }
                is Item.Empty -> EmptySection(item.content, onNavigate)
                is Item.Verse -> if (study != null) {
                    val v = item.verse
                    StudyVerseItem(
                        verse = v,
                        study = study,
                        settings = settings,
                        highlight = annotations.highlights[v.label],
                        bookmarked = v.label in annotations.bookmarks,
                        noteCount = annotations.notes[v.label]?.size ?: 0,
                        selected = selected?.id == v.id,
                        focused = focused == v.label,
                        onClick = { onVerseClick(v) },
                    )
                } else {
                    val v = item.verse
                    VerseItem(
                        verse = v,
                        settings = settings,
                        highlight = annotations.highlights[v.label],
                        bookmarked = v.label in annotations.bookmarks,
                        noteCount = annotations.notes[v.label]?.size ?: 0,
                        selected = selected?.id == v.id,
                        focused = focused == v.label,
                        onClick = { onVerseClick(v) },
                    )
                }
                is Item.Summary -> Text(
                    item.text,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = LocalCanonColors.current.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp),
                )
                is Item.Commentary -> CommentaryBlock(item.notes, content, settings)
                is Item.Navigation -> ChapterNavigation(item.content, onNavigate)
            }
        }
    }
}

@Composable
private fun ChapterHeading(content: ChapterContent, settings: ReaderSettings) {
    val book = content.book
    val ch = content.chapter
    val wholeText = ch.kind == SectionKind.TEXT
    val heading = when {
        wholeText -> book.name
        ch.label == null -> "${book.chapterLabel ?: "Chapter"} ${ch.number}"
        else -> Refs.section(book, ch)
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!wholeText) {
            Text(
                (listOf(book.name) + content.ancestors).joinToString("  ·  ").uppercase(),
                style = TextStyle(fontSize = 11.sp, letterSpacing = 2.sp, color = LocalCanonColors.current.muted, textAlign = TextAlign.Center),
            )
        }
        Text(
            heading,
            style = TextStyle(
                fontFamily = readingFontFamily(settings.font),
                fontSize = (effectiveFontSize(settings).value * 1.45f).sp,
                color = MaterialTheme.colorScheme.onBackground,
            ),
            modifier = Modifier.padding(top = 4.dp),
        )
        if (content.isFirstOfBook || wholeText) {
            book.author?.let {
                Text(
                    "by $it",
                    style = TextStyle(
                        fontFamily = readingFontFamily(settings.font),
                        fontSize = (effectiveFontSize(settings).value * 0.8f).sp,
                        color = LocalCanonColors.current.muted,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        ch.title?.let {
            Text(
                it,
                style = TextStyle(
                    fontFamily = readingFontFamily(settings.font),
                    fontSize = (effectiveFontSize(settings).value * 0.95f).sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Box(Modifier.padding(top = 12.dp).width(48.dp).height(1.dp).background(MaterialTheme.colorScheme.outline))
    }
}

@Composable
private fun Collapsible(title: String, text: String, settings: ReaderSettings, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(title, Modifier.weight(1f))
                CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, if (open) "Collapse" else "Expand", Modifier.size(20.dp))
            }
            if (open) {
                Spacer(Modifier.height(8.dp))
                LightMarkup(text, settings)
            }
        }
    }
}

/** Renders introduction text: "## " lines as headings, "• " lines as bullets, blank lines as paragraph breaks. */
@Composable
private fun LightMarkup(text: String, settings: ReaderSettings) {
    val family = readingFontFamily(settings.font)
    val base = effectiveFontSize(settings).value * 0.86f
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        text.split("\n\n").forEach { para ->
            val p = para.trim()
            when {
                p.startsWith("## ") -> Text(
                    p.removePrefix("## "),
                    style = TextStyle(fontFamily = family, fontSize = (base * 1.08f).sp, color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.padding(top = 6.dp),
                )
                p.startsWith("• ") -> Row {
                    Text("•  ", style = TextStyle(fontFamily = family, fontSize = base.sp, color = LocalCanonColors.current.muted))
                    Text(p.removePrefix("• "), style = TextStyle(fontFamily = family, fontSize = base.sp, lineHeight = (base * 1.45f).sp, color = MaterialTheme.colorScheme.onSurface))
                }
                p.isNotEmpty() -> Text(
                    p,
                    style = TextStyle(fontFamily = family, fontSize = base.sp, lineHeight = (base * 1.5f).sp, color = MaterialTheme.colorScheme.onSurface),
                )
            }
        }
    }
}

/** A section without text of its own: a heading that groups the sections below it, or an empty chapter. */
@Composable
private fun EmptySection(content: ChapterContent, onNavigate: (com.canonlibrary.app.data.ChapterLink) -> Unit) {
    val word = Refs.sectionWord(content.book, content.chapter)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (content.children.isNotEmpty()) "This heading groups the following:" else "This $word has no text in this collection.",
            style = MaterialTheme.typography.bodyLarge,
            fontStyle = FontStyle.Italic,
            color = LocalCanonColors.current.muted,
            textAlign = TextAlign.Center,
        )
        content.children.forEach { link ->
            OutlinedButton(onClick = { onNavigate(link) }, modifier = Modifier.fillMaxWidth()) {
                Text(link.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CommentaryBlock(notes: List<CommentaryEntity>, content: ChapterContent, settings: ReaderSettings) {
    val byKey = remember(content) { content.verses.associateBy { it.label } }
    fun name(key: String) = byKey[key]?.let { Refs.blockName(it) } ?: "v. $key"
    var open by remember { mutableStateOf(false) }
    val family = readingFontFamily(settings.font)
    val base = effectiveFontSize(settings).value * 0.8f
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).animateContentSize(),
    ) {
        Column(Modifier.clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Footnotes in this ${Refs.sectionWord(content.book, content.chapter)} (${notes.size})", Modifier.weight(1f))
                CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, if (open) "Collapse" else "Expand", Modifier.size(20.dp))
            }
            if (open) {
                notes.forEach { n ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (n.fromLabel == n.toLabel) name(n.fromLabel) else "${name(n.fromLabel)} – ${name(n.toLabel).removePrefix("v. ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = LocalCanonColors.current.verseNumber,
                    )
                    Text(n.text, style = TextStyle(fontFamily = family, fontSize = base.sp, lineHeight = (base * 1.45f).sp, color = MaterialTheme.colorScheme.onSurface))
                }
            }
        }
    }
}

@Composable
private fun ChapterNavigation(content: ChapterContent, onNavigate: (com.canonlibrary.app.data.ChapterLink) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val prev = content.previous
        val next = content.next
        OutlinedButton(onClick = { prev?.let(onNavigate) }, enabled = prev != null, modifier = Modifier.weight(1f)) {
            CIcon(R.drawable.ic_chevron_left, null, Modifier.size(18.dp))
            Text(prev?.title ?: "Beginning", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = { next?.let(onNavigate) }, enabled = next != null, modifier = Modifier.weight(1f)) {
            Text(next?.title ?: "End", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            CIcon(R.drawable.ic_chevron_right, null, Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VerseActionsSheet(
    content: ChapterContent,
    verse: VerseEntity,
    annotations: ChapterAnnotations,
    reference: String,
    onDismiss: () -> Unit,
    onToggleBookmark: () -> Unit,
    onHighlight: (HighlightColor?) -> Unit,
    onNewNote: () -> Unit,
    onEditNote: (String) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val extras = LocalCanonColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val bookmarked = verse.label in annotations.bookmarks
    val currentHighlight = annotations.highlights[verse.label]
    val notes = annotations.notes[verse.label].orEmpty()
    val byKey = remember(content) { content.verses.associateBy { it.label } }
    fun name(key: String) = byKey[key]?.let { Refs.blockName(it) } ?: "v. $key"
    val commentary = content.commentary.filter { verse.ordinal in it.fromOrdinal..it.toOrdinal }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(reference, style = MaterialTheme.typography.titleLarge)
                Text(content.collection.name, style = MaterialTheme.typography.labelMedium, color = extras.muted)
            }
            Text(
                verse.text.replace('\n', ' '),
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = extras.muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SheetAction(if (bookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark, if (bookmarked) "Bookmarked" else "Bookmark", onToggleBookmark)
                SheetAction(R.drawable.ic_note_add, "Add note", onNewNote)
                SheetAction(R.drawable.ic_copy, "Copy", onCopy)
                SheetAction(R.drawable.ic_share, "Share", onShare)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel("Highlight")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                HighlightColor.entries.forEach { color ->
                    val chosen = currentHighlight == color
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(extras.highlightSwatch.getValue(color))
                            .then(if (chosen) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable(onClickLabel = if (chosen) "Remove highlight" else "Highlight ${color.label.lowercase()}") {
                                onHighlight(if (chosen) null else color)
                            }
                            .semantics { contentDescription = "${color.label} highlight" + if (chosen) " (selected)" else "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (chosen) CIcon(R.drawable.ic_check, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.surface)
                    }
                }
                if (currentHighlight != null) {
                    TextButton(onClick = { onHighlight(null) }) { Text("Remove") }
                }
            }
            if (notes.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionLabel("Your notes")
                notes.forEach { n ->
                    Surface(
                        onClick = { onEditNote(n.uid) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(n.body, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                    }
                }
            }
            if (commentary.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionLabel("Footnotes")
                commentary.forEach { n ->
                    Text(
                        if (n.fromLabel == n.toLabel) name(n.fromLabel) else "${name(n.fromLabel)} – ${name(n.toLabel).removePrefix("v. ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = extras.verseNumber,
                    )
                    Text(n.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun SheetAction(icon: Int, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CIcon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText("Verse", text))
}
