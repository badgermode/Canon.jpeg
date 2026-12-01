package com.canonlibrary.app.ui.annotations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.AnnotationItem
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.BookmarkEntity
import com.canonlibrary.app.data.db.HighlightEntity
import com.canonlibrary.app.data.db.NoteEntity
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.ConfirmDialog
import com.canonlibrary.app.ui.components.EmptyState
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.util.TextNormalizer
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Newest first, or in reference order: texts in the library's order (removed texts last), then work, section and block. */
private fun <T> sortItems(items: List<AnnotationItem<T>>, bibleOrder: Boolean, libraryRank: Map<String, Int>): List<AnnotationItem<T>> =
    if (!bibleOrder) items
    else items.sortedWith(
        compareBy(
            { libraryRank[it.ref.collectionUid] ?: Int.MAX_VALUE }, { it.ref.collectionName.lowercase() },
            { it.ref.bookOrdinal }, { it.ref.verseSeq }, { it.ref.chapter },
        ),
    )

@Composable
private fun rememberLibraryRank(container: AppContainer): Map<String, Int> {
    val order by container.orderedCollections.collectAsState(initial = emptyList())
    return remember(order) { order.withIndex().associate { it.value.uid to it.index } }
}

@Composable
private fun SortToggle(bibleOrder: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        CIcon(if (bibleOrder) R.drawable.ic_menu_book else R.drawable.ic_history, if (bibleOrder) "Sorted by reference" else "Sorted newest first")
    }
}

/** Opens an annotation's verse, or explains why it cannot be opened. */
private fun open(nav: Nav, item: AnnotationItem<*>, onOrphan: () -> Unit) {
    if (item.orphaned) onOrphan() else nav.reader(item.ref.collectionUid, item.ref.bookName, item.ref.chapter, item.ref.verseLabel)
}

@Composable
private fun RefHeader(ref: VerseRefColumns, orphaned: Boolean, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            Refs.annotation(ref),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (orphaned) "${ref.collectionName} · collection removed" else ref.collectionName,
            style = MaterialTheme.typography.labelMedium,
            color = if (orphaned) MaterialTheme.colorScheme.error else LocalCanonColors.current.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = LocalCanonColors.current.muted)
        }
    }
}

private const val ORPHAN_MESSAGE = "That collection is no longer installed. Its annotations are kept; you can move them to another collection in the Library."

@Composable
fun BookmarksScreen(container: AppContainer, nav: Nav) {
    val items by container.annotations.bookmarks().collectAsState(initial = null)
    var bibleOrder by rememberSaveable { mutableStateOf(false) }
    val rank = rememberLibraryRank(container)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = { CanonTopBar("Bookmarks", onBack = { nav.back() }, actions = { SortToggle(bibleOrder) { bibleOrder = !bibleOrder } }) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = items ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState("No bookmarks yet", "Tap a verse or paragraph while reading and choose Bookmark.", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(sortItems(list, bibleOrder, rank), key = { it.value.uid }) { item ->
                AnnotationRow(
                    onClick = { open(nav, item) { scope.launch { snackbar.showSnackbar(ORPHAN_MESSAGE) } } },
                    onDelete = {
                        val b: BookmarkEntity = item.value
                        scope.launch {
                            container.annotations.removeBookmark(b.uid)
                            if (snackbar.showSnackbar("Bookmark removed", actionLabel = "Undo") == SnackbarResult.ActionPerformed) {
                                container.annotations.toggleBookmark(b.ref)
                            }
                        }
                    },
                    deleteLabel = "Remove bookmark",
                ) {
                    RefHeader(item.ref, item.orphaned)
                    VerseSnippet(item.ref.verseText)
                }
            }
        }
    }
}

