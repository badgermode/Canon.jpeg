package com.canonlibrary.app.ui.library

import android.net.Uri
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.canonlibrary.app.data.TextGroup
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Checkbox
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.ReorderableItem
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.LibrarySort
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.OrphanGroup
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.BundledLibrary
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.CollectionPickerDialog
import com.canonlibrary.app.ui.components.ConfirmDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.components.countOf
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    /** The library in the chosen order (custom, alphabetical or recently added). */
    val collections = c.orderedCollections.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sort = c.settings.librarySort.stateIn(viewModelScope, SharingStarted.Eagerly, LibrarySort.CUSTOM)
    /** The user's own collections of texts. */
    val groups = c.textGroups.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val currentUid = c.settings.currentCollectionUid.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val orphans = c.annotations.orphanGroups().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    suspend fun bundled(): List<BundledLibrary.Bundled> = c.bundled.available()

    fun select(col: CollectionEntity) {
        viewModelScope.launch {
            val pos = c.settings.position.first()
            val resolved = c.library.resolve(col, pos?.bookName, pos?.chapter, pos?.verseLabel)
            if (resolved != null) c.settings.setPosition(resolved) else c.settings.setCurrentCollection(col.uid)
        }
    }

    fun remove(col: CollectionEntity) {
        viewModelScope.launch {
            c.library.deleteCollection(col.id)
            c.ensureCurrentCollection()
            messages.emit("${col.name} was removed. Its annotations were kept.")
        }
    }

    fun rename(col: CollectionEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            c.db.libraryDao().renameCollection(col.id, name.trim())
            c.annotations.renameCollectionIn(col.uid, name.trim())
        }
    }

    fun export(context: android.content.Context, col: CollectionEntity, uri: Uri) {
        viewModelScope.launch {
            try {
                val json = c.exporter.export(col.id)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) }
                        ?: error("Could not open the file for writing")
                }
                messages.emit("${col.name} was exported.")
            } catch (e: Exception) {
                messages.emit("Export failed: ${e.message}")
            }
        }
    }

    fun installBundled(b: BundledLibrary.Bundled) {
        viewModelScope.launch {
            try {
                c.bundled.install(b.asset)
                c.ensureCurrentCollection()
                messages.emit("${b.name} was installed.")
            } catch (e: Exception) {
                messages.emit("Could not install ${b.name}: ${e.message}")
            }
        }
    }

    suspend fun summary(col: CollectionEntity): String = c.library.summary(col)

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { c.settings.setLibrarySort(sort) }
    }

    /** Stores the custom order after a drag (only the order of the texts changes, nothing else). */
    fun saveOrder(ids: List<Long>) {
        viewModelScope.launch { c.library.reorderCollections(ids) }
    }

    /** Moves a text one place up or down in the custom order (the accessible alternative to dragging). */
    fun move(col: CollectionEntity, delta: Int) {
        val ids = collections.value.map { it.id }.toMutableList()
        val from = ids.indexOf(col.id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        saveOrder(ids)
    }

    /** Replaces the custom order with the order shown now (alphabetical or recently added): only when asked. */
    fun adoptShownOrder() {
        viewModelScope.launch {
            c.library.reorderCollections(collections.value.map { it.id })
            c.settings.setLibrarySort(LibrarySort.CUSTOM)
            messages.emit("This is now your custom order.")
        }
    }

    suspend fun works(col: CollectionEntity): List<BookEntity> = c.library.books(col.id)

    fun reorderWorks(col: CollectionEntity, bookIds: List<Long>) {
        viewModelScope.launch {
            try {
                c.library.reorderBooks(col, bookIds)
                messages.emit("The works of ${col.name} were reordered.")
            } catch (e: Exception) {
                messages.emit("The works could not be reordered: ${e.message}")
            }
        }
    }

    fun createGroup(name: String, uids: List<String>) {
        viewModelScope.launch {
            c.groups.create(name, uids)
            messages.emit("Collection \u201C${name.trim()}\u201D made. It is shown on the home screen.")
        }
    }

    /** Saves a collection's name and texts. Texts that are not installed at the moment stay in it. */
    fun saveGroup(group: TextGroup, name: String, installedUids: List<String>) {
        viewModelScope.launch {
            if (name.trim() != group.name) c.groups.rename(group.id, name)
            val notInstalled = group.memberUids - collections.value.map { it.uid }.toSet()
            c.groups.setTexts(group.id, installedUids + notInstalled)
        }
    }

    fun deleteGroup(group: TextGroup) {
        viewModelScope.launch {
            c.groups.delete(group.id)
            messages.emit("Collection \u201C${group.name}\u201D removed. Its texts are still in your library.")
        }
    }

    fun setGroupsOf(col: CollectionEntity, groupIds: Set<Long>) {
        viewModelScope.launch { c.groups.setGroupsOf(col.uid, groupIds) }
    }

    fun moveOrphans(group: OrphanGroup, target: CollectionEntity) {
        viewModelScope.launch {
            c.annotations.moveAnnotations(group.collectionUid, target)
            messages.emit("Annotations moved to ${target.name}.")
        }
    }
}

@Composable
fun LibraryScreen(container: AppContainer, nav: Nav) {
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val collections by vm.collections.collectAsState()
    val sort by vm.sort.collectAsState()
    val custom = sort == LibrarySort.CUSTOM
    val currentUid by vm.currentUid.collectAsState()
    val orphans by vm.orphans.collectAsState()
    val bundled by produceState<List<BundledLibrary.Bundled>>(emptyList(), collections) { value = vm.bundled() }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var toRemove by remember { mutableStateOf<CollectionEntity?>(null) }
    var toRename by remember { mutableStateOf<CollectionEntity?>(null) }
    var toExport by remember { mutableStateOf<CollectionEntity?>(null) }
    var moving by remember { mutableStateOf<OrphanGroup?>(null) }
    var reorderingWorks by remember { mutableStateOf<CollectionEntity?>(null) }
    val groups by vm.groups.collectAsState()
    var creatingGroup by remember { mutableStateOf<Set<String>?>(null) } // the texts to start with
    var editingGroup by remember { mutableStateOf<TextGroup?>(null) }
    var deletingGroup by remember { mutableStateOf<TextGroup?>(null) }
    var groupsOfText by remember { mutableStateOf<CollectionEntity?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    // the list being dragged: follows the database except while a drag is in progress
    var order by remember { mutableStateOf(collections) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(collections) { if (!dragging) order = collections }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val a = order.indexOfFirst { it.uid == from.key }
        val b = order.indexOfFirst { it.uid == to.key }
        if (a >= 0 && b >= 0) order = order.toMutableList().apply { add(b, removeAt(a)) }
    }
    val haptics = LocalHapticFeedback.current
    val summaries by produceState<Map<String, String>>(emptyMap(), collections) {
        value = collections.associate { it.uid to vm.summary(it) }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val col = toExport
        if (uri != null && col != null) vm.export(context, col, uri)
        toExport = null
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val muted = LocalCanonColors.current.muted
    val missingBundled = bundled.filter { b -> collections.none { it.uid == b.id } }

    Scaffold(
        topBar = {
            CanonTopBar("Library", onBack = { nav.back() }, actions = {
                Box {
                    IconButton(onClick = { sortMenu = true }) { CIcon(R.drawable.ic_sort, "Sort: ${sort.label}") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        LibrarySort.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                leadingIcon = { if (mode == sort) CIcon(R.drawable.ic_check, null) else Spacer(Modifier.size(24.dp)) },
                                onClick = { sortMenu = false; vm.setSort(mode) },
                            )
                        }
                        if (!custom) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Use this order as my custom order") },
                                onClick = { sortMenu = false; vm.adoptShownOrder() },
                            )
                        }
                    }
                }
            })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
            item(key = "installed") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    SectionLabel("Installed texts")
                    Text(
                        if (custom) "Long-press a text, or use its handle, and drag it to change the order."
                        else "Sorted ${if (sort == LibrarySort.ALPHABETICAL) "alphabetically" else "by when they were added"}. Your custom order is kept: choose Custom order in the sort menu to use it again.",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            itemsIndexed(order, key = { _, col -> col.uid }) { index, col ->
                ReorderableItem(reorderState, key = col.uid, enabled = custom) { isDragging ->
                    var menu by remember { mutableStateOf(false) }
                    val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag elevation")
                    val onDragStarted: (androidx.compose.ui.geometry.Offset) -> Unit = {
                        dragging = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    val onDragStopped: () -> Unit = {
                        dragging = false
                        vm.saveOrder(order.map { it.id })
                    }
                    Surface(
                        shadowElevation = elevation,
                        shape = RoundedCornerShape(12.dp),
                        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background,
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth()
                                    .then(if (custom) Modifier.longPressDraggableHandle(onDragStarted = onDragStarted, onDragStopped = onDragStopped) else Modifier)
                                    .clickable { vm.select(col) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = col.uid == currentUid, onClick = { vm.select(col) })
                                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                    Text(col.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        summaries[col.uid] ?: " ", // filled in a moment later; kept one line high meanwhile
                                        style = MaterialTheme.typography.bodySmall, color = muted,
                                    )
                                    Text(sourceLine(col), style = MaterialTheme.typography.bodySmall, color = muted)
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) { CIcon(R.drawable.ic_more_vert, "More for ${col.name}") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        if (custom) {
                                            DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { menu = false; vm.move(col, -1) })
                                            DropdownMenuItem(text = { Text("Move down") }, enabled = index < order.lastIndex, onClick = { menu = false; vm.move(col, +1) })
                                        }
                                        DropdownMenuItem(text = { Text("Collections…") }, leadingIcon = { CIcon(R.drawable.ic_library_add, null) }, onClick = { menu = false; groupsOfText = col })
                                        if (col.bookCount > 1) {
                                            DropdownMenuItem(text = { Text("Reorder works…") }, leadingIcon = { CIcon(R.drawable.ic_drag_indicator, null) }, onClick = { menu = false; reorderingWorks = col })
                                        }
                                        DropdownMenuItem(text = { Text("Export as JSON") }, leadingIcon = { CIcon(R.drawable.ic_download, null) }, onClick = {
                                            menu = false; toExport = col; exportLauncher.launch(col.name.replace(Regex("[^A-Za-z0-9 ._-]"), "") + ".json")
                                        })
                                        DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { CIcon(R.drawable.ic_edit, null) }, onClick = { menu = false; toRename = col })
                                        DropdownMenuItem(text = { Text("Remove…") }, leadingIcon = { CIcon(R.drawable.ic_delete, null) }, onClick = { menu = false; toRemove = col })
                                    }
                                }
                                if (custom) {
                                    CIcon(
                                        R.drawable.ic_drag_indicator,
                                        "Drag to reorder ${col.name}",
                                        Modifier.size(40.dp).padding(8.dp)
                                            .draggableHandle(onDragStarted = onDragStarted, onDragStopped = onDragStopped),
                                        tint = muted,
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            item(key = "groups-head") {
                Column(Modifier.padding(top = 24.dp, bottom = 4.dp)) {
                    SectionLabel("Collections")
                    Text(
                        "Group texts under a name of your own, for example Evangelion and Letters as \u201CTrue Testament\u201D. Your collections are listed on the home screen.",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            items(groups, key = { "g-" + it.uid }) { g ->
                var menu by remember { mutableStateOf(false) }
                Column {
                    Row(Modifier.fillMaxWidth().clickable { editingGroup = g }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CIcon(R.drawable.ic_library, null, Modifier.padding(horizontal = 12.dp).size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (g.texts.isEmpty()) "No texts yet" else g.texts.joinToString(" · ") { it.name },
                                style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { CIcon(R.drawable.ic_more_vert, "More for ${g.name}") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Edit…") }, leadingIcon = { CIcon(R.drawable.ic_edit, null) }, onClick = { menu = false; editingGroup = g })
                                DropdownMenuItem(text = { Text("Delete collection…") }, leadingIcon = { CIcon(R.drawable.ic_delete, null) }, onClick = { menu = false; deletingGroup = g })
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            item(key = "groups-new") {
                OutlinedButton(onClick = { creatingGroup = emptySet() }, modifier = Modifier.padding(top = 10.dp)) {
                    CIcon(R.drawable.ic_add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("New collection")
                }
            }
            item {
                Spacer(Modifier.height(20.dp))
                SectionLabel("Add a text")
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = { nav.import() }, modifier = Modifier.fillMaxWidth()) {
                    CIcon(R.drawable.ic_upload_file, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.width(8.dp)); Text("Import a file")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "PDF, EPUB, Word (DOCX and DOC), OpenDocument (ODT), RTF, HTML, Markdown, plain text, XML (OSIS, Zefania, TEI) and JSON. " +
                        "Files are read entirely on this phone; you see what was recognised, and can correct it, before anything is added. " +
                        "Scanned PDFs (pictures of pages) need text recognition in another program first.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            if (missingBundled.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel("Built-in texts not installed")
                }
                items(missingBundled, key = { "b-" + it.id }) { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(b.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { vm.installBundled(b) }) { Text("Install") }
                    }
                }
            }
            if (orphans.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel("Annotations from removed texts")
                    Text(
                        "These bookmarks, notes and highlights belong to texts that are no longer installed. They are kept, and you can move them onto another text (for example a newer edition).",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                items(orphans, key = { "o-" + it.collectionUid }) { g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.collectionName, style = MaterialTheme.typography.bodyLarge)
                            Text("${g.count} ${if (g.count == 1) "annotation" else "annotations"}", style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                        OutlinedButton(onClick = { moving = g }, enabled = collections.isNotEmpty()) { Text("Move to…") }
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    toRemove?.let { col ->
        ConfirmDialog(
            title = "Remove ${col.name}?",
            text = "Its text will be deleted from this phone. Your bookmarks, notes and highlights are kept and can be moved to another text later." +
                if (col.sourceType == SourceType.BUNDLED) " You can reinstall this built-in text at any time." else " To read it again you will need to import it again.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = { vm.remove(col) },
            onDismiss = { toRemove = null },
        )
    }
    toRename?.let { col ->
        var name by remember(col.uid) { mutableStateOf(col.name) }
        AlertDialog(
            onDismissRequest = { toRename = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(col, name); toRename = null }, enabled = name.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { toRename = null }) { Text("Cancel") } },
        )
    }
    moving?.let { g ->
        CollectionPickerDialog(collections, null, onPick = { vm.moveOrphans(g, it) }, onDismiss = { moving = null })
    }
    creatingGroup?.let { start ->
        GroupEditorDialog(
            title = "New collection",
            confirmLabel = "Make collection",
            initialName = "",
            texts = collections,
            initiallySelected = start,
            takenNames = groups.map { it.name.lowercase() }.toSet(),
            onConfirm = { name, uids -> vm.createGroup(name, uids) },
            onDismiss = { creatingGroup = null },
        )
    }
    editingGroup?.let { g ->
        GroupEditorDialog(
            title = "Edit collection",
            confirmLabel = "Save",
            initialName = g.name,
            texts = collections,
            initiallySelected = g.memberUids,
            takenNames = groups.filter { it.id != g.id }.map { it.name.lowercase() }.toSet(),
            onConfirm = { name, uids -> vm.saveGroup(g, name, uids) },
            onDismiss = { editingGroup = null },
        )
    }
    deletingGroup?.let { g ->
        ConfirmDialog(
            title = "Delete \u201C${g.name}\u201D?",
            text = "The collection is removed from the library and the home screen. Its texts are not deleted, and your bookmarks, notes and highlights are not affected.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { vm.deleteGroup(g) },
            onDismiss = { deletingGroup = null },
        )
    }
    groupsOfText?.let { col ->
        TextGroupsDialog(
            text = col,
            groups = groups,
            onSave = { ids -> vm.setGroupsOf(col, ids) },
            onNew = { groupsOfText = null; creatingGroup = setOf(col.uid) },
            onDismiss = { groupsOfText = null },
        )
    }
    reorderingWorks?.let { col ->
        ReorderWorksDialog(col, load = { vm.works(col) }, onSave = { ids -> vm.reorderWorks(col, ids) }, onDismiss = { reorderingWorks = null })
    }
}

/** Drag the works of one collection into a new order; saved only with Save. */
/** Name a collection and choose its texts (used to make one and to edit one). */
@Composable
internal fun GroupEditorDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    texts: List<CollectionEntity>,
    initiallySelected: Set<String>,
    takenNames: Set<String>,
    onConfirm: (String, List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var selected by remember { mutableStateOf(initiallySelected) }
    val trimmed = name.trim()
    val duplicate = trimmed.lowercase() in takenNames
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("You already have a collection with this name.") }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Texts in this collection", style = MaterialTheme.typography.labelLarge)
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    texts.forEach { t ->
                        val checked = t.uid in selected
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = if (checked) selected - t.uid else selected + t.uid },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { on -> selected = if (on) selected + t.uid else selected - t.uid })
                            Text(t.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed, texts.filter { it.uid in selected }.map { it.uid }); onDismiss() },
                enabled = trimmed.isNotEmpty() && !duplicate,
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Choose the collections one text belongs to. */
@Composable
private fun TextGroupsDialog(text: CollectionEntity, groups: List<TextGroup>, onSave: (Set<Long>) -> Unit, onNew: () -> Unit, onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(groups.filter { text.uid in it.memberUids }.map { it.id }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Collections") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (groups.isEmpty()) "You have no collections yet. Make one with ${text.name} in it:" else "The collections ${text.name} is in:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                groups.forEach { g ->
                    val checked = g.id in selected
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = if (checked) selected - g.id else selected + g.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { on -> selected = if (on) selected + g.id else selected - g.id })
                        Text(g.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                TextButton(onClick = onNew) {
                    CIcon(R.drawable.ic_add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New collection…")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected); onDismiss() }, enabled = groups.isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReorderWorksDialog(col: CollectionEntity, load: suspend () -> List<BookEntity>, onSave: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    val loaded by produceState<List<BookEntity>?>(null, col.id) { value = load() }
    var works by remember(loaded) { mutableStateOf(loaded.orEmpty()) }
    val listState = rememberLazyListState()
    val state = rememberReorderableLazyListState(listState) { from, to ->
        val a = works.indexOfFirst { it.id == from.key }
        val b = works.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) works = works.toMutableList().apply { add(b, removeAt(a)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Order of works") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Drag the works of ${col.name} into the order you want. Reading on from the end of a work continues with the next one in this order. Bookmarks, notes and highlights are not affected.",
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 380.dp)) {
                    items(works, key = { it.id }) { b ->
                        ReorderableItem(state, key = b.id) { isDragging ->
                            val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag elevation")
                            Surface(shadowElevation = elevation, color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow) {
                                Row(Modifier.fillMaxWidth().longPressDraggableHandle().padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(b.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    CIcon(R.drawable.ic_drag_indicator, "Drag to reorder ${b.name}", Modifier.size(36.dp).padding(6.dp).draggableHandle())
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(works.map { it.id }); onDismiss() }, enabled = loaded != null && works.map { it.id } != loaded?.map { it.id }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun sourceLine(c: CollectionEntity): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.importedAt))
    return when (c.sourceType) {
        SourceType.BUNDLED -> "Built-in · ${c.sourceName ?: ""}".trimEnd(' ', '·')
        else -> "Imported from ${c.sourceName ?: c.sourceType.uppercase()} · $date"
    }
}