@Composable
fun HighlightsScreen(container: AppContainer, nav: Nav) {
    val items by container.annotations.highlights().collectAsState(initial = null)
    var bibleOrder by rememberSaveable { mutableStateOf(false) }
    val rank = rememberLibraryRank(container)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val extras = LocalCanonColors.current
    Scaffold(
        topBar = { CanonTopBar("Highlights", onBack = { nav.back() }, actions = { SortToggle(bibleOrder) { bibleOrder = !bibleOrder } }) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = items ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState("No highlights yet", "Tap a verse or paragraph while reading and choose a highlight colour.", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(sortItems(list, bibleOrder, rank), key = { it.value.uid }) { item ->
                val h: HighlightEntity = item.value
                val color = HighlightColor.of(h.color) ?: HighlightColor.AMBER
                AnnotationRow(
                    onClick = { open(nav, item) { scope.launch { snackbar.showSnackbar(ORPHAN_MESSAGE) } } },
                    onDelete = {
                        scope.launch {
                            container.annotations.removeHighlight(h.uid)
                            if (snackbar.showSnackbar("Highlight removed", actionLabel = "Undo") == SnackbarResult.ActionPerformed) {
                                container.annotations.setHighlight(h.ref, color)
                            }
                        }
                    },
                    deleteLabel = "Remove highlight",
                    leading = {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(extras.highlightSwatch.getValue(color)))
                    },
                ) {
                    RefHeader(item.ref, item.orphaned)
                    Text(
                        item.ref.verseText.replace('\n', ' '),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.background(extras.highlight.getValue(color)).padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun NotesScreen(container: AppContainer, nav: Nav) {
    val items by container.annotations.notes().collectAsState(initial = null)
    var bibleOrder by rememberSaveable { mutableStateOf(false) }
    val rank = rememberLibraryRank(container)
    var query by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<NoteEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = { CanonTopBar("Notes", onBack = { nav.back() }, actions = { SortToggle(bibleOrder) { bibleOrder = !bibleOrder } }) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = items ?: return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (list.isEmpty()) {
                EmptyState("No notes yet", "Tap a verse or paragraph while reading and choose Add note.")
                return@Column
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search your notes") },
                leadingIcon = { CIcon(R.drawable.ic_search, null, Modifier.size(20.dp)) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { CIcon(R.drawable.ic_close, "Clear") } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val terms = TextNormalizer.normalize(query).split(' ').filter { it.isNotBlank() }
            val filtered = sortItems(list, bibleOrder, rank).filter { item ->
                if (terms.isEmpty()) true else {
                    val hay = TextNormalizer.normalize(item.value.body + " " + item.ref.verseText + " " + Refs.annotation(item.ref) + " " + item.ref.collectionName)
                    terms.all { it in hay }
                }
            }
            if (filtered.isEmpty()) {
                EmptyState("No matching notes", "Try other words.")
                return@Column
            }
            val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(filtered, key = { it.value.uid }) { item ->
                    val note: NoteEntity = item.value
                    AnnotationRow(
                        onClick = { nav.editNote(note.uid) },
                        onDelete = { toDelete = note },
                        deleteLabel = "Delete note",
                        secondaryAction = if (!item.orphaned) ({ open(nav, item) {} }) else null,
                    ) {
                        RefHeader(item.ref, item.orphaned, fmt.format(Date(note.updatedAt)))
                        Text(note.body, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        VerseSnippet(item.ref.verseText, lines = 2)
                    }
                }
            }
        }
    }
    toDelete?.let { note ->
        ConfirmDialog(
            title = "Delete note?",
            text = "This note on ${Refs.annotation(note.ref)} will be deleted.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { scope.launch { container.annotations.deleteNote(note.uid) } },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun VerseSnippet(text: String, lines: Int = 3) {
    Text(
        text.replace('\n', ' '),
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = FontStyle.Italic,
        color = LocalCanonColors.current.muted,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun AnnotationRow(
    onClick: () -> Unit,
    onDelete: () -> Unit,
    deleteLabel: String,
    leading: (@Composable () -> Unit)? = null,
    secondaryAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            if (leading != null) {
                Box(Modifier.padding(top = 6.dp, end = 12.dp)) { leading() }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
            Column {
                if (secondaryAction != null) IconButton(onClick = secondaryAction) { CIcon(R.drawable.ic_open_in_new, "Open verse") }
                IconButton(onClick = onDelete) { CIcon(R.drawable.ic_delete, deleteLabel) }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(horizontal = 20.dp))
}
